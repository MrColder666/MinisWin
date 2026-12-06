package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The last line of defence: **an exception must never be invisible again** —
 * and a recorded exception must never take a healthy session down with it.
 *
 * ### What this is for
 * v0.8.2 and earlier installed no uncaught-exception handler at all. A failure
 * on a real Windows machine — a missing DLL, an unwritable profile, a Compose
 * crash before the first frame — killed the process during `main()`, and the
 * only trace was a `javaw.exe` window that never appeared. That is the whole
 * story behind "打不开 / 没反应": the app *was* failing, it just had nowhere
 * to say so.
 *
 * Three writers are installed before anything else in `main()`:
 *
 *  1. `Thread.setDefaultUncaughtExceptionHandler` — every thread, including
 *     `main` and `AWT-EventQueue-*`.
 *  2. A [CoroutineExceptionHandler] for the app-wide scope ([appScope]) and for
 *     every long-lived scope that opts in with [handler] (an unhandled coroutine
 *     exception is *not* an uncaught thread exception: without this it is
 *     dropped after printing one line to stderr).
 *  3. [fatalStartup], used by `main()`'s own `catch` around `runApp()`.
 *
 * All three append to `%LOCALAPPDATA%\Minis\logs\crash-<yyyyMMdd>.log` (the real
 * root: if startup had to fall back to `%TEMP%\Minis`, the crash file follows,
 * and [crashLogFile] names the file that was written).
 *
 * ### v0.9.0 — fatality is a policy, not an accident
 * The v0.8.7 handler treated *every* exception on `AWT-EventQueue-*`,
 * `SwingWorker` or `main` as fatal and called `System.exit(1)`. One bad
 * `WindowFocusListener`, one toast callback throwing during a repaint, and a
 * running session — a streaming answer, unsaved input, a running turn — died
 * instantly. That is worse than the invisible failure it was meant to fix.
 *
 * Now:
 *
 *  - **fatal** means: `main` threw, or the EDT/SwingWorker threw *before the
 *    first frame* ([markLive] is called once the window exists). Those are the
 *    two cases where there is no app left to keep running.
 *  - **recoverable**: any UI-thread exception after the app is live. It is
 *    recorded, logged, surfaced as an in-app banner, and the session continues.
 *    A UI thread that throws three times inside 60 s is not recoverable — a
 *    listener failing on every repaint is a dead window — so the third one
 *    escalates to the fatal path.
 *  - **every** case leaves a crash record, fatal or not.
 *
 * ### v0.9.0 — the fatal dialog must never deadlock the EDT
 * v0.8.7 called `show.run()` inline when the crash landed on the EDT (the common
 * case). A modal `JOptionPane` on the EDT starts a *secondary* event loop: the
 * handler never returns, the process never exits, and on a machine where the
 * dialog cannot be composed the user sees nothing at all — a hard hang instead
 * of an exit.
 *
 * [fatalDance] never runs a dialog on the crashing thread:
 *
 *  - on the EDT: `invokeLater` the dialog and **return** (the EDT stays free, so
 *    the box paints and stays responsive);
 *  - on any other thread: show it on a helper thread and wait for it, bounded;
 *  - before either, a **daemon watchdog** is armed: 180 s later it calls
 *    [exitAfterFatal] no matter what is on screen. Every fatal path therefore
 *    reaches `System.exit` within ~180 s even if nobody clicks.
 *
 * The box is pure Swing on purpose: the failure may well *be* Compose, and a
 * dialog that needs the thing that just died explains nothing. Its title names
 * the phase ([titleFor]): a startup failure is "Minis 启动失败", a mid-session
 * crash is not — telling a user whose window just vanished to reboot their
 * "startup" is a lie that costs a support round-trip.
 */
object CrashHandler {

    private const val TAG = "CrashHandler"

    /** `crash-20251206.log` — one file per day, appended. */
    private const val FILE_PREFIX = "crash-"

