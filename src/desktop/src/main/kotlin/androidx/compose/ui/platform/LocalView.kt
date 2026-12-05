package androidx.compose.ui.platform

import androidx.compose.runtime.Composable

/**
 * `LocalView` on the desktop: there is no Android View tree, so this exposes
 * the window/context placeholder upstream screens pass to WebViews and
 * clipboard helpers.
 */
private val desktopView: android.view.View by lazy {
    android.view.View(android.content.Context())
}

val LocalView = androidx.compose.runtime.staticCompositionLocalOf<android.view.View> { desktopView }

@Composable
fun LocalClipboard(): Any? = null
