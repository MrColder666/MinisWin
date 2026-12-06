package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit

/**
 * The one place this package is allowed to spawn a Windows process.
 *
 * Two rules, both from the brief and both enforced here rather than at the call
 * sites:
 *
 *  1. **Never flash a console.** `powershell.exe`/`reg.exe` are console-subsystem
 *     programs; started from a GUI process they can pop a black window for a
 *     frame. Every caller therefore either goes through `wscript.exe` (no console
 *     of its own, child started with window style 0 — see `toast-hidden.vbs`) or
 *     passes `-WindowStyle Hidden`, and [run] always redirects the child's
 *     stdout/stderr into pipes.
 *  2. **Never block forever.** [run] has a hard timeout, kills the child on
 *     expiry (`destroyForcibly`, then the whole tree), and returns a result
 *     object instead of throwing — a missing helper or a policy-blocked
 *     PowerShell is a *reported* state, not an exception that can take down a
 *     notification path.
 *
 * No shell is involved: the argument vector is passed to `ProcessBuilder`
 * verbatim, so a session title or a file path containing `&`, `"` or `%` is
 * never re-parsed by `cmd.exe` (this is also why autostart does not build a
 * command string).
 *
 * ### Encodings (v0.8.6, audit A P1-6 / P2-19)
 *
 * An argument vector is *not* Unicode-safe on this platform: the JDK 17 launcher
 * hands the child process an ANSI (`CreateProcessA`-style) command line, and
 * PowerShell 5.1 decodes it with the ANSI code page. On a machine whose profile
 * is `C:\Users\张伟` every non-ASCII code unit therefore arrives as `?`, which is
 * why the toast helper could not find its own script and why a shortcut created
 * from `-ExePath` pointed at a mojibake path.
 *
 * The rule that follows: **nothing non-ASCII ever goes on a command line.**
 *  - Values are passed with `-EncodedCommand` (base64 of UTF-16LE, ASCII by
 *    construction) — see [encodedCommand] / [psLiteral], used by
 *    [ToastHelper] and by the dock terminal's bootstrap.
 *  - Script failures are decoded with the code page the child actually wrote:
 *    UTF-8 first (our helpers set `[Console]::OutputEncoding` to UTF-8), then
 *    the ANSI/OEM code page for tools like `reg.exe` that write the OEM one.
 */
internal object PowerShell {

    private const val TAG = "PowerShell"

    /** Output kept from a helper run: diagnostics only, never user content worth more. */
    private const val MAX_OUTPUT_BYTES = 16 * 1024

    data class Result(
        val exitCode: Int,
        val output: String,
        val timedOut: Boolean,
        val durationMs: Long,
        /** Set when the process could not be started at all. */
        val error: String? = null,
    ) {
        val ok: Boolean get() = !timedOut && error == null && exitCode == 0
    }

    private val systemRoot: String
        get() = System.getenv("SystemRoot") ?: "C:\\Windows"

    /** Windows PowerShell 5.1 — the documented no-dependency WinRT host. */
    val powershell: File? by lazy { existing("$systemRoot\\System32\\WindowsPowerShell\\v1.0\\powershell.exe") }

    /** PowerShell 7, used only when 5.1 is absent (WinRT projections still work). */
    val pwsh: File? by lazy { findOnPath("pwsh.exe") }

    /** The host used for the console-less path. */
    val wscript: File? by lazy { existing("$systemRoot\\System32\\wscript.exe") }

    /** `reg.exe` — autostart reads/writes; argument vector, never a command string. */
    val reg: File? by lazy { existing("$systemRoot\\System32\\reg.exe") }

    fun host(): File? = powershell ?: pwsh

    fun isAvailable(): Boolean = host() != null

    // -- Encoding-safe argument passing ----------------------------------------

