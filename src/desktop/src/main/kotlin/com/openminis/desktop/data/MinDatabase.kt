package com.openminis.desktop.data

import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.openminis.app.data.db.ChatDao
import com.openminis.app.data.db.ChatSessionEntity
import com.openminis.app.data.db.CompactMarkerEntity
import com.openminis.app.data.db.FolderEntity
import com.openminis.app.data.db.MessageEntity
import com.openminis.app.data.db.ProviderAgentLoopIdEntity
import com.openminis.app.data.db.ProviderConfigDao
import com.openminis.app.data.db.ProviderConfigMetaEntity
import com.openminis.app.data.db.ProviderInstanceEntity
import com.openminis.app.data.db.ProviderModelEntryEntity
import com.openminis.app.data.db.ProviderModelGroupEntity
import com.openminis.app.data.db.ProviderThinkingRuleEntity
import com.openminis.app.data.db.WebAppShortcutDao
import com.openminis.app.data.db.WebAppShortcutEntity
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Room databases for the desktop build.
 *
 * Upstream declares these inside `data/db/AppDatabase.kt` and
 * `ProviderDatabase.kt`, whose only job is `Room.databaseBuilder(context, …)` —
 * an Android-only API. The entity and DAO classes are unchanged; these two
 * declarations exist so Room's processor can generate the same DAOs against
 * the JVM SQLite driver. Versions match upstream so a future import of an
 * Android database file keeps working.
 *
 * A new install has no legacy databases, so migrations are not applied here:
 * the schema is created at the current version. Windows-side upgrades will add
 * migrations when the schema actually moves.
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
abstract class MinisDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun webAppShortcutDao(): WebAppShortcutDao
}

@Database(
    entities = [
        ProviderInstanceEntity::class,
        ProviderModelEntryEntity::class,
        ProviderModelGroupEntity::class,
        ProviderAgentLoopIdEntity::class,
        ProviderConfigMetaEntity::class,
        ProviderThinkingRuleEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
abstract class MinisProviderDatabase : RoomDatabase() {
    abstract fun providerConfigDao(): ProviderConfigDao
}

object MinisDb {

    fun openChats(file: File = com.openminis.desktop.platform.AppPaths.root.resolve("minis.db").toFile()): MinisDatabase {
        file.parentFile?.mkdirs()
        return Room.databaseBuilder<MinisDatabase>(name = file.absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }

    fun openProviders(file: File = com.openminis.desktop.platform.AppPaths.root.resolve("provider.db").toFile()): MinisProviderDatabase {
        file.parentFile?.mkdirs()
        return Room.databaseBuilder<MinisProviderDatabase>(name = file.absolutePath)
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }
}
