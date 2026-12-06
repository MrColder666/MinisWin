package android.database.sqlite

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.util.concurrent.locks.ReentrantLock

/**
 * `android.database.sqlite.*` on the desktop — backed by a real SQLite engine.
 *
 * Upstream reaches SQLite three ways: Room (the chat/provider databases, which use
 * Room's bundled multiplatform driver), and this file's `SQLiteOpenHelper` API for
 * the direct users — `SkillRepository` (a skill's `is_enabled` / `use_count`),
 * `MCPRepository` (per-session server overrides), `ConfigAuditLog` (the
 * `minis-config` undo log) and `VoiceCorrectionDb` (speech learning data).
 *
 * Until v0.8.4 this shim *executed nothing*: `execSQL` logged the statement,
 * `insert` returned a made-up row id and `rawQuery` returned an empty cursor. Every
 * write "succeeded" and nothing was there on the next read, so a disabled skill came
 * back enabled after a restart, MCP session overrides vanished and the audit log —
 * and with it `minis-config`'s "undoable" promise — was always empty.
 *
 * The engine is **`org.xerial:sqlite-jdbc`** (see `build.gradle.kts`), a
 * self-contained JDBC driver with win64 natives in the jar and no other runtime
 * dependency. It is driven through plain JDBC here; the Android API shape above it
 * (`SQLiteDatabase` / `SQLiteStatement` / `SQLiteOpenHelper` / `Cursor`) is
 * unchanged, so nothing that compiled against the old shim changes.
 *
 * Notes that matter on a packaged Windows image:
 *
 *  - the driver needs the `java.sql` JDK module, which jlink does not put in a
 *    Compose Desktop image by default — `nativeDistributions { modules("java.sql",
 *    "jdk.unsupported") }` in `build.gradle.kts` is what keeps it working after
 *    `packageMsi` (a plain `gradle run` gets it from the full JDK and would not
 *    reveal the omission);
 *  - sqlite-jdbc unpacks its native library into the JVM's temp directory on first
 *    use, which needs no privileges the app does not already have;
 *  - a database written by the old shim is an empty (0-byte) file, which SQLite
 *    treats as a fresh database — `onCreate` therefore runs on first open and the
 *    schema is created instead of the app inheriting a broken file.
 *
 * If the driver cannot be loaded the open fails with an `SQLiteException` naming the
 * cause: a missing engine is reported, never silently replaced by a black hole.
 */
