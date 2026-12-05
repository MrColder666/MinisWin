package com.openminis.app.diagnostics

import android.app.Application

/**
 * Desktop stand-in for the Android jank/perf tracer.
 *
 * The upstream `JankDiag` is built on hardware-only instrumentation —
 * `Choreographer.postFrameCallback`, `Window.OnFrameMetricsAvailableListener`,
 * `FrameMetrics.GPU_DURATION`, thermal status, display modes — none of which exist
 * off Android, and none of which describe a Windows window's AWT/Compose render
 * loop. Rather than fake frame metrics that would only ever be zero, the desktop
 * build keeps the call surface (every call site upstream compiles to a no-op) so
 * the ~600 ported files stay verbatim. Real desktop diagnostics come from the
 * logger and the shell, not from here.
 */
object JankDiag {

    fun start(application: Application) {}

    fun onLoggingStarted() {}

    fun setScreen(route: String?) {}

    fun enterScreen(label: String) {}

    fun leaveScreen(label: String) {}

    fun setStreaming(active: Boolean) {}

    fun onStreamChunk(totalChars: Int) {}

    fun onStreamPublish() {}

    fun onNewestRowRecompose() {}

    fun onStreamParse(fragLen: Int, ms: Double) {}

    fun beginOpen(sessionId: String) {}

    fun openStage(sessionId: String, stage: String) {}

    fun openStable(sessionId: String, messages: Int, rows: Int, prewarmMs: Long) {}

    fun onCancelStreamStart() {}

    fun onCancelStreamEnd() {}
}
