package com.openminis.app.data.db

import androidx.room.RoomDatabase
import com.openminis.app.logging.AppLogger
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Backup + schema-upgrade policy shared by [AppDatabase] and [ProviderDatabase]
 * (v0.8.6, audit A P1-10; reworked in v0.9.0).
 *
 * ### The defect it exists for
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
 * ### v0.9.0 — a backup is for the migration, not for every launch
 * v0.8.7 copied the whole database (main file **plus** `-wal`/`-shm`) on *every*
 * open, as soon as the file existed: 100 MB of chat history re-copied at each
 * start, on whatever thread first touched the repository — on a cold start the
 * EDT — and then pruned down to two copies, which means 100 MB of writes + 100 MB
 * of deletes per launch, every launch, forever.
 *
 * Now the header is read first ([onDiskUserVersion], 100 bytes, no SQLite
 * connection, no lock, works read-only) and the copy only happens when the
 * on-disk `user_version` **differs** from the version this build will open — i.e.
 * exactly when a migration (or the destructive fallback) is about to run. A
 * `user_version` that matches costs one small read and nothing else.
 *
 * ### v0.9.0 — a truncated copy is never a "good" backup
 * v0.8.7 wrote straight to the final `.bak-…` name, so a disk-full or killed
 * launch left a half file with a perfectly valid name; [prune] then counted it as
 * the newest backup and deleted a complete older one. Now every copy goes to
 * `<name>.part`, is fsynced, and is renamed with `Files.move(ATOMIC_MOVE)`;
 * anything left over from a failure is deleted and never considered.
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
     * Offset of `user_version` in the SQLite file header (bytes 60–63, big
     * endian). Reading it needs no connection: the header is always the first
     * 100 bytes of the file, even when the database is in WAL mode.
     */
    private const val USER_VERSION_OFFSET = 60L

    private const val SQLITE_MAGIC = "SQLite format 3"

    /** One thread is enough: backups are rare (a schema bump), and serialising them avoids two copies racing. */
    private val io = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "db-backup").apply { isDaemon = true }
    }

    /**
     * Copy [file] aside **only when a schema change makes it worth keeping**.
     * Returns the backup it wrote, or null when there was nothing to do (a first
     * run, an unchanged version, or a failed copy).
     *
     * @param builtVersion the `version =` of the `@Database` that is about to
     *                     open the file. A file whose `user_version` equals this
     *                     opens in place with no backup at all.
     * @param force        take a copy regardless (used right before a migration
     *                     that this build ships in-tree).
     */
    fun backupBeforeOpen(file: File, label: String, builtVersion: Int, force: Boolean = false): File? {
        if (!file.isFile || file.length() == 0L) return null

        val magic = runCatching { readMagic(file) }.getOrNull()
        if (magic != null && !magic.startsWith(SQLITE_MAGIC)) {
            // Not a SQLite file: Room will fail on it anyway, and copying 100 MB
            // of something else helps nobody.
            AppLogger.warning(TAG, "$label: ${file.name} 不是 SQLite 文件（头部=${magic.take(16)}），跳过备份")
            return null
        }
        val onDisk = onDiskUserVersion(file)
        if (!force && onDisk != null && onDisk == builtVersion) {
            // The common case, and the whole point of v0.9.0: no copy at all.
            return null
        }

        val reason = when {
            force -> "强制备份"
            onDisk == null -> "无法读取 user_version"
            else -> "user_version=$onDisk → 本次将打开 $builtVersion（需要迁移/重建）"
        }
        AppLogger.info(TAG, "$label: $reason，开始备份 ${file.name}（${file.length() / 1024} KB）")

        // The copy itself runs on the IO thread; the caller — which on a cold
        // start is the EDT — waits, but only in the migration case above.
        val task = runCatching { io.submit<File?> { copyWithSiblings(file, label) } }.getOrNull() ?: return null
        return runCatching { task.get(120, TimeUnit.SECONDS) }
            .onFailure { AppLogger.warning(TAG, "$label: 备份未完成（${it.message}），继续打开原文件") }
            .getOrNull()
    }

    /** The `user_version` recorded in the file header, or null when it cannot be read. */
    fun onDiskUserVersion(file: File): Int? = runCatching {
        if (!file.isFile || file.length() < USER_VERSION_OFFSET + 4) return@runCatching null
        RandomAccessFile(file, "r").use { raf ->
            raf.seek(USER_VERSION_OFFSET)
            val b = ByteArray(4)
            raf.readFully(b)
            ((b[0].toInt() and 0xFF) shl 24) or
                ((b[1].toInt() and 0xFF) shl 16) or
                ((b[2].toInt() and 0xFF) shl 8) or
                (b[3].toInt() and 0xFF)
        }
    }.getOrNull()

    private fun readMagic(file: File): String = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val b = ByteArray(16)
            val read = raf.read(b)
            if (read <= 0) "" else String(b, 0, read, Charsets.US_ASCII)
        }
    }.getOrDefault("")

    /** One timestamped copy of the main file and its WAL sidecars. Runs on [io]. */
    private fun copyWithSiblings(file: File, label: String): File? {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val backup = File(file.parentFile, "${file.name}.bak-$stamp")
        return runCatching {
            if (backup.exists()) backup.delete()
            copyAtomically(file, backup)
            // WAL sidecars are copied too: with `journal_mode=WAL` the main file
            // alone can be missing the most recent transactions, and a backup
            // that silently omits the user's last conversation is worse than no
            // backup at all.
            for (suffix in listOf("-wal", "-shm")) {
                val sidecar = File(file.parentFile, file.name + suffix)
                if (sidecar.isFile) copyAtomically(sidecar, File(file.parentFile, backup.name + suffix))
            }
            AppLogger.info(TAG, "$label: 打开前已备份到 ${backup.absolutePath}")
            prune(file, label)
            backup
        }.onFailure {
            AppLogger.warning(TAG, "$label: 备份失败（${it.message}），继续打开原文件")
        }.getOrNull()
    }

    /**
     * `source` → `target` through `<target>.part` + fsync + ATOMIC_MOVE.
     *
     * v0.8.7's `copyTo` wrote the final name directly: an interrupted copy (disk
     * full, process killed, machine rebooted) left a *truncated file with a valid
     * backup name*, which [prune] then treated as the newest good backup and
     * used to justify deleting a complete older one. A name only ever appears
     * here once the bytes are on disk.
     */
    private fun copyAtomically(source: File, target: File) {
        val part = File(target.parentFile, target.name + PART_SUFFIX)
        runCatching { if (part.exists()) part.delete() }
        try {
            FileChannel.open(source.toPath(), StandardOpenOption.READ).use { input ->
                FileChannel.open(
                    part.toPath(),
                    StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE,
                ).use { output ->
                    val size = input.size()
                    var position = 0L
                    while (position < size) {
                        val moved = input.transferTo(position, size - position, output)
                        if (moved <= 0L) break
                        position += moved
                    }
                    // The rename is only atomic *and durable* after the data is.
                    output.force(true)
                }
            }
            Files.move(part.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        } catch (t: Throwable) {
            runCatching { part.delete() }
            throw t
        }
    }

    /** Suffix of an in-flight copy; never a backup, never counted by [prune]. */
    private const val PART_SUFFIX = ".part"

    /** Keep the newest [KEEP_BACKUPS] backups of [file] (WAL sidecars follow their main file). */
    private fun prune(file: File, label: String) {
        val dir = file.parentFile ?: return
        val prefix = file.name + ".bak-"
        val backups = dir.listFiles { f -> f.isFile && f.name.startsWith(prefix) }
            ?.filterNot {
                // A `.part` is a copy in flight (or a dead one) — it is not a
                // backup and must not push a complete one out of the window.
                it.name.endsWith(PART_SUFFIX) || it.name.endsWith("-wal") || it.name.endsWith("-shm")
            }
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
     * [backup] is the copy taken by [backupBeforeOpen] (null on a first run or an
     * unchanged schema).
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
