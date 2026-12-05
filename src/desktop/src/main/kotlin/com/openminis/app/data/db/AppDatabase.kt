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
            return Room.databaseBuilder<AppDatabase>(name = file.absolutePath)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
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
