package com.openminis.app.ui.webview

/**
 * Stand-in for upstream's `ui/webview/WebViewRenderProcess`.
 *
 * Android's WebView can lose its renderer process; `WebViewClient.onRenderProcessGone`
 * then asks the app whether it handled the loss (`true` = the host recovered and the
 * WebView must not be killed). The desktop has no separate renderer, so there is
 * nothing to recover from and the answer is always `true`.
 */
object WebViewRenderProcess {

    fun handle(tag: String, detail: String?): Boolean {
        android.util.Log.w(tag, "render process gone: ${detail ?: "unknown"}")
        return true
    }
}
