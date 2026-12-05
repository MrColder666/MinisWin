package com.openminis.desktop.platform

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Windows counterpart of /var/minis.
 *
 * On iOS/Android the app exposes `/var/minis/{workspace,shared,…}` inside a
 * sandbox. On Windows the same layout lives under %LOCALAPPDATA%\Minis.
 */
object AppPaths {
    val root: Path = Paths.get(
        System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"),
        "Minis",
    ).also { runCatching { Files.createDirectories(it) } }

    val workspace: Path = root.resolve("workspace")
    val shared: Path = root.resolve("shared")
    val attachments: Path = root.resolve("attachments")
    val offloads: Path = root.resolve("offloads")
    val memory: Path = root.resolve("memory")
    val skills: Path = root.resolve("skills")
    val docs: Path = root.resolve("docs")
    val config: Path = root.resolve("config")
    val logs: Path = root.resolve("logs")

    /** Screenshots taken by `browser_use` (`action: screenshot`). */
    val browser: Path = root.resolve("browser")

    /** Where Chromium writes downloads (CefDownloadHandler's target folder). */
    val downloads: Path = root.resolve("downloads")

    val all: List<Path> get() = listOf(root, workspace, shared, attachments, offloads, memory, skills, docs, config, logs, browser, downloads)

    init { all.forEach { runCatching { Files.createDirectories(it) } } }

    /** Maps a POSIX path the skills/tools use onto the Windows tree. */
    fun translate(path: String): Path = when {
        path.startsWith("/var/minis/") -> root.resolve(path.removePrefix("/var/minis/"))
        path.startsWith("minis://") -> root.resolve(path.removePrefix("minis://"))
        else -> Paths.get(path)
    }
}
