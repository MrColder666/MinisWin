package com.openminis.app.sandbox

/**
 * The Android offload protocol, reduced to what the desktop can honour.
 *
 * Upstream, a guest process inside PRoot reaches the app's native code over an
 * abstract Unix socket: `android-calendar`, `minis-model-use`, `android-shizuku-cli`
 * and friends are tiny stubs that forward argv to a handler in this process,
 * which owns the real Android APIs. On Windows there is no guest socket and no
 * Android API behind it, so [NativeOffloadServer] serves nothing — the request
 * and result types remain because the debug RPCs construct requests and call
 * handlers directly, and those handlers answer an explicit
 * "not supported on desktop" result instead of failing silently.
 */
data class NativeOffloadRequest(
    /** Guest pid, or -1 for an in-app caller (the debug RPCs use -1). */
    val pid: Int,
    /** argv including argv[0] (the CLI name). */
    val argv: List<String>,
    val env: Map<String, String>,
    val cwd: String,
    /** Chat session the caller belongs to, if any. */
    val sessionId: String? = null,
)

data class NativeOffloadResult(
    val exitCode: Int,
    val output: String,
)

fun interface NativeOffloadHandler {
    fun handle(request: NativeOffloadRequest): NativeOffloadResult
}

object NativeOffloadServer {

    /** No handlers can be reached from outside the app on Windows. */
    val registeredHandlers: Set<String> get() = emptySet()

    /** Nothing can be in flight: there is no socket to arrive on. */
    fun inFlightSummary(): String = "desktop: no offload socket (0 in flight)"

    /** Kept for callers that start the server at boot; nothing to bind. */
    fun start() {
        android.util.Log.d("NativeOffloadServer", "start: no-op on Windows (no PRoot guest, no offload socket)")
    }

    fun stop() {
        // Nothing was bound.
    }
}
