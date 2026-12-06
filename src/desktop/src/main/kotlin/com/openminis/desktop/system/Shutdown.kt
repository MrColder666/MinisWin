package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import com.openminis.app.sandbox.TerminalSession
import com.openminis.desktop.web.CefRuntime
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One exit path for the whole process.
 *
 * Before v0.8.3 every way out of the app did its own thing:
 *
 *  - `WindowController.exit()` dropped the tray icon and asked Compose to end,
 *    leaving the dock's PowerShell children, the port file and the CEF state
 *    behind;
 *  - the update installer's `exitProcess(0)` ran no cleanup at all — the MSI
 *    then replaced files of a process whose Chromium sub-processes were still
 *    alive;
 *  - `CefRuntime.dispose()` had **no caller anywhere** in the tree, so the
 *    bundled Chromium was only ever torn down by jcefmaven's own JVM hook (and
 *    not at all on a non-JVM exit path).
 *
 * This object is the single place that closes the shell, and it is registered
 * three ways so no exit can miss it:
 *
 *  1. `Runtime.getRuntime().addShutdownHook` — [installHook], called from `main()`;
 *  2. [WindowController.exit] — the tray's 退出 and the close-to-exit decision;
 *  3. [com.openminis.app.data.UpdateChecker.installApk]'s exit thread and every
 *     `System.exit` fallback.
 *
 * It is idempotent ([ran]): the shutdown hook firing after [WindowController.exit]
 * has already cleaned up is a no-op, not a second `CefRuntime.dispose()`.
 *
 * Every step runs on its own thread with a hard cap ([step]), so a hung child
 * process or a wedged CEF cannot turn "quit" into "the window disappeared but
 * the process is still here" — the failure mode that made the old behaviour
 * need Task Manager.
 */
object Shutdown {

    private const val TAG = "Shutdown"

    /** Sessions the dock created (or was handed) — stopped on exit. */
    private val sessions = CopyOnWriteArrayList<TerminalSession>()

    /** Extra steps other parts of the shell register (`name` for the log). */
    private class Step(val name: String, val timeoutMs: Long, val action: () -> Unit)

    private val extras = CopyOnWriteArrayList<Step>()

    private val ran = AtomicBoolean(false)
    private val hookInstalled = AtomicBoolean(false)

    @Volatile
    private var completedInMs: Long = -1

    /** True once [run] has finished (used by the crash path to avoid double work). */
    val isComplete: Boolean get() = completedInMs >= 0

    /**
     * Registers a dock shell so it is terminated on exit. Safe to call with the
     * same instance repeatedly; a null/`null`-target is ignored.
     */
    fun registerSession(session: TerminalSession?) {
        if (session == null) return
        if (!sessions.contains(session)) sessions.add(session)
    }

    /** Registers an arbitrary cleanup step, with its own timeout cap. */
    fun register(name: String, timeoutMs: Long = 2_000, action: () -> Unit) {
        extras.add(Step(name, timeoutMs, action))
    }

    /** Called once from `main()`: the JVM-exit safety net (Ctrl-C, Task Manager's End Task, `System.exit`). */
    fun installHook() {
        if (!hookInstalled.compareAndSet(false, true)) return
        runCatching {
            Runtime.getRuntime().addShutdownHook(
                Thread({ run(reason = "jvm-shutdown") }, "minis-shutdown"),
            )
        }.onFailure {
            AppLogger.warning(TAG, "shutdown hook not installed: ${it.message}")
        }
    }

    /**
     * Stops everything, in the order that keeps the user-visible parts honest:
     * the tray icon first (so it cannot reappear), then the sessions, then
     * Chromium, then the single-instance files, then the log.
     */
    fun run(reason: String = "exit") {
        if (!ran.compareAndSet(false, true)) {
            AppLogger.info(TAG, "shutdown already done; ignoring ($reason)")
            return
        }
        val beganAt = System.currentTimeMillis()
        AppLogger.info(TAG, "shutdown begin ($reason) sessions=${sessions.size} steps=${extras.size}")

        step("tray", 1_500) { TrayIcon.uninstall() }

        step("terminal-sessions", 4_000) {
            val open = sessions.toList()
            sessions.clear()
            AppLogger.info(TAG, "stopping ${open.size} dock session(s)")
            open.forEachIndexed { index, session ->
                runCatching { session.stop() }.onFailure {
                    AppLogger.warning(TAG, "session[$index] stop failed: ${it.message}")
                }
            }
        }

        // v0.9.0 (P1-4): the window goes before Chromium does. Disposing CEF
        // while live CefBrowserSurfaces are still composed can throw on the EDT
        // mid-teardown — and a quit must never be able to raise a crash dialog.
        // [WindowController.exit] already hides it; this covers the paths that
        // reach Shutdown directly (the JVM hook, the updater, a crash).
        step("window", 1_000) { WindowController.hideForShutdown() }

        step("chromium", CEF_DISPOSE_CAP_MS) { CefRuntime.dispose() }

        extras.forEach { extra -> step(extra.name, extra.timeoutMs, extra.action) }
        extras.clear()

        // The port file is what a later launch reads to decide "a Minis is
        // running"; a stale one makes the next start wait three seconds for an
        // answer that will never come and then re-check the lock.
        step("instance", 1_500) { SingleInstance.release() }

        completedInMs = System.currentTimeMillis() - beganAt
        // Last line written: AppLogger flushes every line, so this is the
        // "flush logs" step — nothing buffered survives the process.
        AppLogger.info(TAG, "shutdown complete ($reason) in ${completedInMs}ms")
        runCatching { System.out.flush() }
        runCatching { System.err.flush() }
    }

    /** Diagnostics for 桌面设置. */
    fun describe(): String =
        if (completedInMs >= 0) "上次退出用时 ${completedInMs}ms" else "运行中（${sessions.size} 个 dock 会话）"

    /** CEF is a native library; three seconds is generous for a clean `dispose`, and past that we leave. */
    private const val CEF_DISPOSE_CAP_MS = 3_000L

    /**
     * Runs [action] on a throwaway daemon thread and waits at most [timeoutMs].
     * A timeout is logged and skipped — quitting must always make progress.
     */
    private fun step(name: String, timeoutMs: Long, action: () -> Unit) {
        val beganAt = System.currentTimeMillis()
        val worker = Thread({
            runCatching { action() }.onFailure {
                AppLogger.warning(TAG, "$name failed: ${it::class.simpleName}: ${it.message}")
            }
        }, "minis-shutdown-$name").apply { isDaemon = true }
        runCatching { worker.start() }.onFailure {
            AppLogger.warning(TAG, "$name could not start: ${it.message}")
            return
        }
        runCatching { worker.join(timeoutMs) }
        val elapsed = System.currentTimeMillis() - beganAt
        if (worker.isAlive) {
            AppLogger.warning(TAG, "$name timed out after ${timeoutMs}ms (elapsed ${elapsed}ms); continuing")
        } else {
            AppLogger.info(TAG, "$name ok (${elapsed}ms)")
        }
    }
}