open class SQLiteDatabase internal constructor(
    private val path: String,
    private val readOnly: Boolean = false,
) : java.io.Closeable {

    private var connection: Connection? = null
    private var open = true

    /**
     * Held for the whole of a transaction ([beginTransaction] … [endTransaction]) and
     * for every single statement. Reentrant, so statements issued on the transaction's
     * own thread join it (as on Android) while another thread's statement waits for it
     * to finish instead of being swallowed by it — one JDBC connection cannot carry two
     * transactions.
     */
    private val lock = ReentrantLock()

    private var transactionDepth = 0
    private var transactionSuccessful = false

    open val isOpen: Boolean get() = open

    open fun getPath(): String = path

    /** `SQLiteDatabase.isReadOnly` — ConfigAuditLog skips migrations on a read-only open. */
    open val isReadOnly: Boolean get() = readOnly

    /**
     * `SQLiteDatabase.getVersion()` / `setVersion()`: Android stores the schema
     * version in SQLite's own `user_version` pragma, and so does this.
     */
    var version: Int
        get() = queryLongRow("PRAGMA user_version")?.toInt() ?: 0
        set(value) {
            execSQL("PRAGMA user_version = $value")
        }

    // -- statements ----------------------------------------------------------

    open fun execSQL(sql: String) {
        locked {
            val c = conn()
            c.createStatement().use { it.execute(sql) }
        }
    }

    open fun execSQL(sql: String, bindArgs: Array<out Any?>) {
        locked {
            val c = conn()
            c.prepareStatement(sql).use { ps ->
                bindAll(ps, bindArgs)
                ps.execute()
            }
        }
    }

    open fun rawQuery(sql: String, selectionArgs: Array<String>?): Cursor =
        rawQueryInternal(sql, selectionArgs)

    open fun rawQuery(
        sql: String,
        selectionArgs: Array<String>?,
        cancellationSignal: android.os.CancellationSignal?,
    ): Cursor = rawQuery(sql, selectionArgs)

    open fun query(
        table: String,
        columns: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        groupBy: String?,
        having: String?,
        orderBy: String?,
    ): Cursor = query(table, columns, selection, selectionArgs, groupBy, having, orderBy, null)

    open fun query(
        table: String,
        columns: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        groupBy: String?,
        having: String?,
        orderBy: String?,
        limit: String?,
    ): Cursor = query(false, table, columns, selection, selectionArgs, groupBy, having, orderBy, limit)

    open fun query(
        distinct: Boolean,
        table: String,
        columns: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        groupBy: String?,
        having: String?,
        orderBy: String?,
        limit: String?,
    ): Cursor = rawQueryInternal(
        buildQuery(distinct, table, columns, selection, groupBy, having, orderBy, limit),
        selectionArgs,
    )

    // -- writes --------------------------------------------------------------

    open fun insert(table: String, nullColumnHack: String?, values: ContentValues?): Long =
        insertWithOnConflict(table, nullColumnHack, values, CONFLICT_NONE)

    open fun insertOrThrow(table: String, nullColumnHack: String?, values: ContentValues?): Long =
        insert(table, nullColumnHack, values)

    open fun insertOrReplace(table: String, nullColumnHack: String?, values: ContentValues?): Long =
        insertWithOnConflict(table, nullColumnHack, values, CONFLICT_REPLACE)

    open fun insertWithOnConflict(
        table: String,
        nullColumnHack: String?,
        initialValues: ContentValues?,
        conflictAlgorithm: Int,
    ): Long = locked {
        val keys = initialValues?.keySet()?.toList() ?: emptyList()
        val conflict = conflictClause(conflictAlgorithm)
        if (keys.isEmpty()) {
            // Android inserts a row of defaults in this case, using the hack column.
            val column = nullColumnHack ?: "rowid"
            execSQLInternal("INSERT $conflict INTO $table ($column) VALUES (NULL)")
            return@locked lastInsertRowId()
        }
        val sql = "INSERT $conflict INTO $table (" +
            keys.joinToString(", ") + ") VALUES (" +
            keys.joinToString(", ") { "?" } + ")"
        executeUpdateInternal(sql, keys.map { initialValues?.get(it) }.toTypedArray())
        lastInsertRowId()
    }

    open fun update(
        table: String,
        values: ContentValues?,
        whereClause: String?,
        whereArgs: Array<String>?,
    ): Int = updateWithOnConflict(table, values, whereClause, whereArgs, CONFLICT_NONE)

    open fun updateWithOnConflict(
        table: String,
        values: ContentValues?,
        whereClause: String?,
        whereArgs: Array<String>?,
        conflictAlgorithm: Int,
    ): Int = locked {
        val keys = values?.keySet()?.toList() ?: emptyList()
        if (keys.isEmpty()) return@locked 0
        val conflict = conflictClause(conflictAlgorithm)
        val sql = buildString {
            append("UPDATE")
            if (conflict.isNotEmpty()) append(' ').append(conflict)
            append(' ').append(table).append(" SET ")
            append(keys.joinToString(", ") { "$it = ?" })
            if (!whereClause.isNullOrBlank()) append(" WHERE ").append(whereClause)
        }
        val args = keys.map { values?.get(it) }.toMutableList()
        whereArgs?.forEach { args.add(it) }
        executeUpdateInternal(sql, args.toTypedArray())
    }

    open fun delete(table: String, whereClause: String?, whereArgs: Array<String>?): Int = locked {
        val sql = buildString {
            append("DELETE FROM ").append(table)
            if (!whereClause.isNullOrBlank()) append(" WHERE ").append(whereClause)
        }
        executeUpdateInternal(sql, whereArgs)
    }

    open fun compileStatement(sql: String): SQLiteStatement = SQLiteStatement(this, sql)

    // -- transactions --------------------------------------------------------

    open fun beginTransaction() {
        lock.lock()
        try {
            if (transactionDepth == 0) {
                val c = conn()
                transactionSuccessful = false
                if (c.autoCommit) c.autoCommit = false
            }
            transactionDepth++
        } catch (t: Throwable) {
            lock.unlock()
            throw t
        }
    }

    open fun beginTransactionNonExclusive() = beginTransaction()

    open fun beginTransactionWithListener(listener: Any?) = beginTransaction()

    open fun endTransaction() {
        if (transactionDepth == 0) throw IllegalStateException("no transaction in progress")
        try {
            transactionDepth--
            if (transactionDepth == 0) {
                val successful = transactionSuccessful
                transactionSuccessful = false
                val c = conn()
                try {
                    if (successful) c.commit() else c.rollback()
                } finally {
                    runCatching { c.autoCommit = true }
                }
            }
        } finally {
            lock.unlock()
        }
    }

    open fun setTransactionSuccessful() {
        if (transactionDepth == 0) throw IllegalStateException("no transaction in progress")
        transactionSuccessful = true
    }

    open fun inTransaction(): Boolean = transactionDepth > 0

    open fun isInTransaction(): Boolean = inTransaction()

    open fun yieldIfContendedSafely(): Boolean = true

    open fun setForeignKeyConstraintsEnabled(enabled: Boolean) {
        execSQL("PRAGMA foreign_keys = ${if (enabled) "ON" else "OFF"}")
    }

    /** Really switches the file to WAL; the return value is the mode SQLite reports. */
    open fun enableWriteAheadLogging(): Boolean = runCatching {
        queryStringRow("PRAGMA journal_mode = WAL")?.equals("wal", ignoreCase = true) == true
    }.getOrDefault(false)

    override fun close() {
        locked {
            open = false
            val c = connection
            connection = null
            runCatching { c?.close() }
        }
    }

    // -- internals -----------------------------------------------------------

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }

    internal fun conn(): Connection {
        val existing = connection
        if (existing != null && !existing.isClosed) return existing
        if (!open) throw SQLiteException("database '$path' is closed")
        File(path).parentFile?.mkdirs()
        loadDriver()
        val c = try {
            DriverManager.getConnection("jdbc:sqlite:$path")
        } catch (t: Throwable) {
            throw SQLiteException("cannot open SQLite database '$path': ${t.message}", t)
        }
        c.autoCommit = true
        connection = c
        return c
    }

    internal fun execSQLInternal(sql: String, bindArgs: Array<out Any?>? = null) =
        execSQL(sql, bindArgs ?: emptyArray<Any?>())

    internal fun executeUpdateInternal(sql: String, bindArgs: Array<out Any?>?): Int = locked {
        val c = conn()
        c.prepareStatement(sql).use { ps ->
            bindAll(ps, bindArgs)
            ps.executeUpdate()
        }
    }

    internal fun queryLongRow(sql: String): Long? = locked {
        val c = conn()
        c.prepareStatement(sql).use { ps ->
            if (!ps.execute()) return@locked null
            val rs = ps.resultSet ?: return@locked null
            rs.use { if (it.next()) (it.getObject(1) as? Number)?.toLong() else null }
        }
    }

    internal fun queryStringRow(sql: String): String? = locked {
        val c = conn()
        c.prepareStatement(sql).use { ps ->
            if (!ps.execute()) return@locked null
            val rs = ps.resultSet ?: return@locked null
            rs.use { if (it.next()) it.getObject(1)?.toString() else null }
        }
    }

    /**
     * v0.9.0 (P2-7): returns **-1** when the engine cannot answer. It used to
     * fall back to a private counter (`nextRowId++`), i.e. an id that no row has —
     * a caller that stored it as a key then referenced a row that never existed.
     * -1 is Android's own "unknown id", and it fails visibly instead.
     */
    private fun lastInsertRowId(): Long = queryLongRow("SELECT last_insert_rowid()") ?: -1L

    private fun rawQueryInternal(sql: String, args: Array<out Any?>?): Cursor = locked {
        val c = conn()
        c.prepareStatement(sql).use { ps ->
            bindAll(ps, args)
            if (!ps.execute()) {
                return@locked MatrixCursor(columnsOf(sql).toTypedArray())
            }
            val rs = ps.resultSet ?: return@locked MatrixCursor(columnsOf(sql).toTypedArray())
            readAll(rs, sql)
        }
    }

    private fun readAll(rs: ResultSet, sql: String): Cursor {
        val meta = rs.metaData
        val count = meta.columnCount
        if (count == 0) return MatrixCursor(columnsOf(sql).toTypedArray())
        val names = Array(count) { i ->
            val label = runCatching { meta.getColumnLabel(i + 1) }.getOrNull()
            val name = runCatching { meta.getColumnName(i + 1) }.getOrNull()
            label?.takeIf { it.isNotBlank() } ?: name?.takeIf { it.isNotBlank() } ?: "column${i + 1}"
        }
        val rows = ArrayList<Array<Any?>>()
        var truncated = false
        while (rs.next()) {
            // v0.9.0 (P2-7): a cursor is materialised into memory, so an
            // accidental `SELECT *` over a big table used to be an OOM. Bound it
            // and say so instead of dying.
            if (rows.size >= MAX_RESULT_ROWS) {
                truncated = true
                break
            }
            rows += Array(count) { i -> rs.getObject(i + 1) }
        }
        if (truncated) {
            android.util.Log.w(
                TAG,
                "result set truncated at $MAX_RESULT_ROWS rows (${sql.take(160)})",
            )
        }
        val cursor = MatrixCursor(names, rows.size.coerceAtLeast(1))
        rows.forEach { cursor.addRow(it) }
        return cursor
    }

    private fun bindAll(ps: PreparedStatement, args: Array<out Any?>?) {
        if (args == null) return
        args.forEachIndexed { index, value ->
            when (value) {
                null -> ps.setObject(index + 1, null)
                is String -> ps.setString(index + 1, value)
                is Int -> ps.setInt(index + 1, value)
                is Long -> ps.setLong(index + 1, value)
                is Short -> ps.setShort(index + 1, value)
                is Byte -> ps.setByte(index + 1, value)
                is Float -> ps.setFloat(index + 1, value)
                is Double -> ps.setDouble(index + 1, value)
                is Boolean -> ps.setInt(index + 1, if (value) 1 else 0)
                is ByteArray -> ps.setBytes(index + 1, value)
                else -> ps.setString(index + 1, value.toString())
            }
        }
    }

    private fun buildQuery(
        distinct: Boolean,
        table: String,
        columns: Array<String>?,
        selection: String?,
        groupBy: String?,
        having: String?,
        orderBy: String?,
        limit: String?,
    ): String = buildString {
        append("SELECT ")
        if (distinct) append("DISTINCT ")
        append(columns?.joinToString(", ") ?: "*")
        append(" FROM ").append(table)
        if (!selection.isNullOrBlank()) append(" WHERE ").append(selection)
        if (!groupBy.isNullOrBlank()) append(" GROUP BY ").append(groupBy)
        if (!having.isNullOrBlank()) append(" HAVING ").append(having)
        if (!orderBy.isNullOrBlank()) append(" ORDER BY ").append(orderBy)
        if (!limit.isNullOrBlank()) append(" LIMIT ").append(limit)
    }

    private fun conflictClause(algorithm: Int): String = when (algorithm) {
        CONFLICT_ROLLBACK -> "OR ROLLBACK"
        CONFLICT_ABORT -> "OR ABORT"
        CONFLICT_FAIL -> "OR FAIL"
        CONFLICT_IGNORE -> "OR IGNORE"
        CONFLICT_REPLACE -> "OR REPLACE"
        else -> ""
    }

    /** Column names of a statement that produced no result set (kept for API parity). */
    private fun columnsOf(sql: String): List<String> {
        val select = Regex("(?is)select\\s+(.*?)\\s+from").find(sql)?.groupValues?.get(1) ?: return emptyList()
        if (select.trim() == "*") return emptyList()
        return select.split(',').map { it.trim().substringAfterLast('.').trim('"', '`', ' ') }
    }

    companion object {
        private const val TAG = "SQLiteDatabase"

        /**
         * Rows a `Cursor` will hold before it stops reading (v0.9.0, P2-7).
         * A cursor is fully materialised (`readAll`), so this is the difference
         * between a slow query and an out-of-memory kill.
         */
        private const val MAX_RESULT_ROWS = 50_000

        @Volatile
        private var driverReady = false
        private val driverLock = Any()

        /**
         * Loads the JDBC driver. A missing jar is reported as an [SQLiteException]
         * naming the artifact — every caller above this either logs it or takes its
         * "database unavailable" path, which is the honest outcome.
         */
        internal fun loadDriver() {
            if (driverReady) return
            synchronized(driverLock) {
                if (driverReady) return
                try {
                    Class.forName("org.sqlite.JDBC")
                } catch (t: Throwable) {
                    throw SQLiteException(
                        "the SQLite engine (org.xerial:sqlite-jdbc) is missing from this build: ${t.message}",
                        t,
                    )
                }
                driverReady = true
            }
        }

        const val CONFLICT_ROLLBACK = 1
        const val CONFLICT_ABORT = 2
        const val CONFLICT_FAIL = 3
        const val CONFLICT_IGNORE = 4
        const val CONFLICT_REPLACE = 5
        const val CONFLICT_NONE = 0

        const val JOURNAL_MODE_DELETE = 0
        const val JOURNAL_MODE_TRUNCATE = 1
        const val JOURNAL_MODE_PERSIST = 2
        const val JOURNAL_MODE_WAL = 3
        const val CREATE_IF_NECESSARY = 0x10000000
        const val OPEN_READONLY = 0x00000001
        const val OPEN_READWRITE = 0x00000000
        const val NO_LOCALIZED_COLLATORS = 0x00000010

        @JvmStatic
        fun openOrCreateDatabase(file: File, factory: Any?, flags: Int = 0): SQLiteDatabase =
            openDatabase(file.path, flags)

        @JvmStatic
        fun openDatabase(path: String, factory: Any?, flags: Int): SQLiteDatabase =
            openDatabase(path, flags)

        @JvmStatic
        fun openDatabase(path: String, flags: Int): SQLiteDatabase {
            File(path).parentFile?.mkdirs()
            return SQLiteDatabase(path, readOnly = flags and OPEN_READONLY != 0)
        }

        @JvmStatic
        fun openDatabase(file: File, flags: Int): SQLiteDatabase = openDatabase(file.path, flags)

        @JvmStatic
        fun deleteDatabase(path: String): Boolean {
            val file = File(path)
            val deleted = file.delete()
            File("$path-journal").delete()
            File("$path-wal").delete()
            File("$path-shm").delete()
            return deleted
        }
    }
}