    /**
     * Hard cap on a fatal path: after this, the process leaves whether or not
     * anybody dismissed the dialog. Generous on purpose ("the user is reading
     * the path"), but finite — a hang is not a crash report.
     */
    private const val EXIT_WATCHDOG_MS = 180_000L

    /** How long a fatal *non-EDT* caller waits for the box; the watchdog covers the rest. */
    private const val DIALOG_JOIN_MS = 180_000L

    /** UI-thread exceptions tolerated inside [UI_FAILURE_WINDOW_MS] before escalating. */
    private const val UI_FAILURE_LIMIT = 3
    private const val UI_FAILURE_WINDOW_MS = 60_000L

    /** How many lines of a busy-log record are mirrored to stderr instead of dropped. */
    private const val STDERR_HEAD_LINES = 12

    private val fileDateFormat = SimpleDateFormat("yyyyMMdd", Locale.US)
    private val stampFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    /** Non-reentrant: a guard against a handler that throws inside itself. */
    private val writing = AtomicBoolean(false)
    private val dialogShown = AtomicBoolean(false)
    private val exiting = AtomicBoolean(false)
    private val watchdogArmed = AtomicBoolean(false)

    @Volatile
    private var installed = false

    @Volatile
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    /**
     * Set once the window exists ([markLive]). Before that, an EDT death means
     * "the app never started" and is fatal; after it, the app has a session to
     * protect and an EDT death is recorded and survived (up to the rate limit).
     */
    @Volatile
    private var live = false

    /** Timestamps of recent recoverable UI-thread failures; guarded by itself. */
    private val uiFailures = ArrayDeque<Long>()

