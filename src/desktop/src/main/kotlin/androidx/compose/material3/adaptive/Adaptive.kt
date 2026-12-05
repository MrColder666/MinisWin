package androidx.compose.material3.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import androidx.window.core.layout.WindowSizeClass

/**
 * Stand-in for `androidx.compose.material3.adaptive`.
 *
 * Only `androidx.compose.material3.adaptive:adaptive*` exists as an Android/desktop
 * split: JetBrains publishes the `adaptive` artifact (Maven central, up to 1.4.0-alpha01)
 * but it is built against Compose 1.9's material3 ABI, and the port runs Compose 1.13 —
 * mixing them breaks the material3 classpath. The ported screens only need three things
 * from it (window size class, a pane directive, and a list-detail navigator), so the
 * desktop keeps that small surface under the upstream package names.
 *
 * Unlike a single-pane stub, this one really splits: the navigator drives an actual
 * two-column layout when the directive allows two partitions, which is the desktop
 * behaviour the upstream screen was written for.
 */
@RequiresOptIn(
    message = "The Material 3 adaptive APIs are experimental and may change in the future.",
    level = RequiresOptIn.Level.WARNING,
)
annotation class ExperimentalMaterial3AdaptiveApi

/** Window posture. Desktop windows are always a flat, unfolded surface. */
class Posture {
    val isTabletop: Boolean get() = false
    val isBookPosture: Boolean get() = false
    val isSeparating: Boolean get() = false
}

/** `WindowAdaptiveInfo`: the current window size class plus its posture. */
data class WindowAdaptiveInfo(
    val windowSizeClass: WindowSizeClass,
    val windowPosture: Posture = Posture(),
)

/** The window's current size class, measured from the live Compose window. */
@Composable
fun currentWindowAdaptiveInfo(): WindowAdaptiveInfo {
    val density = LocalDensity.current
    val size = LocalWindowInfo.current.containerSize
    val widthDp = with(density) { size.width.toDp().value.toInt() }
    val heightDp = with(density) { size.height.toDp().value.toInt() }
    return WindowAdaptiveInfo(WindowSizeClass.compute(widthDp, heightDp))
}

/** The window's current size in pixels. */
@Composable
fun currentWindowSize(): IntSize = LocalWindowInfo.current.containerSize

/** Convenience for shims that only need a container. */
@Composable
internal fun AdaptiveContainer(content: @Composable () -> Unit) = Box { content() }
