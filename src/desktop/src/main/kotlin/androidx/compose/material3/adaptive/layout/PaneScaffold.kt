package androidx.compose.material3.adaptive.layout

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.material3.adaptive.WindowAdaptiveInfo
import androidx.window.core.layout.WindowSizeClass

/** Which of the three list-detail panes a destination belongs to. */
enum class ListDetailPaneScaffoldRole { List, Detail, Extra }

/** One entry of the pane navigator's history: a pane plus the key shown in it. */
data class ThreePaneScaffoldDestinationItem<T>(
    val pane: ListDetailPaneScaffoldRole,
    val contentKey: T? = null,
)

/**
 * The resolved pane layout parameters.
 *
 * The desktop keeps the three fields upstream actually reads or copies —
 * [maxHorizontalPartitions] decides whether the layout is split at all,
 * [defaultPanePreferredWidth] is the width the list pane asks for, and
 * [horizontalPartitionSpacerSize] is the gutter the framework inserts between
 * partitions. Android's constants: split from MEDIUM (600dp) up, 44dp gutters.
 */
data class PaneScaffoldDirective(
    val maxHorizontalPartitions: Int = 2,
    val defaultPanePreferredWidth: Dp = 360.dp,
    val horizontalPartitionSpacerSize: Dp = 44.dp,
)

/**
 * Android splits at MEDIUM width; the desktop is expected to be a wide window, so the
 * threshold is the same one the upstream screen checks for itself (EXPANDED, 840dp),
 * raised rather than lowered so a narrow window degrades to a single pane exactly like a
 * phone does instead of squeezing two columns.
 */
fun calculatePaneScaffoldDirective(adaptiveInfo: WindowAdaptiveInfo): PaneScaffoldDirective {
    val wide = adaptiveInfo.windowSizeClass.isWidthAtLeastBreakpoint(
        WindowSizeClass.WIDTH_DP_EXPANDED_LOWER_BOUND,
    )
    val tall = adaptiveInfo.windowSizeClass.isHeightAtLeastBreakpoint(
        WindowSizeClass.HEIGHT_DP_MEDIUM_LOWER_BOUND,
    )
    return PaneScaffoldDirective(maxHorizontalPartitions = if (wide && tall) 2 else 1)
}

/**
 * A pane in the scaffold. On Android this cross-fades between the panes' contents; the
 * desktop shim only needs the layout slot, so it is a plain box that forwards [modifier]
 * (upstream sets an explicit width on the list pane through it).
 */
@Composable
fun AnimatedPane(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Box(modifier.fillMaxSize()) { content() }
}