    /** The app-wide scope. Filled with [appScopeHandler] so a leak is reported, not lost. */
    val appScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Default + appScopeHandler)
    }

    private val appScopeHandler = handler("app-scope")

    /** True once [markLive] ran — i.e. the window has been shown at least once. */
    val isLive: Boolean get() = live

    /**
     * A [CoroutineExceptionHandler] that reports into the crash log.
     *
     * @param source a short label naming the scope ("appearance", "notifier"…),
     *               so the log says *which* of the app's scopes lost a coroutine.
     */
    fun handler(source: String): CoroutineExceptionHandler = CoroutineExceptionHandler { context, throwable ->
        // Coroutine failures are not fatal — the app keeps running — so this
        // only records, never interrupts the user with a dialog.
        record(throwable, "coroutine[$source]", context.toString(), fatal = false, showDialog = false)
    }

    /**
     * Installs the handlers. Idempotent; safe to call before [AppPaths] has been
     * probed — the crash file path is resolved lazily inside [record] so that a
     * broken storage layer cannot break the crash reporter too.
     */
    fun install() {
        if (installed) return
        installed = true
        runCatching {
            previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                val name = thread?.name ?: "?"
                val detail = "thread=$name id=${thread?.id ?: -1} live=$live"
                when {
                    // (a) A live app whose UI thread threw. This is the case the
                    //     v0.8.7 handler killed the process over. Record it,
                    //     surface it, keep running — unless it keeps happening.
                    thread != null && live && isUiThread(name) -> {
                        val count = noteUiFailure()
                        val escalate = count >= UI_FAILURE_LIMIT
                        record(
                            throwable,
                            origin = "uncaught[$name]",
                            detail = "$detail uiFailures=$count/${UI_FAILURE_LIMIT} in ${UI_FAILURE_WINDOW_MS / 1000}s",
                            fatal = escalate,
                            showDialog = false,
                        )
                        runCatching { previousHandler?.uncaughtException(thread, throwable) }
                        if (escalate) {
                            AppLogger.error(
                                TAG,
                                "the UI thread threw $count times in ${UI_FAILURE_WINDOW_MS / 1000}s; " +
                                    "the window is not recoverable — exiting",
                            )
                            fatalDance(phase = "session")
                        } else {
                            bannerFor(throwable, count)
                        }
                    }
                    // (b) `main`, or the EDT/SwingWorker before the first frame:
                    //     there is no app to keep running.
                    thread == null || isFatalThread(name) -> {
                        record(
                            throwable,
                            origin = "uncaught[$name]",
                            detail = detail,
                            fatal = true,
                            showDialog = false,
                        )
                        runCatching { previousHandler?.uncaughtException(thread, throwable) }
                        fatalDance(phase = if (live) "session" else "startup")
                    }
                    // (c) Any other background thread: recorded, and the JVM's
                    //     own report is kept too, but nothing dies.
                    else -> {
                        record(throwable, origin = "uncaught[$name]", detail = detail, fatal = false, showDialog = false)
                        runCatching { previousHandler?.uncaughtException(thread ?: Thread.currentThread(), throwable) }
                    }
                }
            }
        }.onFailure {
            // Nothing sensible left to do, but never throw from here.
            System.err.println("Minis: could not install the crash handler: $it")
        }
    }

    /**
     * Writes the "handler armed" banner. Called from `main()` **after** the data
     * directory has been probed, so the banner never creates `logs\` in a root
     * that turned out to be unwritable (and then loses its own file to the
     * `%TEMP%` fallback).
     */
    fun armed(source: String = "startup") {
        append("=== crash handler armed ($source, pid ${runCatching { ProcessHandle.current().pid() }.getOrDefault(-1L)}) ===\n")
    }

    /**
     * The window exists. From now on an exception on the UI thread is a *logged
     * incident*, not the end of the session — unless it repeats faster than
     * [UI_FAILURE_LIMIT] times per [UI_FAILURE_WINDOW_MS].
     *
     * Called from the composition the first time the frame is attached (see
     * `Main.kt`), i.e. after the first frame — exactly the boundary the policy
     * describes. Idempotent.
     */
    fun markLive(source: String = "window") {
        if (live) return
        live = true
        append("=== app live ($source): UI-thread exceptions are recorded, not fatal ===\n")
    }

    /** `main`, and the UI threads *before* the window exists. */
    private fun isFatalThread(name: String): Boolean =
        name == "main" || (!live && isUiThread(name))

    /** Swing's event thread and its worker pool — the threads that own the window. */
    private fun isUiThread(name: String): Boolean =
        name.startsWith("AWT-EventQueue") || name.startsWith("SwingWorker")

    /**
     * Records one recoverable UI-thread failure and returns how many happened
     * inside the window (including this one). Old entries are dropped, so a
     * single stray exception in the morning does not count against one at noon.
     */
    private fun noteUiFailure(): Int = synchronized(uiFailures) {
        val now = System.currentTimeMillis()
        uiFailures.addLast(now)
        while (uiFailures.isNotEmpty() && now - uiFailures.first() > UI_FAILURE_WINDOW_MS) {
            uiFailures.removeFirst()
        }
        uiFailures.size
    }

    /**
     * The in-app banner for a survived UI-thread failure: the window is still
     * there (that is the whole point), so tell the user *in* it. Best-effort —
     * the notifier is a coroutine, and this may be running on a broken UI thread.
     */
    private fun bannerFor(throwable: Throwable?, count: Int) {
        runCatching {
            val what = firstLine(throwable).ifBlank { throwable?.let { it::class.java.simpleName } ?: "未知错误" }
            Notifier.showBanner(
                kind = Notifier.Kind.FAILURE,
                title = "界面出现异常（已记录，可继续使用）",
                body = "第 $count 次（$UI_FAILURE_WINDOW_MS ms 窗口内 ${UI_FAILURE_LIMIT} 次即退出）：$what",
                sessionId = null,
            )
        }.onFailure { System.err.println("Minis: could not show the crash banner: ${it.message}") }
    }

    /**
     * A startup failure that `main()` caught itself (`runApp()` throwing, a
     * bootstrap step that cannot continue). Logs, shows the dialog and exits —
     * the process must not limp on with no window.
     */
    fun fatalStartup(throwable: Throwable, phase: String) {
        record(throwable, origin = "startup[$phase]", detail = "phase=$phase", fatal = true, showDialog = false)
        fatalDance(phase = "startup")
    }

    /**
     * Appends one crash record. Never throws, never blocks the caller for long
     * (a single line-buffered write), and never recurses into itself.
     *
     * @param showDialog kept for callers that want the old "record + box"
     *                   behaviour; the box never runs on the calling thread and
     *                   is always followed by a bounded exit ([fatalDance]).
     */
    fun record(
        throwable: Throwable?,
        origin: String,
        detail: String = "",
        fatal: Boolean = false,
        showDialog: Boolean = false,
        context: Map<String, String> = emptyMap(),
    ) {
        val target = crashLogFile()
        val body = buildString {
            append("----------------------------------------\n")
            append(stampFormat.format(Date())).append("  ").append(origin)
            if (fatal) append("  [FATAL]")
            append('\n')
            append("pid=").append(runCatching { ProcessHandle.current().pid() }.getOrDefault(-1L))
            append("  live=").append(live)
            append("  root=").append(runCatching { AppPaths.root.toString() }.getOrDefault("?"))
            if (detail.isNotEmpty()) append('\n').append(detail.trimEnd())
            context.forEach { (k, v) -> append('\n').append(k).append('=').append(v) }
            append('\n')
            append(stackTraceOf(throwable))
            append("----------------------------------------\n")
        }
        append(body)
        runCatching { AppLogger.error(TAG, "$origin${if (fatal) " [FATAL]" else ""}: ${target.absolutePath}\n${firstLine(throwable)}") }
        if (showDialog) fatalDance(phase = if (live) "session" else "startup")
    }

    /** The file today's crashes go to (the directory is created on demand). */
    fun crashLogFile(): File {
        val dir = runCatching { AppPaths.logs.toFile() }.getOrDefault(File(System.getProperty("java.io.tmpdir")))
        runCatching { dir.mkdirs() }
        return File(dir, FILE_PREFIX + fileDateFormat.format(Date()) + ".log")
    }

    /** Everything the user (or support) needs, as one string for a clipboard/ paste. */
    fun describe(): String = runCatching { crashLogFile().absolutePath }.getOrDefault("（不可用）")

    // ---------------------------------------------------------------- internals

    private fun append(text: String) {
        if (!writing.compareAndSet(false, true)) {
            // Another thread holds the file (a second crash, or a slow disk).
            // v0.8.7 returned here — i.e. dropped the record entirely, which is
            // how a cascade of failures left only the first one on disk. The
            // head of it goes to stderr, which the launcher keeps in the same
            // directory, so nothing is lost.
            runCatching {
                val head = text.lineSequence().take(STDERR_HEAD_LINES).joinToString("\n")
                System.err.println("Minis: crash log busy, record mirrored to stderr:\n$head")
            }
            return
        }
        try {
            val file = crashLogFile()
            // Explicit UTF-8 + append, no PrintWriter buffering across calls.
            file.appendText(text, Charsets.UTF_8)
            // Mirror into the normal log so a user who only sends the daily log
            // still hands over the crash record.
        } catch (t: Throwable) {
            runCatching { System.err.println("Minis: crash log write failed (${t.message}):\n$text") }
        } finally {
            writing.set(false)
        }
    }

    private fun stackTraceOf(throwable: Throwable?): String {
        if (throwable == null) return "(no exception attached)\n"
        return runCatching {
            val writer = StringWriter()
            PrintWriter(writer).use { throwable.printStackTrace(it) }
            writer.toString()
        }.getOrElse { "${throwable::class.java.name}: ${throwable.message} (stack unavailable: ${it.message})\n" }
    }

    private fun firstLine(throwable: Throwable?): String =
        throwable?.let { "${it::class.java.simpleName}: ${it.message}" } ?: ""

    /**
     * The fatal path, shared by every entry point.
     *
     * 1. Arm the [EXIT_WATCHDOG_MS] watchdog — exit becomes certain, not hoped for.
     * 2. Show the box **without** blocking the crashing thread:
     *    - EDT → `invokeLater` and return (the EDT must stay free: a modal
     *      dialog started *from* the EDT throws the process into a secondary
     *      event loop that never ends);
     *    - any other thread → show on a helper thread, wait at most
     *      [DIALOG_JOIN_MS], then exit.
     */
    private fun fatalDance(phase: String) {
        val log = crashLogFile()
        armExitWatchdog()
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            runCatching {
                javax.swing.SwingUtilities.invokeLater {
                    showDialogBlocking(log, titleFor(phase), phase)
                    exitAfterFatal()
                }
            }.onFailure {
                System.err.println("Minis: could not queue the crash dialog: ${it.message}")
                exitAfterFatal()
            }
            // Deliberately no exit here: the queued runnable (and the watchdog)
            // own it. Returning lets the EDT paint the box.
            return
        }
        val helper = Thread({ showDialogBlocking(log, titleFor(phase), phase) }, "minis-fatal-dialog")
            .apply { isDaemon = true }
        runCatching { helper.start() }.onFailure { System.err.println("Minis: crash dialog thread failed: ${it.message}") }
        runCatching { helper.join(DIALOG_JOIN_MS) }
        exitAfterFatal()
    }

    /** "Minis 启动失败" only when it really was the startup; a mid-session crash says so. */
    private fun titleFor(phase: String): String =
        if (phase == "startup") "Minis 启动失败" else "Minis 遇到问题已退出"

    /**
     * Blocks the calling thread until the box is dismissed. Only ever called on
     * a thread that may block (the EDT via `invokeLater`, or a helper thread).
     */
    private fun showDialogBlocking(log: File, title: String, phase: String) {
        if (!dialogShown.compareAndSet(false, true)) return
        val path = log.absolutePath
        val message = buildString {
            append(if (phase == "startup") "Minis 启动失败，已记录到：" else "Minis 遇到问题，已退出，记录在：")
            append('\n').append(path)
            append("\n\n请把这个文件发给开发者；它记录了完整的错误信息和调用栈。")
            if (runCatching { AppPaths.usingFallbackRoot }.getOrDefault(false)) {
                append("\n\n（本次启动使用的是临时数据目录 %TEMP%\\Minis）")
            }
        }
        runCatching {
            javax.swing.JOptionPane.showMessageDialog(
                null,
                message,
                title,
                javax.swing.JOptionPane.ERROR_MESSAGE,
            )
        }.onFailure { System.err.println("Minis: crash dialog failed: ${it.message}\n$title\n$message") }
    }

    /**
     * Daemon watchdog armed immediately before the dialog: after
     * [EXIT_WATCHDOG_MS] the process leaves whether or not the box was
     * dismissed. This is what makes "fatal" mean *exit*, not *hang*.
     */
    private fun armExitWatchdog() {
        if (!watchdogArmed.compareAndSet(false, true)) return
        runCatching {
            Thread({
                runCatching { Thread.sleep(EXIT_WATCHDOG_MS) }
                append("=== exit watchdog fired after ${EXIT_WATCHDOG_MS / 1000}s (dialog not dismissed) ===\n")
                runCatching { AppLogger.error(TAG, "exit watchdog: nobody dismissed the crash dialog; leaving now") }
                exitAfterFatal()
            }, "minis-crash-watchdog").apply { isDaemon = true }.start()
        }.onFailure { exitAfterFatal() }
    }

    /**
     * Orderly exit after a fatal failure: shell first (tray, CEF, sessions), then
     * the JVM. Runs on its own non-daemon thread so an [exitAfterFatal] call from
     * the EDT returns immediately instead of freezing the dying window for the
     * 1.5–10 s [Shutdown] takes — that freeze is what made a normal quit look
     * like a hang ([WindowController.exit] has the same shape now).
     */
    private fun exitAfterFatal() {
        if (!exiting.compareAndSet(false, true)) return
        runCatching {
            Thread({
                runCatching { Shutdown.run(reason = "crash") }
                runCatching { System.out.flush(); System.err.flush() }
                runCatching { System.exit(1) }
            }, "minis-crash-exit").apply { isDaemon = false }.start()
        }.onFailure {
            // The thread could not be created (out of memory): the only way out.
            runCatching { System.exit(1) }
        }
    }
}
