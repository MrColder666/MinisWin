package com.openminis.app.sandbox

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Desktop replacement for the upstream PRoot/shell coordinator.
 *
 * Upstream owns PRoot kernels, pooled persistent shells, bind mounts and a
 * process-budget throttle — all Android-only plumbing. The Windows build keeps
 * exactly the contract the UI relies on:
 *
 *  - [execute] runs one command in a real `sh -c` child process and returns its
 *    output, exit status and duration;
 *  - the per-session *stop* protocol is preserved verbatim in semantics
 *    ([stopEpoch] / [stoppedSince] / [interruptForegroundCommands]), because
 *    `ChatViewModel` uses it to decide whether a tool call was cancelled while
 *    it was still waiting;
 *  - [sessionDidTerminate] releases everything owned by a closed session.
 *
 * The process is chosen from [shellCandidatesInOrder] so the same code works on
 * a Git-for-Windows bash, a bundled `sh.exe`, or WSL passthrough. When no POSIX
 * shell exists at all the result is a clear `exit code 127` instead of an
 * exception, so the model reads a usable error.
 */
object ExecutionCoordinator {

    /** Same shape as upstream, so `CommandResult` destructuring keeps working. */
    data class CommandResult(
        val output: String,
        val exitCode: Int,
        val durationMs: Long,
        /**
         * Upstream fills this when a command sat in [GlobalShellThrottle]'s
         * queue. Windows has no per-app process limit, so it stays null.
         */
        val queueNote: String? = null,
    )

    /**
     * Upstream flips this between a pooled shell and one process per command.
     * Kept mutable (and settable from `DebugRPCHandler`) so debug RPCs that
     * pass `strategy` still work; both values run the same desktop path.
     */
    @Volatile
    internal var executionStrategy: ShellExecutionStrategy = ShellExecutionStrategy.DEFAULT

    /** What a command stopped before it started answers. Read by the model. */
    const val NOT_STARTED_OUTPUT = "[Cancelled] Stopped by the user before the command started; nothing was run."

    private const val TAG = "ExecutionCoordinator"

    /** Exit status used for "killed by our own timeout" (GNU timeout convention). */
    private const val TIMEOUT_EXIT = 124

    /** Exit status used when the platform has no POSIX shell to run. */
    private const val NO_SHELL_EXIT = 127

    private var appContext: Context? = null

    /** sessionId -> session id whose `/var/minis` dirs the command belongs to. */
    private val mountedSessionIds = ConcurrentHashMap<String, String>()

    /** Bumped by every stop that reaches a session's commands. */
    private val stopEpochs = ConcurrentHashMap<String, AtomicLong>()

    /** Live child processes, per session, so a stop can kill exactly one chat. */
    private val liveProcesses = ConcurrentHashMap<String, MutableSet<Process>>()

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /**
     * Upstream maps a helper's dispatch id back to its PARENT's bind mounts.
     * There are no bind mounts on Windows, but offload callers still resolve
     * `/var/minis/attachments` through this, so the mapping is kept.
     */
    fun mountedSessionIdFor(sessionId: String): String = mountedSessionIds[sessionId] ?: sessionId

    /** Remembers that [sessionId]'s files live under [fsSessionId] (a helper's parent). */
    fun noteMountOwner(sessionId: String, fsSessionId: String?) {
        if (fsSessionId != null && fsSessionId != sessionId) mountedSessionIds[sessionId] = fsSessionId
    }

