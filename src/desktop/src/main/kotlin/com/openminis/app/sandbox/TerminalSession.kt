package com.openminis.app.sandbox

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharsetDecoder
import java.util.concurrent.TimeUnit

/**
 * The interactive shell behind the dock's 终端 tab.
 *
 * Android forks `proot /bin/sh -l -i` onto a real PTY (`PtyBridge.forkExec`).
 * Windows has no `forkpty` reachable from the JVM and no PRoot, so this class
 * runs a *host* shell with pipes and keeps the same public surface:
 *
 *  - the shell is **PowerShell** by default (`powershell.exe -NoLogo -NoProfile
 *    -EncodedCommand <bootstrap>`, see [terminalBootstrap]): it pins the console
 *    encodings to UTF-8, then reads the lines written to its stdin and executes
 *    them in one runspace, so `cd`, `$x` and functions survive between commands. `MINIS_SHELL` overrides it, and
 *    Git for Windows' `bash`/`sh` is the fallback when no PowerShell exists;
 *  - [lines] is what the dock console displays: UTF-8 decoded, ANSI escape
 *    sequences stripped, `\r\n` normalised, bounded to the last 2 000 lines so
 *    rendering stays cheap. [transcript] keeps the same output as one bounded
 *    string for copy/export. They survive switching dock tabs because they live
 *    here, not in the composable;
 *  - [outputBytes] still carries the raw bytes (kept for API parity with the
 *    Android screen's emulator);
 *  - [sendText] / [sendRawBytes] write to the shell's stdin, [sendLine] also
 *    echoes the typed line into the transcript (a pipe never echoes back);
 *  - **Ctrl+C**: a pipe has no termios VINTR, so there is no SIGINT to raise.
 *    [interrupt] says so in the transcript and restarts the shell — that is the
 *    only thing that reliably stops a hung native command here.
 *
 * Pipes mean no PTY line editing and no prompt redraw; that is stated rather
 * than faked.
 */
class TerminalSession(private val context: Context) {