/**
 * `SQLiteStatement`: a prepared statement over the real engine. Binding is kept on
 * the object and applied when one of the `execute*` calls runs, which is how upstream
 * uses it (bind, then execute once).
 */
class SQLiteStatement internal constructor(
    private val database: SQLiteDatabase,
    private val sql: String,
) {

    private val args = ArrayList<Any?>()

    private fun set(index: Int, value: Any?) {
        while (args.size < index) args += null
        args[index - 1] = value
    }

    fun execute() {
        database.execSQL(sql, args.toTypedArray())
    }

    fun executeInsert(): Long {
        database.executeUpdateInternal(sql, args.toTypedArray())
        return database.queryLongRow("SELECT last_insert_rowid()") ?: -1L
    }

    fun executeUpdateDelete(): Int = database.executeUpdateInternal(sql, args.toTypedArray())

    fun executeLong(): Long = database.queryLongRow(sql) ?: 0L

    fun executeForLastInsertedRowId(): Long = executeInsert()

    fun simpleQueryForLong(): Long = database.queryLongRow(sql) ?: 0L

    fun simpleQueryForString(): String? = database.queryStringRow(sql)

    fun bindString(index: Int, value: String?) = set(index, value)
    fun bindLong(index: Int, value: Long) = set(index, value)
    fun bindDouble(index: Int, value: Double) = set(index, value)
    fun bindNull(index: Int) = set(index, null)
    fun bindBlob(index: Int, value: ByteArray?) = set(index, value)
    fun clearBindings() {
        args.clear()
    }

    fun close() {
        args.clear()
    }
}

