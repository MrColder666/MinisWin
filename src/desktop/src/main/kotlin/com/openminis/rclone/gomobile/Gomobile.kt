package com.openminis.rclone.gomobile

/**
 * Desktop stand-in for the gomobile-generated bridge in the Android build
 * (`deps/rclone-mobile`, one Go runtime carrying both rclone and tsnet).
 *
 * The Windows build has no Go/mobile runtime, so every entry point exists with
 * the same shape but reports "unavailable" through the JSON envelope the
 * upstream Kotlin code already knows how to unwrap:
 *
 *     {"ok":false,"error":"..."}
 *
 * Callers (TailscaleNode, RcloneBridge, TailscalePathMonitor) keep their own
 * error handling and simply surface the message, which is exactly the "this
 * device has no embedded node" case the upstream code meets on Android when
 * the module is missing.
 */
object Gomobile {

    private fun unavailable(what: String): String =
        """{"ok":false,"error":"$what is not available in the desktop build (no Go bridge)"}"""

    // -- tsnet ---------------------------------------------------------------

    fun tsSetLogger(sink: LogSink?) = Unit

    fun tsStart(vararg args: Any?): String = unavailable("tsnet")
    fun tsStop(): String = unavailable("tsnet")
    fun tsLogout(): String = unavailable("tsnet")
    fun tsStatus(): String = unavailable("tsnet")
    fun tsRoutes(): String = unavailable("tsnet")
    fun tsDialTest(vararg args: Any?): String = unavailable("tsnet")
    fun tsSetAcceptRoutes(vararg args: Any?): String = unavailable("tsnet")
    fun tsSetExitNode(vararg args: Any?): String = unavailable("tsnet")
    fun tsSetDefaultRouteInterface(vararg args: Any?): String = unavailable("tsnet")
    fun tsSetInterfaces(vararg args: Any?): String = unavailable("tsnet")
    fun tsNetworkChanged(vararg args: Any?): String = unavailable("tsnet")

    // -- net (routing / diagnostics / transparent proxy) ---------------------

    fun netConfigure(vararg args: Any?): String = unavailable("net")
    fun netStop(): String = unavailable("net")
    fun netStatus(): String = unavailable("net")
    fun netHealth(): String = unavailable("net")
    fun netDecide(vararg args: Any?): String = unavailable("net")
    fun netDiagnose(vararg args: Any?): String = unavailable("net")
    fun netSelfTest(vararg args: Any?): String = unavailable("net")
    fun netProbe(vararg args: Any?): String = unavailable("net")
    fun netShellProbe(vararg args: Any?): String = unavailable("net")
    fun netTestUpstream(vararg args: Any?): String = unavailable("net")
    fun netHookRoutes(vararg args: Any?): String = unavailable("net")
    fun netHookRoutes2(vararg args: Any?): String = unavailable("net")
    fun netXparentStart(vararg args: Any?): String = unavailable("net")
    fun netXparentStop(): String = unavailable("net")
    fun netXparentStatus(): String = unavailable("net")

    // -- rclone --------------------------------------------------------------

    fun rcloneInitialize(): String = unavailable("rclone")
    fun rcloneSetSocks(vararg args: Any?): String = unavailable("rclone")

    fun rcloneRPC(vararg args: Any?): RcloneRpcResult =
        RcloneRpcResult(503L, """{"error":"rclone is not available in the desktop build (no Go bridge)"}""")
}

/** Result struct of `Gomobile.rcloneRPC` (Go's `RcloneRpcResult`). */
class RcloneRpcResult(val status: Long, val output: String?)

/** Logger callback handed to `Gomobile.tsSetLogger`. */
fun interface LogSink {
    fun line(line: String)
}
