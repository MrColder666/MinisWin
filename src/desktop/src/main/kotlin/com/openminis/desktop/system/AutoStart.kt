package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.launch

/**
 * 开机自启 (decision #4) — `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`.
 *
 * Implementation choices, each of which is a requirement rather than a taste:
 *
 *  - **HKCU, not HKLM.** A per-user Run value needs no elevation, so the toggle
 *    works for a `perUserInstall` jpackage image (which is what this app ships);
 *    a machine-wide key would need an admin prompt on every flip.
 *  - **`reg.exe` with an argument vector.** `ProcessBuilder(listOf("reg.exe", "add", …))`
 *    never involves `cmd.exe`, so nothing in the exe path or the value can be
 *    re-interpreted as a shell metacharacter. The value itself is explicitly
 *    quoted (`"C:\Path With Spaces\Minis.exe"`), which is what the Run key
 *    expects — unquoted paths with spaces are the classic autostart failure.
 *  - **Hard timeout, no exceptions.** Every call goes through [PowerShell.run]
 *    (5 s) and returns a [Status]; a broken registry permission shows up as
 *    `error` in 桌面设置 instead of crashing the toggle.
 *  - **Round-trip status.** [status] reads the key back and compares it with the
 *    current launcher, so the switch can show "已开启" vs "已开启 · 指向另一个路径"
 *    when the user moved or reinstalled the app.
 */
object AutoStart {

    private const val TAG = "AutoStart"

    /** The key the Run value lives in (per-user, no admin). */
    const val RUN_KEY: String = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run"

    /** The value name. Deliberately stable: an upgrade overwrites the same value. */
    const val VALUE_NAME: String = "Minis"

    private const val TIMEOUT_MS = 5_000L

    data class Status(
        val enabled: Boolean = false,
        /** Raw value the Run key holds, quoted, exactly as Windows reads it. */
        val command: String? = null,
        /** The launcher this process would register. */
        val currentExe: String? = null,
        /** The Run value points at *this* launcher. */
        val matchesCurrentExe: Boolean = false,
        /** Populated when the registry could not be read/written at all. */
        val error: String? = null,
        /** Human line for 桌面设置 ("已开启 …"). */
        val message: String = "",
    ) {
        val isOn: Boolean get() = enabled
        val isStale: Boolean get() = enabled && !matchesCurrentExe
    }

    /**
     * Write `HKCU\...\Run\Minis = "<Minis.exe>"`. Idempotent.
     * Returns the status read back after the write, so the UI never shows an
     * optimistic state the registry does not actually hold.
     */
    fun enable(): Status {
        val exe = AppIdentity.executable
        if (exe == null) {
            return Status(
                currentExe = null,
                error = "no-launcher",
                message = "只有打包后的 Minis.exe 能开机自启；当前是开发运行（javaw.exe）。",
            )
        }
        val value = "\"${exe.absolutePath}\""
        val result = writeRunValue(value)
        if (!result.ok) {
            return Status(
                currentExe = exe.absolutePath,
                error = result.error ?: "reg add failed (${result.exitCode})",
                message = "写入注册表失败：${describe(result)}",
            )
        }
        AppLogger.info(TAG, "autostart enabled -> $value")
        return status().copy(message = "已开启：登录 Windows 后自动启动 Minis。")
    }

    /** Delete the Run value. A missing value counts as success. */
    fun disable(): Status {
        val result = reg(listOf("delete", RUN_KEY, "/v", VALUE_NAME, "/f"))
        val current = status()
        // Exit code 1 with "unable to find" means it was already off — that is a
        // successful outcome for a "turn it off" request, not an error.
        if (!result.ok && current.enabled) {
            return current.copy(
                error = result.error ?: "reg delete failed (${result.exitCode})",
                message = "删除注册表项失败：${describe(result)}",
            )
        }
        AppLogger.info(TAG, "autostart disabled")
        return current.copy(message = "已关闭：登录时不再自动启动。")
    }

    /** Read the Run value back. Never throws. */
    fun status(): Status {
        val exe = AppIdentity.executable?.absolutePath
        val result = reg(listOf("query", RUN_KEY, "/v", VALUE_NAME))
        if (result.error != null) {
            return Status(currentExe = exe, error = result.error, message = "无法读取注册表：${result.error}").also {
                lastStatus = it
            }
        }
        if (result.exitCode != 0) {
            // "ERROR: The system was unable to find the specified registry key
            // or value." — not an error for us: it just means autostart is off.
            return Status(enabled = false, currentExe = exe).also { lastStatus = it }
        }
        val command = parseValueData(result.output)
        if (command.isNullOrBlank()) {
            return Status(enabled = false, currentExe = exe).also { lastStatus = it }
        }
        val unquoted = command.trim().removeSurrounding("\"")
        return Status(
            enabled = true,
            command = command,
            currentExe = exe,
            matchesCurrentExe = exe != null && unquoted.equals(exe, ignoreCase = true),
        ).also { lastStatus = it }
    }