    companion object {
        const val DEFAULT_COLS = 80
        const val DEFAULT_ROWS = 24

        private const val TAG = "TerminalSession"

        /**
         * Transcript cap, in characters. Older output scrolls away.
         *
         * The string form is kept for copy / export only: it is re-shaped on
         * every chunk and must never be what the console *renders* (a single
         * `Text` re-shaping 200 KB per output chunk froze the window).
         */
        private const val MAX_TRANSCRIPT_CHARS = 200_000

        /** Displayed lines kept: a ring buffer, so a chatty command cannot grow the UI. */
        private const val MAX_LINES = 2_000

        /** A line longer than this is broken up instead of being kept as one row. */
        private const val MAX_LINE_CHARS = 8_000

        private data class ShellSpec(val command: List<String>, val label: String)

        /**
         * The bootstrap the terminal runs, passed with `-EncodedCommand`
         * (base64 of UTF-16LE) instead of `-Command -`.
         *
         * ### The byte path that used to break (v0.8.6, audit A P1-6 / P2-19)
         *
         *  - Java writes `sendText()` lines as **UTF-8** bytes into the pipe.
         *  - `powershell.exe -Command -` decodes that pipe with
         *    `[Console]::InputEncoding`, which is the *console code page* (CP936
         *    on a Chinese Windows, CP437 on a US one). A UTF-8 `测` (`E6 B5 8B`)
         *    was therefore read as three CP936 characters and every Chinese
         *    command, path or file name typed in the dock's 终端 produced garbage.
         *  - The same asymmetry ran the other way for output: PowerShell wrote
         *    its own text in the OEM code page while [appendDecoded] decoded
         *    UTF-8, so a Chinese file listing came back as `????`.
         *
         * Setting `[Console]::InputEncoding` *inside* a `-Command -` invocation is
         * too late: PowerShell has already opened the stdin reader with the code
         * page it started with. So the encodings are pinned in a bootstrap that
         * runs before the first read, and only then is stdin consumed — one line
         * per iteration, in the same runspace, so `cd` / `$x` / functions still
         * survive between commands exactly as before.
         *
         * `Invoke-Expression` runs in the caller's scope, which is what keeps
         * `$x = 1` visible to the next line. Ctrl+C is unchanged: a pipe has no
         * SIGINT, [interrupt] restarts the shell.
         *
         * ### v0.9.2: why the previous bootstrap produced no output
         *
         * Observed on a real machine: the dock's 终端 echoed `PS> echo hi` and
         * then printed nothing, plus a stray `#< CLIXML` line. Two independent
         * causes, both inside the old three lines:
         *
         *  1. `[Console]::InputEncoding = …` **throws** in .NET Framework once
         *     `Console.In` has been touched, and with a redirected pipe it has.
         *     The `catch { }` swallowed it — and PowerShell's own error record
         *     still reached stderr, serialised as the `#< CLIXML` blob the user
         *     saw at the top of the terminal.
         *  2. `Invoke-Expression $line` writes to the *pipeline*, and inside an
         *     endless `while` loop that output is buffered until the loop ends —
         *     which it never does. So no command ever showed a result.
         *
         * The bootstrap therefore never touches `[Console]`'s encodings. It opens
         * the standard streams itself with an explicit UTF-8 (no BOM) encoder —
         * a `StreamReader` over `OpenStandardInput()` for the commands, a
         * `StreamWriter` over `OpenStandardOutput()` with `AutoFlush` for the
         * results — and formats each command's output explicitly, so a line is
         * flushed the moment it is produced:
         *
         *     Invoke-Expression $line 2>&1 | Out-String
         *
         * kept in the caller's scope (so `cd`/variables/functions survive), with
         * `2>&1` folding errors into the same text instead of a CLIXML blob.
         */
        private fun terminalBootstrap(): String = buildString {
            appendLine("\$ErrorActionPreference = 'Continue'")
            // PowerShell serialises its "Preparing modules for first use" progress
            // record into a redirected stderr as the `#< CLIXML` blob that showed
            // up at the top of the terminal. Nothing needs progress here.
            appendLine("\$ProgressPreference = 'SilentlyContinue'")
            appendLine("\$__utf8 = New-Object System.Text.UTF8Encoding \$false")
            appendLine("\$__in  = New-Object System.IO.StreamReader([Console]::OpenStandardInput(), \$__utf8)")
            appendLine("\$__out = New-Object System.IO.StreamWriter([Console]::OpenStandardOutput(), \$__utf8)")
            appendLine("\$__out.AutoFlush = \$true")
            appendLine("while (\$true) {")
            appendLine("  \$line = \$__in.ReadLine()")
            appendLine("  if (\$null -eq \$line) { break }")
            appendLine("  if (\$line.Trim().Length -eq 0) { continue }")
            appendLine("  if (\$line.Trim() -eq 'exit') { break }")
            appendLine("  \$text = ''")
            appendLine("  try { \$text = (Invoke-Expression \$line 2>&1 | Out-String) }")
            appendLine("  catch { \$text = \$_.Exception.Message }")
            appendLine("  if (\$text.Length -gt 0) {")
            appendLine("    if (-not \$text.EndsWith([Environment]::NewLine)) { \$text = \$text + [Environment]::NewLine }")
            appendLine("    \$__out.Write(\$text)")
            appendLine("    \$__out.Flush()")
            appendLine("  }")
            appendLine("}")
            appendLine("\$__out.Flush()")
        }

        /**
         * `powershell.exe -EncodedCommand <bootstrap>`.
         *
         * The encoded form is also what makes a Chinese *working directory*
         * (`C:\Users\张伟\…`, the default [workingDirectory] on such a profile)
         * survive: it travels as UTF-16 inside the base64, never as ANSI argv.
         */
        private fun powerShellSpec(exe: String): ShellSpec = ShellSpec(
            listOf(
                exe,
                "-NoLogo",
                "-NoProfile",
                "-ExecutionPolicy", "Bypass",
                "-EncodedCommand",
                com.openminis.desktop.system.PowerShell.encodedCommand(terminalBootstrap()),
            ),
            "PowerShell ($exe)",
        )

        private fun powerShellCandidates(): List<String> {
            val root = System.getenv("SystemRoot") ?: System.getenv("windir") ?: "C:\\Windows"
            return listOf(
                File(root, "System32\\WindowsPowerShell\\v1.0\\powershell.exe").absolutePath,
                "powershell.exe",
                "pwsh.exe",
            )
        }

        /**
         * Linux/CI has no Windows at all; the POSIX shells keep the class usable
         * (and let the desktop build's own tests run on a Linux box).
         */
        private fun posixCandidates(): List<String> = listOfNotNull(
            System.getenv("MINIS_SHELL")?.takeIf { it.isNotBlank() },
            "/bin/sh",
            "/usr/bin/sh",
            "sh",
            "bash",
            "C:\\Program Files\\Git\\bin\\bash.exe",
            "C:\\Program Files\\Git\\usr\\bin\\sh.exe",
            "C:\\Windows\\System32\\bash.exe",
        )

        private fun executableExists(candidate: String): Boolean =
            if (candidate.contains('/') || candidate.contains('\\')) {
                File(candidate).let { it.isFile && it.canExecute() }
            } else {
                runCatching {
                    ProcessBuilder(candidate, "-c", "exit 0")
                        .redirectErrorStream(true).start()
                        .waitFor(2, TimeUnit.SECONDS)
                }.getOrDefault(false)
            }

        /** The shell this session will run, or null when none is installed. */
        private fun pickShell(): ShellSpec? {
            System.getenv("MINIS_SHELL")?.takeIf { it.isNotBlank() }?.let { override ->
                return ShellSpec(listOf(override, "-i"), override)
            }
            powerShellCandidates().firstOrNull { candidate ->
                // powershell.exe takes no `-c exit 0` probe reliably; a bundled
                // absolute path is checkable, the bare names go through PATH.
                if (candidate.contains('\\') || candidate.contains('/')) {
                    File(candidate).isFile
                } else {
                    executableExists(candidate)
                }
            }?.let { return powerShellSpec(it) }
            return posixCandidates().firstOrNull { executableExists(it) }
                ?.let { ShellSpec(listOf(it, "-i"), it) }
        }
    }

