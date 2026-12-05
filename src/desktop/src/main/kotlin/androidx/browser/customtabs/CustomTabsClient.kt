package androidx.browser.customtabs

import android.content.Context

/**
 * `androidx.browser.customtabs.CustomTabsClient` on the desktop.
 *
 * Upstream asks for a Custom Tabs provider before deciding how to open a
 * sign-in page, and falls back to a raw `ACTION_VIEW` when there is none —
 * which on the desktop opens nothing at all. So this answers with a stable
 * pseudo-provider whenever the platform has a default browser:
 * [CustomTabsIntent.launchUrl] maps it to `java.awt.Desktop.browse`, and
 * `NetworkSettingsScreen.openSignInPage` therefore returns true and the page
 * really opens.
 */
class CustomTabsClient private constructor() {

    companion object {
        /** Pseudo package name for "whatever browser Windows has". */
        const val DESKTOP_BROWSER_PACKAGE = "com.openminis.desktop.browser"

        @JvmStatic
        fun getPackageName(context: Context?, packages: List<String>?): String? =
            if (hasBrowser()) DESKTOP_BROWSER_PACKAGE else null

        @JvmStatic
        fun connect(context: Context?, packages: List<String>?, callback: Any?): Boolean = false

        internal fun hasBrowser(): Boolean = runCatching {
            java.awt.Desktop.isDesktopSupported() &&
                java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)
        }.getOrDefault(false)
    }
}
