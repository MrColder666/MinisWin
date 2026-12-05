package com.openminis.app.sandbox

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The interactive shell behind the terminal screen.
 *
 * Upstream forks `proot /bin/sh -l -i` onto a real PTY (`PtyBridge.forkExec`),
 * so the guest sees `isatty()` and termios echo/canonical/ISIG behaviour.
 * Windows has no `forkpty` available to the JVM and no PRoot, so this class
 * runs the host's own POSIX shell (Git for Windows' `bash.exe` / `sh.exe`) with
 * pipes and keeps the same public surface:
 *
 *  - [outputBytes] carries raw bytes for the screen's emulator, exactly as
 *    before (a pipe delivers plain text, not ANSI redraws, because there is no
 *    terminal on the other end);
 *  - [sendText] / [sendRawBytes] write keystrokes to the shell's stdin;
 *  - [sendInterrupt] writes the `^C` byte — with a pipe there is no VINTR to
 *    raise SIGINT, so for a hung program [stop] is the working interrupt.
 *
 * This is a real shell process, not a stub: a command typed here runs and its
 * output comes back. What it does not have is PTY line editing and prompt
 * redraw, which is stated here rather than faked.
 */
class TerminalSession(private val context: Context) {

    companion object {
        const val DEFAULT_COLS = 80
        const val DEFAULT_ROWS = 24

        private const val TAG = "TerminalSession"

        /** `MINIS_SHELL`, then the shells a Windows install is likely to have. */
        private fun pickShell(): String? = listOfNotNull(
            System.getenv("MINIS_SHELL")?.takeIf { it.isNotBlank() },
            "/bin/sh",
            "/usr/bin/sh",
            "sh",
            "bash",
            "C:\\Program Files\\Git\\bin\\bash.exe",
            "C:\\Program Files\\Git\\usr\\bin\\sh.exe",
            "C:\\Windows\\System32\\bash.exe",
        ).firstOrNull { candidate ->
            if (candidate.contains('/') || candidate.contains('\\')) {
                File(candidate).let { it.isFile && it.canExecute() }
            } else {
                runCatching {
                    ProcessBuilder(candidate, "-c", "exit 0")
                        .redirectErrorStream(true).start()
                        .waitFor(2, TimeUnit.SECONDS)
                }.getOrDefault(false)
            }
        }
    }

    enum class State { IDLE, BOOTING, RUNNING, STOPPED }

    private val _state = MutableStateFlow(State.IDLE)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Raw shell output bytes — feed straight into the screen's emulator. */
    private val _outputBytes = MutableSharedFlow<ByteArray>(
        extraBufferCapacity = 64,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST,
    )
    val outputBytes: SharedFlow<ByteArray> = _outputBytes.asSharedFlow()

    /** Bumped on every [clearOutput] so the UI can wipe emulator state. */
    private val _clearVersion = MutableStateFlow(0)
    val clearVersion: StateFlow<Int> = _clearVersion.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var process: Process? = null
    private var readerJob: Job? = null
    private var sessionId: String? = null

    @Volatile private var cols: Int = DEFAULT_COLS
    @Volatile private var rows: Int = DEFAULT_ROWS

    val isRunning: Boolean get() = _state.value == State.RUNNING

    /** Start the shell. [initialCols]/[initialRows] are kept for API parity. */
    fun start(sessionId: String? = null, initialCols: Int = DEFAULT_COLS, initialRows: Int = DEFAULT_ROWS) {
        if (_state.value == State.RUNNING) return
        this.sessionId = sessionId
        cols = initialCols
        rows = initialRows
        _state.value = State.BOOTING

        val shell = pickShell()
        if (shell == null) {
            _state.value = State.STOPPED
            emit("[Minis] No POSIX shell found (sh/bash). Install Git for Windows or set MINIS_SHELL.\r\n")
            return
        }
        val started = runCatching {
            ProcessBuilder(shell, "-i")
                .directory(workingDirectory())
                .redirectErrorStream(true)
                .start()
        }.getOrElse { e ->
            _state.value = State.STOPPED
            emit("[Minis] Could not start $shell: ${e.message}\r\n")
            return
        }
        process = started
        _state.value = State.RUNNING
        android.util.Log.i(TAG, "shell started: $shell (session=${sessionId ?: "<global>"})")

        readerJob = scope.launch {
            val buffer = ByteArray(8192)
            val input = started.inputStream
            while (true) {
                val read = try {
                    input.read(buffer)
                } catch (_: Exception) {
                    break
                }
                if (read <= 0) break
                _outputBytes.tryEmit(buffer.copyOf(read))
            }
            val code = runCatching { started.waitFor() }.getOrDefault(-1)
            if (_state.value != State.STOPPED) _state.value = State.STOPPED
            emit("\r\n[Minis] shell exited with code $code\r\n")
        }
    }

    /** Send raw bytes to the shell's stdin (keystrokes, control codes). */
    fun sendRawBytes(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        val out = process?.outputStream ?: return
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
     * ignores stdin keeps running — [stop] is the reliable interrupt here.
     */
    fun sendInterrupt() {
        sendRawBytes(byteArrayOf(0x03))
    }

    /** Remember the geometry. A pipe has no window size to report to the child. */
    fun setWindowSize(newCols: Int, newRows: Int) {
        if (newCols <= 0 || newRows <= 0) return
        cols = newCols
        rows = newRows
    }

    /** Terminate the shell process and everything it spawned. */
    fun stop() {
        readerJob?.cancel()
        readerJob = null
        val proc = process
        process = null
        if (proc != null) {
            runCatching { proc.descendants().forEach { it.destroyForcibly() } }
            runCatching { proc.destroyForcibly() }
        }
        if (_state.value != State.STOPPED) _state.value = State.STOPPED
    }

    /** Ask the UI to wipe the emulator. No bytes are written. */
    fun clearOutput() {
        _clearVersion.value = _clearVersion.value + 1
    }

    /** Commands start where the agent's shells do: the shared workspace. */
    private fun workingDirectory(): File = runCatching {
        val dir = File(context.filesDir, "workspace")
        if (dir.isDirectory) dir else File(System.getProperty("user.dir") ?: ".")
    }.getOrDefault(File(System.getProperty("user.dir") ?: "."))

    private fun emit(text: String) {
        _outputBytes.tryEmit(text.toByteArray(Charsets.UTF_8))
    }
}