    enum class State { IDLE, BOOTING, RUNNING, STOPPED }

    private val _state = MutableStateFlow(State.IDLE)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Raw shell output bytes — API parity with the Android screen's emulator. */
    private val _outputBytes = MutableSharedFlow<ByteArray>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val outputBytes: SharedFlow<ByteArray> = _outputBytes.asSharedFlow()

    /** Display text: UTF-8, ANSI-free, what the dock console renders. */
    private val _transcript = MutableStateFlow("")
    val transcript: StateFlow<String> = _transcript.asStateFlow()

    /**
     * The console *source of truth for rendering*: the last [MAX_LINES] lines,
     * as an immutable list the dock shows in a `LazyColumn`.
     *
     * One `Text` over the whole transcript re-shaped up to 200 000 characters on
     * the UI thread for every 8 KB read — a `dir /s` froze the window until it
     * finished. A line list lets Compose compose only the rows on screen.
     */
    private val _lines = MutableStateFlow<List<String>>(emptyList())
    val lines: StateFlow<List<String>> = _lines.asStateFlow()

    /** Bumped on every [clearOutput] so the UI can wipe its scroll position too. */
    private val _clearVersion = MutableStateFlow(0)
    val clearVersion: StateFlow<Int> = _clearVersion.asStateFlow()

    /**
     * Bumped on **every** change to [lines] (v0.9.0, P2-5).
     *
     * The dock's auto-scroll used to be keyed on `lines.size`, which stops
     * changing once the ring buffer is full: at 2 000 lines the console froze its
     * scroll position and new output piled up below the fold. A monotonic counter
     * keeps firing after the cap.
     */
    private val _revision = MutableStateFlow(0L)
    val revision: StateFlow<Long> = _revision.asStateFlow()

    /** The shell label shown in the console header (`PowerShell (…)`). */
    @Volatile
    var shellLabel: String = "shell"
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var process: Process? = null
    private var readerJob: Job? = null

    /**
     * Bytes typed before the shell had a stdin to write to (v0.9.2).
     *
     * The dock's input box is enabled the moment the tab mounts, and `start()`
     * is asynchronous: the user's first command could therefore reach
     * [sendRawBytes] while `process` was still null, where it was **dropped
     * silently** — the tab had already echoed `PS> <command>` itself, so the
     * console looked like a shell that ignored everything typed into it
     * (observed on a real machine: `echo hi` produced an echo and no output).
     * Queued bytes are flushed to the new stdin as soon as the process exists,
     * in order, before the first read.
     */
    private val pendingInput = java.util.concurrent.ConcurrentLinkedQueue<ByteArray>()

    /**
     * Bumped by every [start]. A reader may only publish [State] while its own
     * generation is still the current one (v0.9.0 — see [start]).
     */
    private val generation = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile
    private var sessionId: String? = null

