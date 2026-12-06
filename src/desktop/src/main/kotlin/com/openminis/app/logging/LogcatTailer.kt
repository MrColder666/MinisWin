package com.openminis.app.logging

/**
 * Desktop counterpart of upstream's `logging/LogcatTailer.kt`.
 *
 * Why this exists: `logcat` is the Android logging daemon. There is no such
 * program on Windows, and the upstream implementation (`@Synchronized start()`
 * → `ProcessBuilder("logcat", …)` → on failure `Log.w(...)`) is not merely
 * useless here, it is a **startup deadlock**:
 *
 *   main → AppLogger.startCapture → LogcatTailer.start  (holds the tailer monitor)
 *        → pb.start() throws                                   (no logcat.exe)
 *        → Log.w(...)                                          (our android.util.Log shim)
 *        → println                                             (System.out is replaced by AppLogger's capture)
 *        → AppLogger writes a line                             (needs the logger monitor)
 *        → blocked by the very thread that is inside startCapture
 *
 * Measured on a real machine: `jcmd <pid> Thread.print` showed
 * `"main" … waiting for monitor entry at LogcatTailer.start(LogcatTailer.kt:86)`,
 * the process sat at 64 MB with no window and never wrote a log file, on every
 * launch.
 *
 * So on the desktop the tailer is a no-op — but an honest one: `start()` logs a
 * single line through [AppLogger] (never through `Log`, which is what recursed)
 * saying that Android's logcat capture does not apply here, and the rest of the
 * capture pipeline is unaffected.
 *
 * The upstream file is therefore excluded from `port/upstream-files.txt`; this
 * class is compiled in its place and keeps the same package, name and API
 * (`LogcatTailer(minPriority, sink)`, `start()`, `stop()`) that
 * `AppLogger.startCapture()` / `stopCapture()` call.
 */
internal class LogcatTailer(
    @Suppress("UNUSED_PARAMETER") private val minPriority: Char = 'V',
    @Suppress("UNUSED_PARAMETER") private val sink: (String) -> Unit,
) {

    @Volatile
    private var started = false

    /**
     * No `logcat` to attach to. Logged once per process so the "why is there no
     * framework log in this file" question has an answer at the top of the log.
     */
    fun start() {
        if (started) return
        started = true
        runCatching {
            // NOT android.util.Log: that is captured by System.out, and we are
            // called from inside startCapture — that is the deadlock above.
            AppLogger.info("LogcatTailer", "no logcat on Windows: framework Log output is not captured")
        }
    }

    fun stop() {
        started = false
    }
}
