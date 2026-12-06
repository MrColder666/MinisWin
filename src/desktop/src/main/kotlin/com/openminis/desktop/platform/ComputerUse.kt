package com.openminis.desktop.platform

import com.openminis.app.logging.AppLogger
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Installs the native Windows computer-use helper that the agent calls through
 * `shell_execute` (the same pattern the iOS build uses for its `apple-*` CLI):
 *
 *   %LOCALAPPDATA%\Minis\bin\minis-computer.cmd   → PowerShell implementation
 *   %LOCALAPPDATA%\Minis\skills\computer-use\SKILL.md
 *
 * The implementation lives in the app's resources so it ships inside the MSI;
 * [install] copies it out once per version and puts the directory on the PATH
 * of every shell command the agent runs.
 */
object ComputerUse {

    // Computed, not captured (v0.9.0, P2-3): AppPaths.root can still change to
    // %TEMP%\Minis during startup, and a `val` froze the unwritable profile's
    // path into every later install()/PATH decision.
    val binDir: Path get() = AppPaths.root.resolve("bin")
    val skillDir: Path get() = AppPaths.root.resolve("skills").resolve("computer-use")
    private val versionFile: Path get() = binDir.resolve(".computer-use-version")
    private const val VERSION = "1"

    /**
     * Copies the helper + skill out of the jar. **Non-fatal by contract**
     * (v0.8.3): it runs during `main()`, and a read-only `%LOCALAPPDATA%` or a
     * missing resource may cost the computer-use helper — it must never cost
     * the launch. Every failure is logged with the exact path it failed on.
     *
     * @return true when the files are in place (or already were).
     */
    fun install(appVersion: String = "1"): Boolean = runCatching {
        Files.createDirectories(binDir)
        Files.createDirectories(skillDir)
        val stamp = versionFile.takeIf { Files.exists(it) }?.let { Files.readString(it).trim() }
        if (stamp == appVersion) return@runCatching true
        copyResource("/computer/minis-computer.ps1", binDir.resolve("minis-computer.ps1"))
        copyResource("/computer/computer-use-SKILL.md", skillDir.resolve("SKILL.md"))
        writeCmdWrapper()
        Files.writeString(versionFile, appVersion)
        AppLogger.info("ComputerUse", "helper installed into $binDir (version $appVersion)")
        true
    }.onFailure {
        AppLogger.error(
            "ComputerUse",
            "install into $binDir failed: ${it::class.simpleName}: ${it.message} — " +
                "computer_use will answer with 'helper not installed'",
        )
    }.getOrDefault(false)

    /** Prepended to PATH for every shell command, so `minis-computer` resolves. */
    fun pathEntry(): String = binDir.toAbsolutePath().toString()

    fun withPath(existing: String?): String =
        if (existing.isNullOrBlank()) pathEntry() else pathEntry() + java.io.File.pathSeparator + existing

    private fun copyResource(resource: String, target: Path) {
        val stream = ComputerUse::class.java.getResourceAsStream(resource) ?: return
        stream.use { Files.copy(it, target, StandardCopyOption.REPLACE_EXISTING) }
    }

    private fun writeCmdWrapper() {
        val cmd = """
            @echo off
            "%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe" -NoProfile -ExecutionPolicy Bypass -File "%~dp0minis-computer.ps1" %*
        """.trimIndent() + "\r\n"
        Files.writeString(binDir.resolve("minis-computer.cmd"), cmd)
    }
}
