package com.openminis.app.offload

import android.content.Context
import java.awt.Desktop
import java.net.URI
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Privileged-execution gateway — the Windows answer.
 *
 * On Android this drives a binder connection to Shizuku / AXManager / Sui and
 * runs commands with their privilege. Windows has no such service: elevation is
 * a per-process UAC prompt, not a shell this app may borrow. The state machine
 * therefore settles on [State.NOT_INSTALLED] and stays there — the settings
 * screens render the same "not available" card they show on a device without a
 * manager, which is the truth here.
 *
 * Every method keeps the Android signature so the ported UI compiles unchanged;
 * none of them reports a capability the platform does not have.
 */
object ShizukuManager {

    private const val TAG = "ShizukuManager"

    enum class State { NOT_INSTALLED, NOT_RUNNING, NEED_PERMISSION, READY }

    data class Snapshot(
        val state: State,
        /** Manager protocol version, -1 = unknown. */
        val version: Int = -1,
        val uid: Int = -1,
        /** True when the binder came from Sui (a root module). */
        val isSui: Boolean = false,
    )

    data class ProcessResult(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
    ) {
        val combined: String get() = if (stderr.isEmpty()) stdout else "$stdout\n$stderr".trimEnd()
    }

    private val _snapshot = MutableStateFlow(Snapshot(State.NOT_INSTALLED))
    val snapshot: StateFlow<Snapshot> = _snapshot.asStateFlow()

    /** Re-probe. Always NOT_INSTALLED here; kept so screens can refresh on entry. */
    fun refresh() {
        _snapshot.value = Snapshot(State.NOT_INSTALLED)
    }

    fun isReady(): Boolean = false

    /** No manager APK can be installed for a Windows build. */
    fun isInstalled(): Boolean = false

    fun isSui(): Boolean = false

    fun installedManagerPackage(): String? = null

    /** Nothing to grant: there is no binder to ask. */
    fun requestPermission(): Boolean = false

    /** The manager app is an Android app; there is none to open. */
    fun openShizukuApp(context: Context) {
        android.util.Log.i(TAG, "openShizukuApp: no Shizuku-protocol manager exists on Windows")
    }

    /**
     * Open the project page in the default browser. The link is real even though
     * the capability is not: a user reading this screen on Windows can see where
     * the Android counterpart comes from.
     */
    fun openInstallPage(context: Context, url: String = ShizukuBackend.SHIZUKU_GITHUB_URL) {
        val opened = runCatching {
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) return@runCatching false
            Desktop.getDesktop().browse(URI(url))
            true
        }.getOrDefault(false)
        if (!opened) android.util.Log.i(TAG, "openInstallPage: cannot open a browser here ($url)")
    }

    /**
     * Refused, with the reason in the result: no privileged process exists to
     * run [argv] in. Callers (the `android-shizuku-cli` offload handler, the
     * debug RPC) surface this text to the model.
     */
    fun runProcess(
        argv: Array<String>,
        env: Array<String>? = null,
        cwd: String? = null,
        timeoutMs: Long = 5_000L,
    ): ProcessResult = ProcessResult(
        exitCode = 126,
        stdout = "",
        stderr = "shizuku not available: Windows has no Shizuku-protocol privileged shell",
    )

    /** There is no Android SDK on the host; report the value upstream reads. */
    fun deviceSdk(): Int = -1
}
