package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * The desktop's own settings: everything `docs/DESKTOP-SHELL.md` decided about
 * the **Windows shell** (decisions #3, #4, #6, #7, #8) that the upstream
 * settings screens know nothing about.
 *
 * Those screens are upstream files compiled verbatim (`port/upstream-files.txt`)
 * and cannot be edited, so the shell gets its own surface — `DesktopSettingsScreen`
 * in this package, opened from the tray's **桌面设置** entry — and its own store:
 *
 * | key | meaning |
 * |---|---|
 * | `closeToTray` | decision #3: closing the window minimises to the tray (default) |
 * | `notifyEnabled` … | decisions #6/#7: which of the four events toast, and only when away |
 * | `toastEnabled` | use the WinRT toast before falling back to a tray balloon |
 * | `toastViaWscript` | launch PowerShell through `wscript.exe` so no console flashes |
 *
 * Storage is `%LOCALAPPDATA%\Minis\config\desktop.json` — the "existing settings
 * mechanism" for the desktop, which is a JSON/plain file under that directory
 * (`dock.txt`, `aumid.txt` and the shell's scripts live there too). Writes are
 * atomic (temp file + move) so a crash mid-write cannot leave a half-written
 * config that would reset the user's choices, and *every* read is
 * fault-tolerant: a missing, unreadable or partially unknown file yields the
 * defaults instead of failing the launch.
 */
data class DesktopConfig(
    /** #3: 关闭窗口 → 最小化到托盘 (true) / 真退出 (false). */
    val closeToTray: Boolean = true,
    /** #6: master switch for all four notification kinds. */
    val notifyEnabled: Boolean = true,
    /** #6 ① 等你回答 (user_ask / 权限确认 / 需要拍板). */
    val notifyUserAsk: Boolean = true,
    /** #6 ② 回合结束. */
    val notifyTurnEnd: Boolean = true,
    /** #6 ③ 后台任务完成. */
    val notifyBackgroundJob: Boolean = true,
    /** #6 ④ 错误失败. */
    val notifyFailure: Boolean = true,
    /** #7: only while the app is *not* in the foreground. */
    val notifyOnlyWhenAway: Boolean = true,
    /** #8: WinRT toast + AUMID shortcut; when false the tray balloon is used. */
    val toastEnabled: Boolean = true,
    /** Launch PowerShell through `wscript.exe` (no console flash). */
    val toastViaWscript: Boolean = true,
    /** Bookkeeping: the helper scripts were extracted for this app version. */
    val helperVersion: String = "",
) {
    fun allows(kind: Notifier.Kind): Boolean = notifyEnabled && when (kind) {
        Notifier.Kind.USER_ASK -> notifyUserAsk
        Notifier.Kind.TURN_END -> notifyTurnEnd
        Notifier.Kind.BACKGROUND_JOB -> notifyBackgroundJob
        Notifier.Kind.FAILURE -> notifyFailure
    }
}

object DesktopSettings {

    private const val TAG = "DesktopSettings"
    private const val FILE_NAME = "desktop.json"

    private val _config = MutableStateFlow(load())

    /** Live state; the settings screen and the notifier both collect this. */
    val config: StateFlow<DesktopConfig> = _config.asStateFlow()

    fun current(): DesktopConfig = _config.value

    /** Where the file lives (shown in 桌面设置 so "why did my setting not stick" is answerable). */
    val file: File get() = AppPaths.config.resolve(FILE_NAME).toFile()

    /**
     * Apply [transform] and persist. Returns the new config. A failed write is
     * logged and the in-memory value still changes, so the toggle the user just
     * flipped behaves correctly for this session instead of snapping back.
     */
    fun update(transform: (DesktopConfig) -> DesktopConfig): DesktopConfig {
        val next = transform(_config.value)
        _config.value = next
        save(next)
        return next
    }

    // -- Persistence -----------------------------------------------------------

    private fun load(): DesktopConfig {
        val defaults = DesktopConfig()
        return runCatching {
            val file = file
            if (!file.isFile) return@runCatching defaults
            val json = JSONObject(file.readText(Charsets.UTF_8))
            // `optBoolean(name, default)` ignores missing keys and unknown
            // types, so an older/newer file still loads field by field.
            defaults.copy(
                closeToTray = json.optBoolean("closeToTray", defaults.closeToTray),
                notifyEnabled = json.optBoolean("notifyEnabled", defaults.notifyEnabled),
                notifyUserAsk = json.optBoolean("notifyUserAsk", defaults.notifyUserAsk),
                notifyTurnEnd = json.optBoolean("notifyTurnEnd", defaults.notifyTurnEnd),
                notifyBackgroundJob = json.optBoolean("notifyBackgroundJob", defaults.notifyBackgroundJob),
                notifyFailure = json.optBoolean("notifyFailure", defaults.notifyFailure),
                notifyOnlyWhenAway = json.optBoolean("notifyOnlyWhenAway", defaults.notifyOnlyWhenAway),
                toastEnabled = json.optBoolean("toastEnabled", defaults.toastEnabled),
                toastViaWscript = json.optBoolean("toastViaWscript", defaults.toastViaWscript),
                helperVersion = json.optString("helperVersion", defaults.helperVersion),
            )
        }.onFailure {
            AppLogger.warning(TAG, "desktop.json unreadable, using defaults: ${it.message}")
        }.getOrDefault(defaults)
    }

    private fun save(config: DesktopConfig) {
        runCatching {
            val file = file
            Files.createDirectories(file.parentFile.toPath())
            val json = JSONObject()
                .put("closeToTray", config.closeToTray)
                .put("notifyEnabled", config.notifyEnabled)
                .put("notifyUserAsk", config.notifyUserAsk)
                .put("notifyTurnEnd", config.notifyTurnEnd)
                .put("notifyBackgroundJob", config.notifyBackgroundJob)
                .put("notifyFailure", config.notifyFailure)
                .put("notifyOnlyWhenAway", config.notifyOnlyWhenAway)
                .put("toastEnabled", config.toastEnabled)
                .put("toastViaWscript", config.toastViaWscript)
                .put("helperVersion", config.helperVersion)
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(json.toString(2), Charsets.UTF_8)
            runCatching {
                Files.move(
                    tmp.toPath(), file.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE,
                )
            }.onFailure {
                // Some AV/network installs refuse ATOMIC_MOVE; a plain replace is
                // still better than losing the setting.
                Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }.onFailure {
            AppLogger.warning(TAG, "desktop.json not saved: ${it.message}")
        }
    }
}