    /**
     * Run [command] in a fresh shell process and wait for it.
     *
     * Blocks on [Dispatchers.IO]; a Stop that arrived before this call (or
     * while it waited) is honoured through [stopEpoch] — the same
     * "stopped since the tool call began" contract as upstream.
     */
    suspend fun execute(
        sessionId: String,
        command: String,
        timeout: Long = 600_000L,
        lineCallback: ((String) -> Unit)? = null,
        /** Accepted for signature parity; see [mountedSessionIdFor]. */
        fsSessionId: String? = null,
        stopEpoch: Long? = null,
    ): CommandResult {
        val epoch = stopEpoch ?: stopEpoch(sessionId)
        if (stoppedSince(sessionId, epoch)) return notStarted(sessionId, "before it was queued")
        noteMountOwner(sessionId, fsSessionId)

        val shell = pickShell() ?: return CommandResult(
            output = "Not run: no POSIX shell (sh/bash) was found on this machine. " +
                "Install Git for Windows or set MINIS_SHELL to the full path of a bash.exe.",
            exitCode = NO_SHELL_EXIT,
            durationMs = 0L,
        )

        return withContext(Dispatchers.IO) {
            val startedAt = System.nanoTime()
            val process = try {
                ProcessBuilder(shell, "-c", command)
                    .directory(workingDirectory())
                    .redirectErrorStream(true)
                    .also { pb ->
                        // The agent's native helpers (minis-computer, …) live in the app's
                        // bin directory; put it on PATH so they resolve from any shell.
                        runCatching {
                            pb.environment()["PATH"] = com.openminis.desktop.platform.ComputerUse
                                .withPath(pb.environment()["PATH"])
                        }
                    }
                    .start()
            } catch (e: Exception) {
                return@withContext CommandResult(
                    output = "Not run: could not start the shell (${e.message})",
                    exitCode = NO_SHELL_EXIT,
                    durationMs = 0L,
                )
            }
            val bucket = liveProcesses.computeIfAbsent(sessionId) { ConcurrentHashMap.newKeySet() }
            bucket.add(process)
            val sb = StringBuilder()
            try {
                // Drain stdout+stderr on this thread; the process is killed by
                // [stopCurrentCommand] / the timeout below, which unblocks read().
                process.inputStream.bufferedReader().use { reader ->
                    while (true) {
                        val line = try {
                            reader.readLine() ?: break
                        } catch (_: Exception) {
                            break
                        }
                        if (line.isNotEmpty()) {
                            sb.append(line).append('\n')
                            runCatching { lineCallback?.invoke(line) }
                        }
                    }
                }
                val finished = process.waitFor(timeout, java.util.concurrent.TimeUnit.MILLISECONDS)
                val durationMs = (System.nanoTime() - startedAt) / 1_000_000
                if (!finished) {
                    process.destroyForcibly()
                    val notice = "Command timed out after ${timeout / 1000}s and was killed."
                    return@withContext CommandResult(
                        output = ShellExitCode.ensureSuffix(
                            sb.toString().trimEnd().ifEmpty { notice },
                            TIMEOUT_EXIT,
                        ),
                        exitCode = TIMEOUT_EXIT,
                        durationMs = durationMs,
                    )
                }
                val code = process.exitValue()
                val raw = sb.toString().trimEnd()
                CommandResult(
                    output = if (code == 0) raw else ShellExitCode.ensureSuffix(raw, code),
                    exitCode = code,
                    durationMs = durationMs,
                )
            } finally {
                bucket.remove(process)
                if (bucket.isEmpty()) liveProcesses.remove(sessionId, bucket)
                if (process.isAlive) runCatching { process.destroyForcibly() }
            }
        }
    }

    /**
     * Called when a session is closed: stop its commands and drop all state, so
     * a later chat that reuses the id starts from a clean stop epoch.
     */
    fun sessionDidTerminate(sessionId: String) {
        bumpStopEpoch(sessionId)
        val killed = killProcesses(sessionId)
        mountedSessionIds.remove(sessionId)
        stopEpochs.remove(sessionId)
        if (killed > 0) {
            com.openminis.app.logging.AppLogger.info(TAG, "[$sessionId] $killed command(s) killed on terminate")
        }
    }

    /**
     * Stop what [sessionId] is running — the user's Stop button. The session-less
     * form exists for callers that restart the sandbox, and deliberately does not
     * move any stop epoch (a mount change is not a user Stop).
     */
    fun stopCurrentCommand(sessionId: String? = null) {
        if (sessionId != null) {
            bumpStopEpoch(sessionId)
            killProcesses(sessionId)
        } else {
            for (key in liveProcesses.keys.toList()) killProcesses(key)
        }
    }

