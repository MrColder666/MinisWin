package com.openminis.app.terminal

import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide broker for URLs captured from shell stdout via the OSC
 * `MinisOpenURL` marker (emitted by `/usr/local/bin/minis-open`).
 *
 * Copied from upstream `terminal/MinisOpenUrlBroker.kt`: it is pure state
 * (three flows) with no Android service behind it. The chat screen collects
 * [pendingUrl] and routes the captured URL into its existing link handler:
 *
 *   * `http(s)://` / `about:`  → in-app preview
 *   * `minis://<deep-link>`    → deep link handler
 *   * `minis://<host>/<path>`  → in-app file preview by extension
 *
 * Whichever observer handles the URL calls [consume] so siblings skip it.
 */
object MinisOpenUrlBroker {
    private val _pendingUrl = MutableStateFlow<Uri?>(null)
    val pendingUrl: StateFlow<Uri?> = _pendingUrl.asStateFlow()

    private val _toolSheetVisible = MutableStateFlow(false)
    val toolSheetVisible: StateFlow<Boolean> = _toolSheetVisible.asStateFlow()

    private val _terminalVisible = MutableStateFlow(false)
    val terminalVisible: StateFlow<Boolean> = _terminalVisible.asStateFlow()

    fun offer(uri: Uri) {
        _pendingUrl.value = uri
    }

    fun offer(uriString: String) {
        val parsed = runCatching { Uri.parse(uriString) }.getOrNull() ?: return
        if (!isSupportedScheme(parsed.scheme)) return
        _pendingUrl.value = parsed
    }

    fun consume() {
        _pendingUrl.value = null
    }

    fun setToolSheetVisible(visible: Boolean) {
        _toolSheetVisible.value = visible
    }

    fun setTerminalVisible(visible: Boolean) {
        _terminalVisible.value = visible
    }

    /**
     * Schemes `minis-open` may emit and that the host knows how to route:
     * `http`/`https`/`about` to the in-app browser preview, `minis` to a deep
     * link or an in-app file preview.
     */
    fun isSupportedScheme(scheme: String?): Boolean {
        val s = scheme?.lowercase() ?: return false
        return s == "http" || s == "https" || s == "about" || s == "minis"
    }

    /** True for schemes that render as a web preview rather than a file preview. */
    fun isWebScheme(scheme: String?): Boolean {
        val s = scheme?.lowercase() ?: return false
        return s == "http" || s == "https" || s == "about"
    }
}
