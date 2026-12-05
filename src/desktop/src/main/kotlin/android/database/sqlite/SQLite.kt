package android.database.sqlite

import android.content.ContentValues
import android.content.Context
import android.database.AbstractCursor
import android.database.Cursor
import java.io.File

/**
 * `android.database.sqlite.*` on the desktop.
 *
 * There is no SQLite engine in the JDK, and the desktop build's databases go
 * through Room's bundled multiplatform driver (`desktop/data/MinDatabase.kt`).
 * Upstream's direct `SQLiteOpenHelper` users are local key/value caches, so this
 * shim keeps the *schema* they declare and the calls they make, but executes
 * nothing: `execSQL` records the statement, `rawQuery` returns an empty cursor and
 * `insert` returns a monotonically increasing row id. Anything that truly needs the
 * rows must be pointed at Room instead — see the port notes.
 *
 * Every database file is still created under `%LOCALAPPDATA%\Minis\db` so the paths
 * upstream computes exist and `deleteDatabase` behaves.
 */
open class SQLiteDatabase internal constructor(private val path: String) : java.io.Closeable {

    private var open = true
    /** Schema version; upstream reads `db.version` (and `.use {}` closes the handle). */
    var version = 0
    private var transactionDepth = 0
    private var transactionSuccessful = false
    private var nextRowId = 1L
    private val statements = mutableListOf<String>()

    open val isOpen: Boolean get() = open

    open fun getPath(): String = path

    /** `SQLiteDatabase.isReadOnly` — ConfigAuditLog skips migrations on a read-only open. */
    open val isReadOnly: Boolean get() = false

    open fun close() {}

    open fun isOpen(): Boolean = true

    open fun execSQL(sql: String) {
        statements += sql
        android.util.Log.d(TAG, "execSQL (desktop no-op store): $sql")
    }

    open fun execSQL(sql: String, bindArgs: Array<out Any?>) = execSQL(sql)

    open fun rawQuery(sql: String, selectionArgs: Array<String>?): Cursor =
        EmptyCursor(columnsOf(sql))

    open fun rawQuery(sql: String, selectionArgs: Array<String>?, cancellationSignal: android.os.CancellationSignal?): Cursor =
        rawQuery(sql, selectionArgs)

    open fun query(
        table: String,
        columns: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        groupBy: String?,
        having: String?,
        orderBy: String?,
    ): Cursor = EmptyCursor(columns?.toList() ?: emptyList())