    /**
     * The most recent [status], or null before the first query. 桌面设置 opens
     * with this so the switch does not start out saying "已关闭" and flip a
     * moment later.
     */
    fun cached(): Status? = lastStatus

    /**
     * Starts the `reg query` **off the startup thread** (v0.8.3).
     *
     * [status] is a child process with a 5 s timeout. `SystemIntegration.install`
     * used to call it inline just to put the answer in a log line, so on a
     * machine where `reg.exe` is slow (or blocked by policy) the window appeared
     * up to five seconds late — with the user already concluding it had not
     * started. The window now comes first and this fills [cached] behind it.
     */
    fun prefetch() {
        if (prefetchStarted.compareAndSet(false, true)) {
            scope.launch { runCatching { status() } }
        }
    }

    @Volatile
    private var lastStatus: Status? = null

    private val prefetchStarted = java.util.concurrent.atomic.AtomicBoolean(false)

    private val scope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO +
            com.openminis.desktop.system.CrashHandler.handler("autostart"),
    )

    /**
     * `reg query` prints
     * `    Minis    REG_SZ    "C:\…\Minis.exe"` — take everything after the type
     * word, which is the value data verbatim (it may itself contain spaces).
     */
    private fun parseValueData(output: String): String? {
        for (line in output.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith(VALUE_NAME, ignoreCase = true)) continue
            val index = trimmed.indexOf("REG_SZ", ignoreCase = true)
            if (index < 0) continue
            return trimmed.substring(index + "REG_SZ".length).trim().ifEmpty { null }
        }
        return null
    }

    /**
     * Write the Run value through a **`.reg` import**, not `reg add /d <path>`
     * (v0.8.6, audit A P1-6).
     *
     * `reg add … /d "C:\\Users\\张伟\\…\\Minis.exe"` puts the path on a command
     * line, which Windows hands to the child in the ANSI code page: for a Chinese
     * profile the value lands as `C:\\Users\\????\\…` and autostart silently points
     * nowhere. A `.reg` file is UTF-16LE (with the standard header + BOM), so the
     * path survives byte-exactly; only the ASCII file name is on the command line,
     * resolved against the support directory that [PowerShell.run] sets as the
     * child's working directory (a wide `lpCurrentDirectory`).
     */
    private fun writeRunValue(value: String): PowerShell.Result {
        val file = java.io.File(AppIdentity.supportDir(), "autostart-$VALUE_NAME.reg")
        return try {
            val escaped = value.replace("\\", "\\\\").replace("\"", "\\\"")
            val text = buildString {
                append("Windows Registry Editor Version 5.00\r\n\r\n")
                append("[HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Run]\r\n")
                append("\"$VALUE_NAME\"=\"$escaped\"\r\n")
            }
            // UTF-16LE + BOM: the encoding regedit itself exports.
            file.writeBytes(
                byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + text.toByteArray(Charsets.UTF_16LE),
            )
            val result = reg(listOf("import", file.name))
            if (result.ok) {
                AppLogger.info(TAG, "autostart value written from ${file.name}")
            } else {
                AppLogger.warning(TAG, "reg import failed (${result.exitCode}): ${result.output.take(200)}")
            }
            result
        } finally {
            runCatching { file.delete() }
        }
    }

    private fun reg(args: List<String>): PowerShell.Result {
        val regExe = PowerShell.reg ?: return PowerShell.Result(
            exitCode = -1, output = "", timedOut = false, durationMs = 0,
            error = "reg.exe not found",
        )
        return PowerShell.run(listOf(regExe.absolutePath) + args, TIMEOUT_MS)
    }

    private fun describe(result: PowerShell.Result): String = when {
        result.error != null -> result.error!!
        result.timedOut -> "超时"
        else -> result.output.ifBlank { "exit ${result.exitCode}" }.take(200)
    }

    /** For 桌面设置: the exact value that would be written (quoted). */
    fun plannedValue(): String? = AppIdentity.executable?.let { "\"${it.absolutePath}\"" }
}
