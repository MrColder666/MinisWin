package com.openminis.desktop.platform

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

    val binDir: Path = AppPaths.root.resolve("bin")
    val skillDir: Path = AppPaths.root.resolve("skills").resolve("computer-use")
    private val versionFile: Path = binDir.resolve(".computer-use-version")
    private const val VERSION = "1"

    fun install(appVersion: String = "1") {
        runCatching {
            Files.createDirectories(binDir)
            Files.createDirectories(skillDir)
            val stamp = versionFile.takeIf { Files.exists(it) }?.let { Files.readString(it).trim() }
            if (stamp == appVersion) return
            copyResource("/computer/minis-computer.ps1", binDir.resolve("minis-computer.ps1"))
            copyResource("/computer/computer-use-SKILL.md", skillDir.resolve("SKILL.md"))
            writeCmdWrapper()
            Files.writeString(versionFile, appVersion)
        }
    }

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