    @Volatile
    private var cols: Int = DEFAULT_COLS

    @Volatile
    private var rows: Int = DEFAULT_ROWS

    private val decoder: CharsetDecoder = Charsets.UTF_8.newDecoder()
    private val stripper = AnsiStripper()
    private val transcriptLock = Any()

    /** Completed lines, oldest first, capped at [MAX_LINES]. Guarded by [transcriptLock]. */
    private val completedLines = java.util.ArrayDeque<String>()

    /** The not-yet-terminated last line (a chunk may end mid-line). Guarded by [transcriptLock]. */
    private val lineBuffer = StringBuilder()

    val isRunning: Boolean get() = _state.value == State.RUNNING

    /** Start the shell. [initialCols]/[initialRows] are kept for API parity. */
    fun start(sessionId: String? = null, initialCols: Int = DEFAULT_COLS, initialRows: Int = DEFAULT_ROWS) {
        if (_state.value == State.RUNNING) return
        this.sessionId = sessionId ?: this.sessionId
        cols = initialCols
        rows = initialRows
        _state.value = State.BOOTING
        // Bumped here, before anything else happens, so a predecessor's reader
        // (still parked in a blocking read) is retired the moment a new shell is
        // being started rather than after it has been published as RUNNING.
        val myGeneration = generation.incrementAndGet()

        val spec = pickShell()
        if (spec == null) {
            _state.value = State.STOPPED
            emitLine("[Minis] 没有找到可用的 shell（powershell.exe / pwsh / sh / bash）。安装 PowerShell，或设置 MINIS_SHELL。")
            return
        }
        shellLabel = spec.label
        val started = runCatching {
            ProcessBuilder(spec.command)
                .directory(workingDirectory())
                .redirectErrorStream(true)
                .start()
        }.getOrElse { e ->
            _state.value = State.STOPPED
            emitLine("[Minis] 无法启动 ${spec.label}: ${e.message}")
            return
        }
        process = started
        _state.value = State.RUNNING
        // Anything typed while the shell was still booting goes to the new stdin
        // now, in order (see [pendingInput]).
        runCatching {
            val out = started.outputStream
            while (true) {
                val queued = pendingInput.poll() ?: break
                out.write(queued)
                out.flush()
            }
        }
        android.util.Log.i(TAG, "shell started: ${spec.label} (session=${this.sessionId ?: "<global>"})")
        emitLine("[Minis] ${spec.label} · ${workingDirectory().absolutePath}")

        decoder.reset()
        stripper.reset()
        // v0.9.0 (P1-3): the shell this reader belongs to. `restart()` (Ctrl+C,
        // 新会话) stops and starts in one go, and the *old* reader is still
        // parked inside a blocking, non-cancellable `read()` when the new shell
        // is already RUNNING — so it used to wake up later and publish STOPPED
        // over it. The tab then saw `!isRunning`, started a second shell and the
        // first one became an orphan.
        readerJob = scope.launch {
            val buffer = ByteArray(8192)
            val input = started.inputStream
            while (isActive) {
                val read = try {
                    input.read(buffer)
                } catch (_: Exception) {
                    break
                }
                // Cancellation is only observed at suspension points, and a pipe
                // read is not one: check again after it returns.
                if (!isActive) break
                if (read <= 0) break
                _outputBytes.tryEmit(buffer.copyOf(read))
                appendDecoded(buffer, read)
            }
            val code = runCatching { started.waitFor() }.getOrDefault(-1)
            // Only the shell that is still current may speak for this session.
            if (generation.get() == myGeneration) {
                if (_state.value != State.STOPPED) _state.value = State.STOPPED
                emitLine("[Minis] shell exited with code $code")
            } else {
                android.util.Log.i(
                    TAG,
                    "reader generation $myGeneration retired (code $code); " +
                        "current is ${generation.get()}, leaving its state alone",
                )
            }
        }
    }

    /** Incremental UTF-8 decode → ANSI strip → transcript. */
    private fun appendDecoded(buffer: ByteArray, length: Int) {
        runCatching {
            val chars = CharBuffer.allocate(length + 8)
            decoder.decode(ByteBuffer.wrap(buffer, 0, length), chars, false)
            chars.flip()
            if (chars.hasRemaining()) append(replace(stripper.feed(chars.toString())))
        }
    }

