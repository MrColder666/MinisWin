package androidx.compose.material3.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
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

/**
 * The size the chat may actually lay out in: the window minus the right-hand dock.
 *
 * `LocalWindowInfo.containerSize` measures the whole window, so with the dock open
 * the chat's split still believed it had a 1280 dp canvas: the session list kept
 * its 340 dp and the message column was left with ~344 dp — narrower than a phone.
 * `DockController.occupiedWidthDp` publishes the dock's real width (0 when it is
 * closed), so the pane decision now sees the content width (v0.8.5).
 */
/**
 * How much of *this* window's width the dock occupies, in dp (v0.9.0, P2-4).
 *
 * The dock used to be read from the process-wide `DockController.occupiedWidthDp`
 * inside this function, which meant a second window — 桌面设置 — also subtracted
 * 420 dp from itself even though it has no dock: its size class said "compact",
 * so the settings screen rendered its phone layout in a 580 dp window.
 *
 * The width is now provided by the composition that actually owns the dock
 * (`DesktopShell`), and every other window gets the default 0.
 */
val LocalDockOccupiedWidthDp = compositionLocalOf { 0 }

@Composable
fun currentWindowAdaptiveInfo(): WindowAdaptiveInfo {
    val density = LocalDensity.current
    val size = LocalWindowInfo.current.containerSize
    val dockWidthDp = LocalDockOccupiedWidthDp.current
    val windowWidthDp = with(density) { size.width.toDp().value.toInt() }
    val heightDp = with(density) { size.height.toDp().value.toInt() }
    // Never below a phone: a very wide dock must not turn the chat into a
    // 0 dp column (the split code also guards, but the breakpoint has to be sane).
    val widthDp = (windowWidthDp - dockWidthDp).coerceAtLeast(1)
    return WindowAdaptiveInfo(WindowSizeClass.compute(widthDp, heightDp))
}

/**
 * The size the chat may lay out in, in pixels: the window minus the dock.
 *
 * Upstream's `ChatSplitScaffold` turns this into the width it compares against
 * `WIDTH_DP_MEDIUM_LOWER_BOUND`, so it has to be the content width for the same
 * reason [currentWindowAdaptiveInfo] does (v0.8.5).
 */
@Composable
fun currentWindowSize(): IntSize {
    val size = LocalWindowInfo.current.containerSize
    val dockWidthDp = LocalDockOccupiedWidthDp.current
    val dockPx = with(LocalDensity.current) { dockWidthDp.dp.roundToPx() }
    return IntSize((size.width - dockPx).coerceAtLeast(1), size.height)
}

/** Convenience for shims that only need a container. */
@Composable
internal fun AdaptiveContainer(content: @Composable () -> Unit) = Box { content() }
