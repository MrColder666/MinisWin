package com.openminis.desktop.platform

import com.openminis.app.logging.AppLogger
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Windows counterpart of /var/minis.
 *
 * On iOS/Android the app exposes `/var/minis/{workspace,shared,…}` inside a
 * sandbox. On Windows the same layout lives under `%LOCALAPPDATA%\Minis`.
 *
 * ### Why the root is a `get()`, not a `val` (v0.8.3)
 * A locked-down machine can hand the process a `%LOCALAPPDATA%` that cannot be
 * written (roaming profile on a read-only share, a redirected folder, an
 * antivirus holding the directory). Before v0.8.3 the app carried on anyway:
 * every `mkdirs()` failed silently (`runCatching`), the first preference write
 * threw somewhere deep in the composition and the process died without a word —
 * which is exactly the "点了图标，没有任何反应" report.
 *
 * [ensureWritable] now probes every directory once at startup and the startup
 * can move the whole tree to `%TEMP%\Minis` ([adoptFallbackRoot]). Because of
 * that switch, every path below is a computed property: nothing caches a
 * directory that may be replaced a moment later.
 */
object AppPaths {

    private val TAG = "AppPaths"

    /** `%LOCALAPPDATA%\Minis` — or the user's home when the variable is missing. */
    private val defaultRoot: Path = Paths.get(
        System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"),
        "Minis",
    )

    @Volatile
    private var currentRoot: Path = defaultRoot

    /** The directory the app is really using (may be the %TEMP% fallback). */
    val root: Path get() = currentRoot

    /** The directory the platform gave us, whether or not it was usable. */
    val preferredRoot: Path get() = defaultRoot

    /** True once [adoptFallbackRoot] moved the tree to `%TEMP%\Minis`. */
    @Volatile
    var usingFallbackRoot: Boolean = false
        private set

    val workspace: Path get() = root.resolve("workspace")
    val shared: Path get() = root.resolve("shared")
    val attachments: Path get() = root.resolve("attachments")
    val offloads: Path get() = root.resolve("offloads")
    val memory: Path get() = root.resolve("memory")
    val skills: Path get() = root.resolve("skills")
    val docs: Path get() = root.resolve("docs")
    val config: Path get() = root.resolve("config")
    val logs: Path get() = root.resolve("logs")

    /** Screenshots taken by `browser_use` (`action: screenshot`). */
    val browser: Path get() = root.resolve("browser")

    /** Where Chromium writes downloads (CefDownloadHandler's target folder). */
    val downloads: Path get() = root.resolve("downloads")

    val all: List<Path>
        get() = listOf(root, workspace, shared, attachments, offloads, memory, skills, docs, config, logs, browser, downloads)

    init { all.forEach { runCatching { Files.createDirectories(it) } } }

    /** `%TEMP%\Minis` — the fallback the startup dialog offers. */
    fun fallbackRoot(): Path = Paths.get(System.getProperty("java.io.tmpdir"), "Minis")

    /** Maps a POSIX path the skills/tools use onto the Windows tree. */
    fun translate(path: String): Path = when {
        path.startsWith("/var/minis/") -> root.resolve(path.removePrefix("/var/minis/"))
        path.startsWith("minis://") -> root.resolve(path.removePrefix("minis://"))
        else -> Paths.get(path)
    }

    // ------------------------------------------------------------ writability

    /** One directory's probe result. */
    data class Probe(val dir: Path, val ok: Boolean, val error: String? = null) {
        fun describe(): String = if (ok) "$dir（可写）" else "$dir — ${error ?: "不可写"}"
    }

    /**
     * Creates every root directory and writes + deletes a probe file in each.
     *
     * A `mkdirs()` that returns false or a directory that merely *exists* proves
     * nothing: the failure this catches is a directory that exists but rejects
     * writes (redirected `%LOCALAPPDATA%`, ACL inherited from a read-only parent,
     * a full disk). Nothing here throws — [probe] answers.
     */
    fun ensureWritable(dirs: List<Path> = all): List<Probe> = dirs.map { dir ->
        try {
            Files.createDirectories(dir)
            val probe = File(dir.toFile(), ".minis-write-probe")
            probe.writeText("probe ${System.currentTimeMillis()}")
            val readBack = probe.readText()
            if (!probe.delete()) AppLogger.warning(TAG, "probe file in $dir could not be deleted")
            if (readBack.startsWith("probe ")) Probe(dir, true)
            else Probe(dir, false, "写入后读回的内容不一致")
        } catch (t: Throwable) {
            Probe(dir, false, "${t::class.simpleName}: ${t.message}")
        }
    }

    /**
     * Moves the whole tree to [fallbackRoot] and creates it. Called from the
     * startup dialog's "改用 %TEMP%\\Minis 启动"; also used when the preferred
     * root is unreachable and the user has no way to fix it right now.
     *
     * @return the new probes (all of [all], against the new root).
     */
    fun adoptFallbackRoot(): List<Probe> {
        val previous = currentRoot
        currentRoot = fallbackRoot()
        usingFallbackRoot = true
        AppLogger.warning(TAG, "data directory moved to $currentRoot (was $previous)")
        return ensureWritable()
    }

    /** Diagnostics for 桌面设置. */
    fun describe(): String = buildString {
        append(currentRoot)
        if (usingFallbackRoot) append("（回退目录，原路径 $defaultRoot 不可写）")
    }
}