/**
 * `SQLiteOpenHelper` over the real engine: `writableDatabase` opens (or creates) the
 * file, runs `onCreate` on a fresh database and `onUpgrade`/`onDowngrade` when the
 * stored `user_version` differs, then `onOpen` — Android's order.
 */
abstract class SQLiteOpenHelper(
    private val context: Context?,
    private val name: String?,
    factory: Any? = null,
    private val version: Int,
) {

    private var database: SQLiteDatabase? = null

    constructor(context: Context?, name: String?, version: Int) : this(context, name, null, version)

    abstract fun onCreate(db: SQLiteDatabase)

    abstract fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int)

    open fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    open fun onConfigure(db: SQLiteDatabase) {}

    open fun onOpen(db: SQLiteDatabase) {}

    open val writableDatabase: SQLiteDatabase
        get() = openWritableDatabase()

    open val readableDatabase: SQLiteDatabase
        get() = openWritableDatabase()

    /**
     * v0.9.0 (P2-7): `@Synchronized`. Two threads racing here (Room's IO
     * dispatcher and a settings read) each opened their own connection to the
     * same file, and `initialize` ran `onCreate`/`onUpgrade` twice on it.
     */
    @Synchronized
    open fun openWritableDatabase(): SQLiteDatabase {
        database?.let { if (it.isOpen) return it }
        val db = SQLiteDatabase.openDatabase(databasePath(), SQLiteDatabase.CREATE_IF_NECESSARY)
        return initialize(db)
    }

    /**
     * Where the file lives. [name] may be a bare database name (Android's shape) or,
     * as `ConfigAuditLog` passes, an absolute path — both are honoured, the latter
     * verbatim, so the audit log lands in the app's files directory.
     */
    private fun databasePath(): String {
        val n = name ?: return File(Context.root().toFile(), "db/minis-memory.db").path
        val direct = File(n)
        if (direct.isAbsolute) return direct.path
        val viaContext = context?.getDatabasePath(n)
        return if (viaContext != null) viaContext.path else File(Context.root().toFile(), "db/$n").path
    }

    @Synchronized
    private fun initialize(db: SQLiteDatabase): SQLiteDatabase {
        val existing = db.version
        onConfigure(db)
        if (existing == 0) {
            db.version = version
            onCreate(db)
        } else if (existing < version) {
            onUpgrade(db, existing, version)
            db.version = version
        } else if (existing > version) {
            onDowngrade(db, existing, version)
            db.version = version
        }
        onOpen(db)
        database = db
        return db
    }

    @Synchronized
    open fun close() {
        database?.close()
        database = null
    }

    open fun setWriteAheadLoggingEnabled(enabled: Boolean) {
        if (enabled) database?.enableWriteAheadLogging()
    }
}

/** `SQLiteException` and its narrower subclasses. */
open class SQLiteException : RuntimeException {
    constructor() : super()
    constructor(message: String?) : super(message)
    constructor(message: String?, cause: Throwable?) : super(message, cause)
}

open class SQLiteDatabaseLockedException(message: String? = null) : SQLiteException(message)

open class SQLiteConstraintException(message: String? = null) : SQLiteException(message)

open class SQLiteFullException(message: String? = null) : SQLiteException(message)

open class SQLiteOutOfMemoryException(message: String? = null) : SQLiteException(message)

open class SQLiteBlobTooBigException(message: String? = null) : SQLiteException(message)

open class SQLiteDiskIOException(message: String? = null) : SQLiteException(message)

open class SQLiteDatatypeMismatchException(message: String? = null) : SQLiteException(message)
