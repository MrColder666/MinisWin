package com.openminis.app.browser

/**
 * Desktop replacement for upstream `browser/SiteCookieCleaner`, which enumerates
 * and clears the WebView cookie jar for one site.
 *
 * Windows keeps no WebView cookie jar, so there is nothing to enumerate: the
 * functions answer "no cookies" and "nothing cleared" instead of failing, which
 * is what the settings sheet and the DEV_TOOLS cookie RPC render.
 *
 * `cm` is typed loosely (`Any?`) on purpose — upstream passes the result of
 * `android.webkit.CookieManager.getInstance()`, and the desktop build has no
 * WebView shim to name it with.
 */
object SiteCookieCleaner {

    /** Result of [clear]; mirrors upstream's shape so callers destructure it. */
    data class Result(
        val cleared: Boolean,
        val found: List<String> = emptyList(),
        val remaining: List<String> = emptyList(),
    )

    /** Cookie NAMES (never values) that the site of [domain] sends. */
    fun cookieNamesFor(domain: String, cm: Any? = null): List<String> = emptyList()

    /** Remove every cookie of [domain]. No store to touch on the desktop. */
    fun clear(domain: String, cm: Any? = null): Result =
        Result(cleared = false, found = emptyList(), remaining = emptyList())
}
