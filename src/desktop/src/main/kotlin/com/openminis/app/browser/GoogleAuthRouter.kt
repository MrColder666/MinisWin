package com.openminis.app.browser

import android.content.Context

/**
 * Desktop replacement for upstream `browser/GoogleAuthRouter`, which hands Google
 * sign-in URLs to a Custom Tab because Google refuses OAuth inside a plain
 * WebView (`disallowed_useragent`).
 *
 * Windows has no Custom Tab and the desktop browser surface is not a Google
 * WebView either, so [shouldRouteExternally] stays false — the in-app preview
 * handles the URL — and [openInCustomTab] opens it with the system handler as a
 * fallback for callers that decided to route out anyway.
 */
object GoogleAuthRouter {

    /** Hosts that must never be rendered inside the in-app web surface. */
    private val authHosts = listOf("accounts.google.com", "accounts.youtube.com")

    fun shouldRouteExternally(url: String): Boolean {
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase() ?: return false
        return authHosts.any { host == it || host.endsWith(".$it") }
    }

    /**
     * Upstream launches an `ACTION_VIEW` Custom Tab. The desktop equivalent is
     * the user's default browser; a no-op when desktop integration is absent so
     * a failed hand-off never breaks sign-in flow code.
     */
    fun openInCustomTab(context: Context, url: String): Boolean = runCatching {
        val os = System.getProperty("os.name", "").lowercase()
        val cmd = when {
            os.contains("win") -> listOf("rundll32", "url.dll,FileProtocolHandler", url)
            os.contains("mac") -> listOf("open", url)
            else -> listOf("xdg-open", url)
        }
        ProcessBuilder(cmd).redirectErrorStream(true).start()
        true
    }.getOrDefault(false)
}