    /** Send raw bytes to the shell's stdin (keystrokes, control codes). */
    fun sendRawBytes(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val out = process?.outputStream
        if (out == null) {
            // Not started yet (or already gone): hold it. Dropping it made the
            // console look alive but mute.
            pendingInput.add(bytes)
            return
        }
        scope.launch {
            runCatching {
                out.write(bytes)
                out.flush()
            }
        }
    }

    /** Send UTF-8 text, collapsing `\r\n` / `\n` to `\r` the way a TTY expects. */
    fun sendText(text: String) {
        if (text.isEmpty()) return
        sendRawBytes(normalizeLineEndings(text).toByteArray(Charsets.UTF_8))
    }

    /**
     * Type one command: echo it (a pipe does not echo), then write it plus the
     * line break PowerShell waits for.
     */
    fun sendLine(line: String) {
        append("PS> $line\n")
        sendText(line.trimEnd('\r', '\n'))
        sendRawBytes(byteArrayOf('\r'.code.toByte(), '\n'.code.toByte()))
    }

    /** Append console text that is not shell output (banners, echoes, Ctrl+C). */
    fun note(text: String) {
        append(if (text.endsWith('\n')) text else "$text\n")
    }

    private fun normalizeLineEndings(text: String): String {
        if ('\n' !in text && '\r' !in text) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            when (val c = text[i]) {
                '\r' -> {
                    sb.append('\r')
                    if (i + 1 < text.length && text[i + 1] == '\n') i++
                }
                '\n' -> sb.append('\r')
                else -> sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    /** Legacy line-input API: [sendText] plus a newline. */
    @Deprecated("Use sendText / sendRawBytes instead")
    fun sendInput(text: String) {
        sendRawBytes((normalizeLineEndings(text) + "\r").toByteArray(Charsets.UTF_8))
    }

    /**
     * Write `^C` to the shell. A pipe has no termios VINTR, so a program that
     * ignores stdin keeps running — [interrupt] is what the console's Ctrl+C does.
     */
    fun sendInterrupt() {
        sendRawBytes(byteArrayOf(0x03))
    }

    /**
     * Ctrl+C as the dock console implements it: says what happened, then restarts
     * the shell. Nothing is left half-dead, and no zombie `powershell.exe` keeps
     * the pipe open.
     */
    fun interrupt() {
        note("[Minis] ^C — 管道没有 SIGINT，已终止当前进程并重启 ${shellLabel}")
        restart(keepTranscript = true)
    }

    /** Restart the shell, optionally wiping the transcript first. */
    fun restart(keepTranscript: Boolean = true) {
        val id = sessionId
        stop()
        if (!keepTranscript) clearOutput()
        start(id, cols, rows)
    }

    /** Remember the geometry. A pipe has no window size to report to the child. */
    fun setWindowSize(newCols: Int, newRows: Int) {
        if (newCols <= 0 || newRows <= 0) return
        cols = newCols
        rows = newRows
    }

    /** Terminate the shell process and everything it spawned. */
    fun stop() {
        // v0.9.0 (P1-3): kill **before** cancel. `input.read()` on a live child
        // is blocking and not cancellable, so `cancel()` alone leaves the reader
        // parked until the pipe closes — i.e. it wakes up *after* the successor
        // shell (from restart()) has already started. Killing first makes the
        // reader return promptly; the generation check in [start] makes sure a
        // late wake-up cannot overwrite the new shell's state either way.
        val proc = process
        process = null
        if (proc != null) {
            runCatching { proc.descendants().forEach { it.destroyForcibly() } }
            runCatching { proc.destroyForcibly() }
        }
        readerJob?.cancel()
        readerJob = null
        if (_state.value != State.STOPPED) _state.value = State.STOPPED
    }

    /** Wipe the display. No bytes are written to the shell. */
    fun clearOutput() {
        _clearVersion.value = _clearVersion.value + 1
        synchronized(transcriptLock) {
            _transcript.value = ""
            completedLines.clear()
            lineBuffer.setLength(0)
            _lines.value = emptyList()
            _revision.value = _revision.value + 1
        }
    }

    /** Commands start where the agent's shells do: the shared workspace. */
    private fun workingDirectory(): File = runCatching {
        val dir = File(context.filesDir, "workspace")
        if (dir.isDirectory) dir else File(System.getProperty("user.dir") ?: ".")
    }.getOrDefault(File(System.getProperty("user.dir") ?: "."))

    private fun append(text: String) {
        if (text.isEmpty()) return
        synchronized(transcriptLock) {
            // 1. The single-string form: copy / export only. Never rendered.
            val current = _transcript.value
            val merged = current + text
            _transcript.value = if (merged.length > MAX_TRANSCRIPT_CHARS) {
                merged.substring(merged.length - MAX_TRANSCRIPT_CHARS)
            } else {
                merged
            }
            // 2. The rendered form: bounded lines.
            splitLines(text)
            publishLines()
        }
    }

    /** Feeds [text] into the ring buffer; a trailing partial line stays pending. */
    private fun splitLines(text: String) {
        var i = 0
        while (i < text.length) {
            val newline = text.indexOf('\n', i)
            if (newline < 0) {
                lineBuffer.append(text, i, text.length)
                break
            }
            lineBuffer.append(text, i, newline)
            pushCompleted()
            i = newline + 1
        }
        // A single very long line (no newline, e.g. a progress bar) must not grow
        // without bound either: break it so it stays one cheap row.
        if (lineBuffer.length > MAX_LINE_CHARS) pushCompleted()
    }

    private fun pushCompleted() {
        completedLines.addLast(lineBuffer.toString())
        lineBuffer.setLength(0)
        while (completedLines.size > MAX_LINES) completedLines.removeFirst()
    }

    /** Republishes the visible rows: completed lines plus the line still being written. */
    private fun publishLines() {
        val pending = lineBuffer.toString()
        val snapshot = ArrayList<String>(completedLines.size + if (pending.isEmpty()) 0 else 1)
        snapshot.addAll(completedLines)
        if (pending.isNotEmpty()) snapshot.add(pending)
        _lines.value = snapshot
        _revision.value = _revision.value + 1
    }

    private fun emitLine(text: String) = append("$text\n")

    private fun replace(text: String): String {
        if ('\r' !in text) return text
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '\r') {
                if (i + 1 < text.length && text[i + 1] == '\n') {
                    sb.append('\n')
                    i += 2
                    continue
                }
                if (i == text.length - 1) {
                    // Trailing CR: the rest of the line is coming in the next chunk.
                    sb.append('\n')
                    i++
                    continue
                }
            }
            sb.append(c)
            i++
        }
        return sb.toString()
    }
}

