package com.openminis.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Desktop counterpart of upstream's `data/db/ProviderDatabase.kt` — same
 * entities, same version, same DAO accessor, so upstream's ProviderRepository
 * compiles unchanged. Stored next to the chat database as `provider.db`.
 *
 * ### Schema upgrades (v0.8.6, audit A P1-10)
 *
 * `version = 4` had no `Migration` and no fallback, so a schema bump would have
 * failed every existing user at the first query with
 * `IllegalStateException: A migration from 4 to 5 was required but not found`.
 * The policy — backup to `provider.db.bak-<timestamp>` (newest 2 kept) before
 * opening, destructive fallback instead of throwing, and a WARNING that names
 * the backup — is documented once in [DatabaseSafety]. Provider *config* is
 * re-enterable, so a rebuild is survivable; the backup still lets a user recover
 * the exact model groups and API keys they had.
 */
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
abstract class ProviderDatabase : RoomDatabase() {
    abstract fun providerConfigDao(): ProviderConfigDao

    companion object {
        @Volatile
        private var INSTANCE: ProviderDatabase? = null

        fun getInstance(context: Context): ProviderDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: build(context).also { INSTANCE = it }
            }

        private fun build(context: Context): ProviderDatabase {
            val file = File(context.filesDir, "provider.db").also { it.parentFile?.mkdirs() }
            // See AppDatabase.build: the backup has to exist before the open decision.
            // 4 is the `version =` above (see AppDatabase: only a *different*
            // on-disk user_version is worth a copy).
            val backup = DatabaseSafety.backupBeforeOpen(file, "ProviderDatabase", builtVersion = 4)
            return Room.databaseBuilder<ProviderDatabase>(name = file.absolutePath)
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .addCallback(DatabaseSafety.callback("ProviderDatabase", { file }, backup))
                .fallbackToDestructiveMigration(true)
                .build()
        }
    }
}