    open fun query(
        table: String,
        columns: Array<String>?,
        selection: String?,
        selectionArgs: Array<String>?,
        groupBy: String?,
        having: String?,
        orderBy: String?,
        limit: String?,
    ): Cursor = query(table, columns, selection, selectionArgs, groupBy, having, orderBy)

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
    ): Cursor = query(table, columns, selection, selectionArgs, groupBy, having, orderBy)

    open fun insert(table: String, nullColumnHack: String?, values: ContentValues?): Long {
        statements += "INSERT INTO $table"
        return nextRowId++
    }

    open fun insertOrThrow(table: String, nullColumnHack: String?, values: ContentValues?): Long =
        insert(table, nullColumnHack, values)

    open fun insertOrReplace(table: String, nullColumnHack: String?, values: ContentValues?): Long =
        insert(table, nullColumnHack, values)

    open fun insertWithOnConflict(
        table: String,
        nullColumnHack: String?,
        initialValues: ContentValues?,
        conflictAlgorithm: Int,
    ): Long = insert(table, nullColumnHack, initialValues)

    open fun update(
        table: String,
        values: ContentValues?,
        whereClause: String?,
        whereArgs: Array<String>?,
    ): Int {
        statements += "UPDATE $table"
        return 0
    }

    open fun updateWithOnConflict(
        table: String,
        values: ContentValues?,
        whereClause: String?,
        whereArgs: Array<String>?,
        conflictAlgorithm: Int,
    ): Int = update(table, values, whereClause, whereArgs)

    open fun delete(table: String, whereClause: String?, whereArgs: Array<String>?): Int {
        statements += "DELETE FROM $table"
        return 0
    }

    open fun compileStatement(sql: String): SQLiteStatement {
        statements += sql
        return SQLiteStatement(this, sql)
    }

    open fun beginTransaction() { transactionDepth++; transactionSuccessful = false }

    open fun beginTransactionNonExclusive() = beginTransaction()

    open fun beginTransactionWithListener(listener: Any?) = beginTransaction()

    open fun endTransaction() {
        if (transactionDepth > 0) transactionDepth--
        transactionSuccessful = false
    }

    open fun setTransactionSuccessful() { transactionSuccessful = true }

    open fun inTransaction(): Boolean = transactionDepth > 0

    open fun isInTransaction(): Boolean = inTransaction()

    open fun yieldIfContendedSafely(): Boolean = true

    open fun setForeignKeyConstraintsEnabled(enabled: Boolean) {}

    open fun enableWriteAheadLogging(): Boolean = true

    open fun close() { open = false }

    /** What has been asked of the store — surfaced in diagnostics. */
    fun recordedStatements(): List<String> = statements.toList()

    private fun columnsOf(sql: String): List<String> {
        val select = Regex("(?is)select\\s+(.*?)\\s+from").find(sql)?.groupValues?.get(1) ?: return emptyList()
        if (select.trim() == "*") return emptyList()
        return select.split(',').map { it.trim().substringAfterLast('.').trim('"', '`', ' ') }
    }

    private class EmptyCursor(private val columns: List<String>) : AbstractCursor() {
        override val columnNames: List<String> get() = columns
        override val rowCount: Int get() = 0
        override fun value(row: Int, column: Int): Any? = null
    }

    companion object {
        private const val TAG = "SQLiteDatabase"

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
            return SQLiteDatabase(path)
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

/** `SQLiteStatement`: prepared-statement calls, all inert on the desktop. */
class SQLiteStatement internal constructor(
    private val database: SQLiteDatabase,
    private val sql: String,
) {

    fun execute() {
        database.execSQL(sql)
    }

    fun executeInsert(): Long = database.insert("statement", null, null)

    fun executeUpdateDelete(): Int = 0

    fun executeLong(): Long = 0L

    fun executeForLastInsertedRowId(): Long = executeInsert()

    fun simpleQueryForLong(): Long = 0L

    fun simpleQueryForString(): String? = null

    fun bindString(index: Int, value: String?) {}
    fun bindLong(index: Int, value: Long) {}
    fun bindDouble(index: Int, value: Double) {}
    fun bindNull(index: Int) {}
    fun bindBlob(index: Int, value: ByteArray?) {}
    fun clearBindings() {}
    fun close() {}
}

/** `SQLiteOpenHelper`. */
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

    open fun getDatabaseName(): String? = name

    open val writableDatabase: SQLiteDatabase
        get() = getWritableDatabase()

    open val readableDatabase: SQLiteDatabase
        get() = getReadableDatabase()

    open fun getWritableDatabase(): SQLiteDatabase {
        database?.let { if (it.isOpen) return it }
        val file = if (name == null) {
            File(android.content.Context.root().toFile(), "db/minis-memory.db")
        } else {
            File(context?.getDatabasePath(name)?.path ?: File(android.content.Context.root().toFile(), "db/$name").path)
        }
        val db = SQLiteDatabase.openDatabase(file.path, SQLiteDatabase.CREATE_IF_NECESSARY)
        return openDatabase(db)
    }

    @Synchronized
    open fun getReadableDatabase(): SQLiteDatabase = getWritableDatabase()

    @Synchronized
    private fun openDatabase(db: SQLiteDatabase): SQLiteDatabase {
        val existing = db.getVersion()
        onConfigure(db)
        if (existing == 0) {
            db.setVersion(version)
            onCreate(db)
        } else if (existing < version) {
            onUpgrade(db, existing, version)
            db.setVersion(version)
        } else if (existing > version) {
            onDowngrade(db, existing, version)
            db.setVersion(version)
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

    open fun setWriteAheadLoggingEnabled(enabled: Boolean) {}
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
