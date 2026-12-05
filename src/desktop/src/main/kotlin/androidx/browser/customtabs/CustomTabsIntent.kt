package androidx.browser.customtabs

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/**
 * `androidx.browser.customtabs.CustomTabsIntent` on the desktop.
 *
 * Chrome Custom Tabs are an Android-only surface. [launchUrl] hands the URL to
 * the system's default browser through `java.awt.Desktop`, which is what a
 * desktop user expects from "open the sign-in page"; if the platform has no
 * browser the call degrades to a log line.
 */
class CustomTabsIntent(val intent: Intent) {

    fun launchUrl(context: Context?, url: Uri?) {
        url?.let { openExternally(it.toString()) }
    }

    class Builder {

        fun setShowTitle(showTitle: Boolean): Builder = this
        fun setToolbarColor(color: Int): Builder = this
        fun setSecondaryToolbarColor(color: Int): Builder = this
        fun setNavigationBarColor(color: Int): Builder = this
        fun setInstantAppsEnabled(enabled: Boolean): Builder = this
        fun setUrlBarHidingEnabled(enabled: Boolean): Builder = this
        fun setShareState(state: Int): Builder = this

        fun build(): CustomTabsIntent = CustomTabsIntent(Intent("android.intent.action.VIEW"))
    }

    companion object {
        private const val TAG = "CustomTabsIntent"

        const val EXTRA_SESSION = "android.support.customtabs.extra.SESSION"

        internal fun openExternally(url: String) {
            runCatching {
                if (java.awt.Desktop.isDesktopSupported()) {
                    val desktop = java.awt.Desktop.getDesktop()
                    if (desktop.isSupported(java.awt.Desktop.Action.BROWSE)) desktop.browse(java.net.URI(url))
                }
            }.onFailure { Log.w(TAG, "could not open $url in a browser: ${it.message}") }
        }
    }
}
