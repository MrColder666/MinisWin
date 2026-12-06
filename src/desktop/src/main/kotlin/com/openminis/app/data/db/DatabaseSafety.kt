package com.openminis.app.data.db

import androidx.room.RoomDatabase
import com.openminis.app.logging.AppLogger
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Backup + schema-upgrade policy shared by [AppDatabase] and [ProviderDatabase]
 * (v0.8.6, audit A P1-10).
 *
 * ### The defect
 * Both Room databases are versioned (14 and 4) with **no** `Migration` objects and
 * no fallback. On a schema bump Room refuses to open an existing file:
 *
 * ```
 * java.lang.IllegalStateException: A migration from 14 to 15 was required but not found.
 * ```
 *
 * — every query fails, so the app is unusable for anyone who upgrades in place
 * (a fresh install is fine, which is why this stayed hidden). Because the
 * databases hold chat history and provider configuration, "delete the file and
 * start over" is not an acceptable answer either.
 *
 * ### The policy
 * 1. **Before** Room opens a database that already exists on disk, the file is
 *    copied to `<name>.bak-<yyyyMMdd-HHmmss>` and only the newest
 *    [KEEP_BACKUPS] backups are kept. Room itself never writes inside the
 *    `onOpen` callback before a schema check, so the copy has to happen here.
 * 2. `.fallbackToDestructiveMigration(dropAllTables = true)` is installed on both
 *    builders: a version mismatch recreates the tables instead of throwing.
 * 3. [RoomDatabase.Callback.onDestructiveMigration] logs a **WARNING** that names
 *    the backup file, so a user who lost data can be told exactly where the old
 *    database is instead of being told "something went wrong".
 *
 * A *real* migration would be better than a rebuild, but the port cannot write
 * one: `exportSchema = false` in both declarations means there is no schema
 * history in this tree, and the column-by-column history lives in the Android
 * source (which the port compiles verbatim and must not fork). Inventing
 * `ALTER TABLE` statements without that history is a guess that would silently
 * mis-shape user data — worse than rebuilding it from the backup. When a bump is
 * made *in this tree*, the cheap obvious migration belongs here as an
 * `addMigrations(Migration(from, to))` on the builder; the destructive fallback
 * then only covers versions released before it existed.
 */
internal object DatabaseSafety {

    private const val TAG = "DatabaseSafety"

    /** How many `<db>.bak-*` copies to keep. Two covers "the bump, and the one before". */
    const val KEEP_BACKUPS = 2

    /**
     * Copy [file] aside when it exists. Returns the backup it wrote, or null when
     * there was nothing to copy (a first run) or the copy failed.
     *
     * WAL sidecars are copied too: with `journal_mode=WAL` the main file alone can
     * be missing the most recent transactions, and a backup that silently omits
     * the user's last conversation is worse than no backup at all.
     */
    fun backupBeforeOpen(file: File, label: String): File? {
        if (!file.isFile || file.length() == 0L) return null
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val backup = File(file.parentFile, "${file.name}.bak-$stamp")
        return runCatching {
            if (backup.exists()) backup.delete()
            file.copyTo(backup, overwrite = true)
            for (suffix in listOf("-wal", "-shm")) {
                val sidecar = File(file.parentFile, file.name + suffix)
                if (sidecar.isFile) {
                    sidecar.copyTo(File(file.parentFile, backup.name + suffix), overwrite = true)
                }
            }
            AppLogger.info(TAG, "$label: 打开前已备份到 ${backup.absolutePath}")
            prune(file, label)
            backup
        }.onFailure {
            AppLogger.warning(TAG, "$label: 备份失败（${it.message}），继续打开原文件")
        }.getOrNull()
    }

    /** Keep the newest [KEEP_BACKUPS] backups of [file] (WAL sidecars follow their main file). */
    private fun prune(file: File, label: String) {
        val dir = file.parentFile ?: return
        val prefix = file.name + ".bak-"
        val backups = dir.listFiles { f -> f.isFile && f.name.startsWith(prefix) }
            ?.filterNot { it.name.endsWith("-wal") || it.name.endsWith("-shm") }
            ?.sortedByDescending { it.name }
            ?: return
        backups.drop(KEEP_BACKUPS).forEach { old ->
            val removed = runCatching {
                File(dir, old.name + "-wal").takeIf { it.isFile }?.delete()
                File(dir, old.name + "-shm").takeIf { it.isFile }?.delete()
                old.delete()
            }.getOrDefault(false)
            if (removed) AppLogger.info(TAG, "$label: 已删除旧备份 ${old.name}")
        }
    }

    /**
     * The callback both builders install: it only reports, it never changes data.
     * [backup] is the copy taken by [backupBeforeOpen] (null on a first run).
     */
    fun callback(label: String, file: () -> File, backup: File?): RoomDatabase.Callback =
        object : RoomDatabase.Callback() {
            override fun onDestructiveMigration(connection: androidx.sqlite.SQLiteConnection) {
                val db = runCatching { file().absolutePath }.getOrDefault("?")
                val where = backup?.absolutePath
                AppLogger.warning(
                    TAG,
                    "WARNING $label: 数据库 schema 版本不匹配，已按 fallbackToDestructiveMigration " +
                        "重建表结构（db=$db）。" +
                        (
                            if (where != null) {
                                "升级前的数据仍在备份里：$where（连同 -wal 一起恢复即可取回会话）。"
                            } else {
                                "本次没有可用备份（首次运行或备份失败），旧数据无法恢复。"
                            }
                            ),
                )
            }

            override fun onOpen(connection: androidx.sqlite.SQLiteConnection) {
                AppLogger.info(TAG, "$label: 已打开 ${runCatching { file().absolutePath }.getOrDefault("?")}")
            }
        }
}
