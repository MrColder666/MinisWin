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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The last line of defence: **an exception must never be invisible again.**
 *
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
 * When the failure is fatal (the main thread or the EDT died, or the app never
 * got its window), a **pure Swing** `JOptionPane` says "Minis 启动失败" and shows
 * that path. Swing rather than Compose on purpose: the failure may well *be*
 * Compose, and a dialog that needs the thing that just died explains nothing.
 */
object CrashHandler {

    private const val TAG = "CrashHandler"

    /** `crash-20251206.log` — one file per day, appended. */
    private const val FILE_PREFIX = "crash-"

    private val fileDateFormat = SimpleDateFormat("yyyyMMdd", Locale.US)
    private val stampFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    /** Non-reentrant: a guard against a handler that throws inside itself. */
    private val writing = AtomicBoolean(false)
    private val dialogShown = AtomicBoolean(false)

    @Volatile
    private var installed = false

    @Volatile
    private var previousHandler: Thread.UncaughtExceptionHandler? = null

    /** The app-wide scope. Filled with [appScopeHandler] so a leak is reported, not lost. */
    val appScope: CoroutineScope by lazy {
        CoroutineScope(SupervisorJob() + Dispatchers.Default + appScopeHandler)
    }

    private val appScopeHandler = handler("app-scope")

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
                val fatal = thread == null || isFatalThread(name)
                record(
                    throwable,
                    origin = "uncaught[$name]",
                    detail = "thread=${name} id=${thread?.id ?: -1}",
                    fatal = fatal,
                    showDialog = fatal,
                )
                // Keep the JVM's own report (stderr → the app's log capture) as
                // well: a crash file with a truncated stack is worse than two.
                runCatching { previousHandler?.uncaughtException(thread, throwable) }
                if (fatal) exitAfterFatal()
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

    /** `main` and the Swing/AWT event thread are the two that mean "the app died". */
    private fun isFatalThread(name: String): Boolean =
        name == "main" || name.startsWith("AWT-EventQueue") || name.startsWith("SwingWorker")

    /**
     * A startup failure that `main()` caught itself (`runApp()` throwing, a
     * bootstrap step that cannot continue). Logs, shows the dialog and exits —
     * the process must not limp on with no window.
     */
    fun fatalStartup(throwable: Throwable, phase: String) {
        record(throwable, origin = "startup[$phase]", detail = "phase=$phase", fatal = true, showDialog = true)
        exitAfterFatal()
    }

    /**
     * Appends one crash record. Never throws, never blocks the caller for long
     * (a single line-buffered write), and never recurses into itself.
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
            append("  root=").append(runCatching { AppPaths.root.toString() }.getOrDefault("?"))
            if (detail.isNotEmpty()) append('\n').append(detail.trimEnd())
            context.forEach { (k, v) -> append('\n').append(k).append('=').append(v) }
            append('\n')
            append(stackTraceOf(throwable))
            append("----------------------------------------\n")
        }
        append(body)
        runCatching { AppLogger.error(TAG, "$origin${if (fatal) " [FATAL]" else ""}: ${target.absolutePath}\n${firstLine(throwable)}") }
        if (showDialog) showFatalDialog(target)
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
        if (!writing.compareAndSet(false, true)) return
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
     * The "Minis 启动失败" box. Pure Swing, always-on-top, and it names the crash
     * log so the user can attach it. Waits for the user to dismiss it (bounded,
     * so a dead EDT cannot hang the process forever).
     */
    private fun showFatalDialog(log: File) {
        if (!dialogShown.compareAndSet(false, true)) return
        val path = log.absolutePath
        val message = buildString {
            append("Minis 启动失败，已记录到：")
            append('\n').append(path)
            append("\n\n请把这个文件发给开发者；它记录了完整的错误信息和调用栈。")
            if (runCatching { AppPaths.usingFallbackRoot }.getOrDefault(false)) {
                append("\n\n（本次启动使用的是临时数据目录 %TEMP%\\Minis）")
            }
        }
        val show = Runnable {
            runCatching {
                javax.swing.JOptionPane.showMessageDialog(
                    null,
                    message,
                    "Minis 启动失败",
                    javax.swing.JOptionPane.ERROR_MESSAGE,
                )
            }
        }
        val latch = CountDownLatch(1)
        runCatching {
            if (javax.swing.SwingUtilities.isEventDispatchThread()) {
                show.run()
            } else {
                javax.swing.SwingUtilities.invokeLater {
                    try {
                        show.run()
                    } finally {
                        latch.countDown()
                    }
                }
                // The user may keep the box open as long as they like; the cap
                // only protects against an EDT that never runs our runnable.
                latch.await(180, TimeUnit.SECONDS)
            }
        }.onFailure { System.err.println("Minis: crash dialog failed: ${it.message}") }
    }

    /** Orderly exit after a fatal failure: shell first (tray, CEF, sessions), then the JVM. */
    private fun exitAfterFatal() {
        runCatching { Shutdown.run(reason = "crash") }
        runCatching { System.out.flush(); System.err.flush() }
        runCatching { System.exit(1) }
    }
}