    /** Legacy overload for callers without a session id. */
    fun stopCurrentCommand() = stopCurrentCommand(sessionId = null)

    /**
     * "Stop current tool only": end the commands this session is running right
     * now, and only those. @return how many processes were signalled.
     */
    fun interruptForegroundCommands(sessionId: String): Int {
        bumpStopEpoch(sessionId)
        return killProcesses(sessionId)
    }

    /**
     * The value a tool call took when it began. A Stop that lands while the call
     * is still waiting (a `delay` countdown, an install) makes
     * [stoppedSince] true even though nothing was running to kill.
     */
    fun stopEpoch(sessionId: String): Long = stopEpochs[sessionId]?.get() ?: 0L

    fun stoppedSince(sessionId: String, epoch: Long): Boolean = stopEpoch(sessionId) != epoch

    private fun bumpStopEpoch(sessionId: String) {
        stopEpochs.computeIfAbsent(sessionId) { AtomicLong() }.incrementAndGet()
    }

    private fun notStarted(sessionId: String, phase: String): CommandResult {
        com.openminis.app.logging.AppLogger.info(TAG, "[$sessionId] command stopped $phase - not run")
        return CommandResult(output = NOT_STARTED_OUTPUT, exitCode = 130, durationMs = 0L)
    }

    private fun killProcesses(sessionId: String): Int {
        val bucket = liveProcesses[sessionId] ?: return 0
        val snapshot = ArrayList(bucket)
        snapshot.forEach { runCatching { it.destroyForcibly() } }
        return snapshot.size
    }

    /**
     * Upstream exports a new TZ into every live guest shell. A fresh process per
     * command inherits the host timezone already, so there is nothing to
     * propagate — kept because `MinisApp`/debug RPCs call it on timezone change.
     */
    suspend fun broadcastTimezoneChange() {
        // No long-lived shells on Windows: no-op by design.
    }

    /**
     * Same for proxy changes: upstream re-exports ALL_PROXY & co. into running
     * shells. Fresh processes read the host environment at spawn time.
     */
    suspend fun broadcastProxyChange(cleared: Set<String> = emptySet()) {
        // No long-lived shells on Windows: no-op by design.
    }

    // -- Process plumbing -----------------------------------------------------

    /** `MINIS_SHELL`, then whatever a Windows install is likely to have. */
    private fun pickShell(): String? {
        if (cachedShell != null) return cachedShell
        val candidates = listOfNotNull(
            System.getenv("MINIS_SHELL")?.takeIf { it.isNotBlank() },
            "/bin/sh",
            "/usr/bin/sh",
            "sh",
            "bash",
            "C:\\Program Files\\Git\\bin\\bash.exe",
            "C:\\Program Files\\Git\\usr\\bin\\sh.exe",
            "C:\\Windows\\System32\\bash.exe",
        )
        val found = candidates.firstOrNull { candidate ->
            if (candidate.contains('/') || candidate.contains('\\')) {
                File(candidate).let { it.isFile && it.canExecute() }
            } else {
                onPath(candidate)
            }
        }
        cachedShell = found
        return found
    }

    @Volatile
    private var cachedShell: String? = null

    private fun onPath(exe: String): Boolean = runCatching {
        ProcessBuilder(exe, "-c", "exit 0").redirectErrorStream(true).start().waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
    }.getOrDefault(false)

    /** Commands start in the app workspace, like the guest's `/var/minis/workspace`. */
    private fun workingDirectory(): File = runCatching {
        val dir = File(android.content.Context.root().toFile(), "workspace")
        if (dir.isDirectory) dir else File(System.getProperty("user.dir") ?: ".")
    }.getOrDefault(File(System.getProperty("user.dir") ?: "."))
}
