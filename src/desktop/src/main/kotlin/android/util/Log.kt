package android.util

/**
 * `android.util.Log` on the desktop: upstream calls it directly (it is a
 * framework class on Android), so the shim keeps those files compiling
 * unchanged. Output goes to the process console with the same tag shape.
 */
object Log {
    /**
     * The JVM's ORIGINAL stdout, captured before `AppLogger` replaces
     * `System.out` with its capture stream.
     *
     * Why: `AppLogger.log()` is `@Synchronized` and calls this shim, while the
     * capture stream's `write()` calls back into `AppLogger.writeFileLine()`.
     * Writing through the *capture* stream therefore takes its `PrintStream`
     * monitor while holding the `AppLogger` monitor, and a background thread
     * that is printing holds the `PrintStream` monitor while waiting for the
     * `AppLogger` monitor — a textbook ABBA deadlock. Measured on a real
     * machine with `jcmd Thread.print`:
     *
     *     "main"  BLOCKED  at java.io.PrintStream.writeln
     *             - locked <…AppLogger>
     *     "minis-scheduled-boot"  BLOCKED  at AppLogger.writeFileLine
     *
     * The app then sat at 60 MB with no window, on every launch. Writing through
     * this field keeps the shim's output (and its stack traces) out of the
     * capture stream, so the two locks are never taken in opposite orders. The
     * lines still reach the log file via `AppLogger.writeFileLine`, which every
     * `AppLogger.log()` call performs itself.
     */
    @JvmStatic
    var rawOut: java.io.PrintStream? = null

    private val sink: java.io.PrintStream get() = rawOut ?: System.out

    const val VERBOSE = 2
    const val DEBUG = 3
    const val INFO = 4
    const val WARN = 5
    const val ERROR = 6
    const val ASSERT = 7

    @JvmStatic fun v(tag: String, msg: String): Int = print('V', tag, msg, null)
    @JvmStatic fun v(tag: String, msg: String, tr: Throwable?): Int = print('V', tag, msg, tr)
    @JvmStatic fun d(tag: String, msg: String): Int = print('D', tag, msg, null)
    @JvmStatic fun d(tag: String, msg: String, tr: Throwable?): Int = print('D', tag, msg, tr)
    @JvmStatic fun i(tag: String, msg: String): Int = print('I', tag, msg, null)
    @JvmStatic fun i(tag: String, msg: String, tr: Throwable?): Int = print('I', tag, msg, tr)
    @JvmStatic fun w(tag: String, msg: String): Int = print('W', tag, msg, null)
    @JvmStatic fun w(tag: String, msg: String, tr: Throwable?): Int = print('W', tag, msg, tr)
    @JvmStatic fun w(tag: String, tr: Throwable): Int = print('W', tag, tr.message ?: "", tr)
    @JvmStatic fun e(tag: String, msg: String): Int = print('E', tag, msg, null)
    @JvmStatic fun e(tag: String, msg: String, tr: Throwable?): Int = print('E', tag, msg, tr)
    @JvmStatic fun wtf(tag: String, msg: String): Int = print('A', tag, msg, null)
    @JvmStatic fun wtf(tag: String, msg: String, tr: Throwable?): Int = print('A', tag, msg, tr)
    @JvmStatic fun isLoggable(tag: String, level: Int): Boolean = true

    /** `Log.println(priority, tag, msg)` — the level is a number, not a letter. */
    @JvmStatic
    fun println(priority: Int, tag: String, msg: String): Int {
        val level = when (priority) {
            VERBOSE -> 'V'
            DEBUG -> 'D'
            INFO -> 'I'
            WARN -> 'W'
            ERROR -> 'E'
            else -> 'A'
        }
        return print(level, tag, msg, null)
    }

    @JvmStatic
    fun println(priority: Int, tag: String, msg: String, tr: Throwable?): Int {
        val level = when (priority) {
            VERBOSE -> 'V'
            DEBUG -> 'D'
            INFO -> 'I'
            WARN -> 'W'
            ERROR -> 'E'
            else -> 'A'
        }
        return print(level, tag, msg, tr)
    }
    @JvmStatic fun getStackTraceString(tr: Throwable?): String = tr?.stackTraceToString() ?: ""

    private fun print(level: Char, tag: String, msg: String, tr: Throwable?): Int {
        runCatching { sink.println("$level/$tag: $msg") }
        if (tr != null) runCatching { tr.printStackTrace(sink) }
        return 0
    }
}