    /**
     * `-EncodedCommand` payload: base64 of UTF-16LE.
     *
     * This is the one form that survives the ANSI argv round-trip, because the
     * command line then contains nothing but `[A-Za-z0-9+/=]`. Every non-ASCII
     * character — a script path under `C:\Users\张伟`, a shortcut path, a toast
     * body — travels *inside* this string and cannot be re-encoded by the OS.
     */
    fun encodedCommand(script: String): String =
        java.util.Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))

    /**
     * A PowerShell single-quoted literal. Single quotes are the only character
     * that needs doubling, and nothing is interpolated inside them — so a path
     * with `$`, `` ` `` or `"` (all common in user names) is inert.
     */
    fun psLiteral(value: String): String = "'" + value.replace("'", "''") + "'"

    /**
     * Build a bootstrap script that runs [scriptFile] with [parameters] and
     * propagates its exit code, with the console code page pinned to UTF-8.
     *
     * `[Console]::OutputEncoding` is set *before* the script runs so its own
     * stdout/stderr bytes are UTF-8 regardless of the machine's OEM code page
     * (`chcp 65001` is the same thing via the console, which a piped child does
     * not have).
     */
    fun bootstrapScript(scriptFile: File, parameters: List<Pair<String, String>>): String {
        val args = parameters.joinToString(" ") { (name, value) -> "-$name ${psLiteral(value)}" }
        return buildString {
            appendLine("\$ErrorActionPreference = 'Stop'")
            appendLine("try { [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding \$false } catch { }")
            appendLine("& ${psLiteral(scriptFile.absolutePath)} $args")
            appendLine("exit \$LASTEXITCODE")
        }
    }

    /**
     * Run [command] (executable + arguments) and wait at most [timeoutMs].
     * Always returns; failures are in [Result.error] / [Result.exitCode].
     */
    fun run(command: List<String>, timeoutMs: Long): Result {
        val startedAt = System.nanoTime()
        val out = ByteArrayOutputStream()
        var process: Process? = null
        return try {
            val builder = ProcessBuilder(command)
            builder.redirectErrorStream(true)
            // The helpers must not inherit a user's working directory deeply inside
            // the app tree (a relative path in a script would land somewhere odd).
            builder.directory(AppIdentity.supportDir())
            // A local `val` (not the nullable field) so the reader thread can
            // capture it and the rest of the function can use it non-null.
            val started = builder.start()
            process = started
            val reader = Thread {
                runCatching {
                    started.inputStream.use { input ->
                        val buffer = ByteArray(4096)
                        while (true) {
                            val n = input.read(buffer)
                            if (n <= 0) break
                            if (out.size() < MAX_OUTPUT_BYTES) out.write(buffer, 0, n)
                        }
                    }
                }
            }.apply { isDaemon = true; name = "minis-shell-reader"; start() }

            val finished = started.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
            if (!finished) {
                killTree(started)
                reader.join(500)
                val text = decode(out.toByteArray()).trim()
                AppLogger.warning(TAG, "timed out after ${timeoutMs}ms: ${command.firstOrNull()} ${text.take(200)}")
                return Result(-1, text, timedOut = true, durationMs = elapsedMs(startedAt))
            }
            reader.join(1000)
            Result(
                exitCode = started.exitValue(),
                output = decode(out.toByteArray()).trim(),
                timedOut = false,
                durationMs = elapsedMs(startedAt),
            )
        } catch (t: Throwable) {
            runCatching { process?.let { killTree(it) } }
            AppLogger.warning(TAG, "cannot run ${command.firstOrNull()}: ${t.message}")
            Result(-1, "", timedOut = false, durationMs = elapsedMs(startedAt), error = t.message ?: t::class.java.simpleName)
        }
    }

    /**
     * Decode a helper's stdout/stderr with the encoding the child actually used.
     *
     * PowerShell writes UTF-8 whenever the script pins `[Console]::OutputEncoding`
     * (both bundled helpers do, see [bootstrapScript]) and PowerShell 7 always
     * does. `reg.exe` cannot be told, and writes the **OEM** code page — decoding
     * that as UTF-8 produced the mojibake diagnostics of audit A P2-19.
     *
     * So: strict UTF-8 first; only when the bytes are not valid UTF-8 fall back
     * to the platform's ANSI/OEM code page (`native.encoding`, i.e. CP936 on a
     * Chinese Windows). Valid UTF-8 is never re-interpreted, so a message that
     * happens to contain Chinese stays correct.
     */
    private fun decode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val strict = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        runCatching { return strict.decode(ByteBuffer.wrap(bytes)).toString() }
        return runCatching { String(bytes, consoleCharset()) }.getOrDefault(String(bytes, Charsets.ISO_8859_1))
    }

    /** The code page this machine's console tools write (`native.encoding` on 17+). */
    private fun consoleCharset(): Charset {
        val name = System.getProperty("native.encoding")
            ?: System.getProperty("sun.jnu.encoding")
            ?: "windows-1252"
        return runCatching { Charset.forName(name) }.getOrDefault(Charsets.ISO_8859_1)
    }

    private fun killTree(process: Process) {
        runCatching {
            // Children first: the toast helper starts PowerShell from wscript, and
            // killing only the parent would leave a PowerShell behind.
            process.descendants().forEach { it.destroyForcibly() }
        }
        runCatching { process.destroyForcibly() }
    }

    private fun elapsedMs(startedAt: Long): Long = (System.nanoTime() - startedAt) / 1_000_000

    private fun existing(path: String): File? = runCatching {
        File(path).takeIf { it.isFile }
    }.getOrNull()

    private fun findOnPath(name: String): File? {
        val path = System.getenv("PATH") ?: return null
        return path.split(File.pathSeparatorChar)
            .asSequence()
            .filter { it.isNotBlank() }
            .map { File(it, name) }
            .firstOrNull { runCatching { it.isFile }.getOrDefault(false) }
    }
}
