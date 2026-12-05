package android.util

/**
 * `android.util.Log` on the desktop: upstream calls it directly (it is a
 * framework class on Android), so the shim keeps those files compiling
 * unchanged. Output goes to the process console with the same tag shape.
 */
object Log {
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
        println("$level/$tag: $msg")
        tr?.printStackTrace()
        return 0
    }
}
