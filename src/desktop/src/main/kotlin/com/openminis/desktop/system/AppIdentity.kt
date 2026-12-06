package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import java.io.File
import java.nio.file.Files

/**
 * One place for "who am I" on Windows: the launcher executable, the
 * AppUserModelID, and the two directories the shell owns
 * (`%LOCALAPPDATA%\Minis\config` for settings, `…\system` for the helper scripts).
 *
 * ### Why an AppUserModelID at all
 * An unpackaged Win32 app can show a Windows 10/11 toast only if the AUMID it
 * posts with is registered — the documented way is a Start-Menu shortcut that
 * carries `System.AppUserModel.ID`. [AUMID] is that identity; it is written to
 * `config\aumid.txt` at startup so the value is inspectable (and changeable)
 * without reading the binary, and the shortcut is created by
 * `resources/system/toast.ps1 -Mode register`.
 *
 * ### Finding Minis.exe
 * jpackage's launcher sets the `jpackage.app-path` system property to the
 * launcher it started. A `gradle run` has no launcher (the "exe" would be
 * `javaw.exe`), and autostart must not be offered for that, so the resolved
 * value is only accepted when it is an existing `*.exe` that is not a JVM.
 */
object AppIdentity {

    private const val TAG = "AppIdentity"

    /**
     * `Company.Product.Component`, ≤ 128 chars, no spaces — the rules Windows
     * puts on an explicit AppUserModelID. Changing it invalidates every existing
     * Start-Menu shortcut, so it is versioned by hand and never derived from a
     * mutable value.
     */
    const val AUMID: String = "OpenMinis.MinisWin.Desktop"

    const val APP_NAME: String = "Minis"

    /** Helper scripts + generated icons live here (not in `config`, which is user data). */
    fun supportDir(): File = AppPaths.root.resolve("system").toFile().also { it.mkdirs() }

    fun configDir(): File = AppPaths.config.toFile().also { it.mkdirs() }

    fun aumidFile(): File = File(configDir(), "aumid.txt")

    /** `%APPDATA%\Microsoft\Windows\Start Menu\Programs\Minis.lnk` (what `toast.ps1` writes). */
    fun startMenuShortcut(): File? {
        val appData = System.getenv("APPDATA") ?: return null
        return File(appData, "Microsoft\\Windows\\Start Menu\\Programs\\${APP_NAME}.lnk")
    }

    /**
     * The app's launcher (`Minis.exe`), or null in a `gradle run`/IDE session.
     * Cached: the value cannot change while the process lives, and every caller
     * is on a UI or notification path.
     */
    val executable: File? by lazy { resolveExecutable() }

    /** True when autostart/toast registration can name a real Windows launcher. */
    val hasLauncher: Boolean get() = executable != null

    /**
     * The AUMID to post with: `config\aumid.txt` when it holds a usable value,
     * otherwise [AUMID] (written to that file so the next launch reads the same
     * one). Never throws — a read-only config directory just means the constant.
     */
    fun aumid(): String {
        val file = aumidFile()
        val stored = runCatching { if (file.isFile) file.readText(Charsets.UTF_8).trim() else null }
            .getOrNull()
        if (stored != null && isValidAumid(stored)) return stored
        runCatching {
            Files.createDirectories(file.parentFile.toPath())
            file.writeText(AUMID, Charsets.UTF_8)
        }.onFailure { AppLogger.warning(TAG, "aumid.txt not written: ${it.message}") }
        return AUMID
    }

    /** Windows rejects an AUMID over 128 chars or containing spaces. */
    private fun isValidAumid(value: String): Boolean =
        value.isNotEmpty() && value.length <= 128 && value.none { it.isWhitespace() }

    private fun resolveExecutable(): File? {
        val candidates = buildList {
            // jpackage launcher (the packaged app) — the only value that is
            // already the right thing for the Run key and the shortcut.
            System.getProperty("jpackage.app-path")?.let { add(File(it)) }
            // A `createDistributable` image started directly from Explorer.
            runCatching {
                ProcessHandle.current().info().command().orElse(null)?.let { add(File(it)) }
            }
        }
        val exe = candidates.firstOrNull { file ->
            runCatching {
                file.isFile && file.name.endsWith(".exe", ignoreCase = true) &&
                    !file.name.startsWith("java", ignoreCase = true) &&
                    !file.name.startsWith("javaw", ignoreCase = true)
            }.getOrDefault(false)
        }
        if (exe == null) {
            AppLogger.info(
                TAG,
                "no Minis.exe (dev run): autostart and toast registration stay off; " +
                    "jpackage.app-path=${System.getProperty("jpackage.app-path")}",
            )
        }
        return exe
    }
}
