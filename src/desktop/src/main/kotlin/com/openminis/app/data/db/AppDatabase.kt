package com.openminis.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Desktop counterpart of upstream's `data/db/AppDatabase.kt`.
 *
 * The upstream file is compiled-out of the port (its only Android-specific code
 * is `Room.databaseBuilder(context, …)`); this declaration keeps the same
 * class name, entities, version and DAO accessors so the upstream repositories
 * compile unchanged. Storage is a plain SQLite file next to the app data, and
 * the driver is the bundled one — no Android SQLite involved.
 *
 * ### Schema upgrades (v0.8.6, audit A P1-10)
 *
 * `version = 14` used to be a version number with **no** `Migration` and **no**
 * fallback, so the first schema change after 0.8.5 would have made every existing
 * install fail at the first query with
 * `IllegalStateException: A migration from 14 to 15 was required but not found`
 * — a dialog instead of a hang since the crash handler landed, but still an app
 * that cannot open its own chat history.
 *
 * Now, and documented once for both databases in [DatabaseSafety]:
 *  - the file is copied to `minis.db.bak-<yyyyMMdd-HHmmss>` (newest 2 kept,
 *    WAL sidecars included) **before** Room opens it, on every launch where it
 *    already exists;
 *  - `.fallbackToDestructiveMigration(dropAllTables = true)` rebuilds the tables
 *    on a version mismatch instead of throwing;
 *  - a destroyed-and-rebuilt upgrade logs a WARNING naming the backup path, so
 *    the old data can be restored by hand;
 *  - a real `Migration(from, to)` belongs on the builder below as soon as a bump
 *    is made *in this tree* — it is preferred over the fallback whenever the
 *    column change is known, and the fallback stays only for versions released
 *    before that migration existed.
 */
@Database(
    entities = [
        ChatSessionEntity::class,
        MessageEntity::class,
        CompactMarkerEntity::class,
        WebAppShortcutEntity::class,
        FolderEntity::class,
    ],
    version = 14,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    /**
     * `RoomDatabase.getOpenHelper()`. Upstream uses it only to poke the raw
     * connection (a WAL checkpoint after importing a backup). Room's
     * multiplatform runtime keeps the connection to itself, so this exposes the
     * one operation actually called — a statement that runs and returns no rows.
     */
    val openHelper: OpenHelper get() = OPEN_HELPER

    abstract fun chatDao(): ChatDao
    abstract fun webAppShortcutDao(): WebAppShortcutDao

    companion object {
        private val OPEN_HELPER = OpenHelper()

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: build(context).also { INSTANCE = it }
            }

        private fun build(context: Context): AppDatabase {
            val file = File(context.filesDir, "minis.db").also { it.parentFile?.mkdirs() }
            // Order matters: the copy must exist before Room can decide to drop tables.
            // 14 is the `version =` above: the header is read first and the copy
            // only happens when the file on disk was written by a different one
            // (v0.9.0 — it used to be a full copy on every launch).
            val backup = DatabaseSafety.backupBeforeOpen(file, "AppDatabase", builtVersion = 14)
            return Room.databaseBuilder<AppDatabase>(name = file.absolutePath)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .addCallback(DatabaseSafety.callback("AppDatabase", { file }, backup))
                .fallbackToDestructiveMigration(true)
                .build()
        }
    }
}

/** `SupportSQLiteOpenHelper` stand-in: hands out a connection-shaped object. */
class OpenHelper {
    val writableDatabase: SupportDatabase get() = SupportDatabase()
    val readableDatabase: SupportDatabase get() = writableDatabase
    fun close() {}
}

/**
 * `SupportSQLiteDatabase`, reduced to what the desktop actually calls: a
 * statement whose result nobody reads (a WAL checkpoint on an Android database).
 */
class SupportDatabase {
    fun query(sql: String): android.database.Cursor =
        android.database.MatrixCursor(emptyArray())

    fun query(sql: String, args: Array<out Any?>): android.database.Cursor =
        android.database.MatrixCursor(emptyArray())

    fun execSQL(sql: String) {}
    fun close() {}
}