/**
 * Strips the ANSI escape sequences a real terminal would interpret, keeping the
 * printable text. Stateful on purpose: an escape sequence can be split across
 * two reads, so an incomplete tail is carried into the next [feed].
 */
internal class AnsiStripper {

    private val carry = StringBuilder()

    fun reset() {
        carry.setLength(0)
    }

    fun feed(chunk: String): String {
        if (chunk.isEmpty() && carry.isEmpty()) return ""
        val input = if (carry.isEmpty()) chunk else carry.toString() + chunk
        carry.setLength(0)
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            if (c != '\u001b') {
                out.append(c)
                i++
                continue
            }
            if (i + 1 >= input.length) {
                carry.append(input, i, input.length)
                break
            }
            when (val kind = input[i + 1]) {
                '[' -> {
                    // CSI … final byte in 0x40..0x7E
                    var j = i + 2
                    while (j < input.length && input[j].code !in 0x40..0x7E) j++
                    if (j >= input.length) {
                        carry.append(input, i, input.length)
                        i = input.length
                    } else {
                        i = j + 1
                    }
                }
                ']' -> {
                    // OSC … terminated by BEL or ESC \
                    var j = i + 2
                    var end = -1
                    while (j < input.length) {
                        if (input[j] == '\u0007') {
                            end = j + 1
                            break
                        }
                        if (input[j] == '\u001b' && j + 1 < input.length && input[j + 1] == '\\') {
                            end = j + 2
                            break
                        }
                        j++
                    }
                    if (end < 0) {
                        carry.append(input, i, input.length)
                        i = input.length
                    } else {
                        i = end
                    }
                }
                else -> {
                    // Two-character escape (ESC ( B, ESC =, …). Skip the pair;
                    // charset designators carry a third byte, which is harmless
                    // to drop only when it is punctuation like '(' or ')'.
                    i += if (kind == '(' || kind == ')' || kind == '#' || kind == '%') 3 else 2
                    if (i > input.length) i = input.length
                }
            }
        }
        return out.toString()
    }
}
