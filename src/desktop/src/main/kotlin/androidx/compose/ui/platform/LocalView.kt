package androidx.compose.ui.platform

import androidx.compose.runtime.Composable

/**
 * `LocalView` on the desktop: there is no Android View tree, so this exposes
 * the window/context placeholder upstream screens pass to WebViews and
 * clipboard helpers.
 */
val LocalView = androidx.compose.runtime.staticCompositionLocalOf<Any?> { null }

@Composable
fun LocalClipboard(): Any? = null
