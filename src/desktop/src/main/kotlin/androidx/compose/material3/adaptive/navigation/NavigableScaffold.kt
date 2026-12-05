package androidx.compose.material3.adaptive.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.layout.ListDetailPaneScaffoldRole
import androidx.compose.material3.adaptive.layout.PaneScaffoldDirective
import androidx.compose.material3.adaptive.layout.ThreePaneScaffoldDestinationItem
import androidx.compose.material3.adaptive.layout.calculatePaneScaffoldDirective

/**
 * Navigates a list-detail pair of panes.
 *
 * The Android class of the same name is `internal` and backed by a saveable history; the
 * desktop shim keeps the history in a snapshot list so the host recomposes on navigation,
 * and exposes the members the ported screens read: [currentDestination] (which pane is
 * showing, and with which content key), [navigateTo], [navigateBack] and [canNavigateBack].
 */
class ThreePaneScaffoldNavigator<T> internal constructor(
    initialHistory: List<ThreePaneScaffoldDestinationItem<T>>,
    val scaffoldDirective: PaneScaffoldDirective,
) {
    private val history = mutableStateListOf<ThreePaneScaffoldDestinationItem<T>>().apply {
        addAll(initialHistory)
    }

    val currentDestination: ThreePaneScaffoldDestinationItem<T>? get() = history.lastOrNull()

    val currentDestinationHistory: List<ThreePaneScaffoldDestinationItem<T>> get() = history

    val canNavigateBack: Boolean get() = history.size > 1

    /** Show [contentKey] in [role], dropping any entries that came after that pane. */
    fun navigateTo(role: ListDetailPaneScaffoldRole, contentKey: T? = null) {
        val existing = history.indexOfFirst { it.pane == role }
        if (existing >= 0) {
            while (history.size > existing) history.removeAt(history.lastIndex)
            history[existing] = ThreePaneScaffoldDestinationItem(role, contentKey)
        } else {
            history.add(ThreePaneScaffoldDestinationItem(role, contentKey))
        }
    }

    fun navigateBack() {
        if (canNavigateBack) history.removeAt(history.lastIndex)
    }
}

@Composable
fun <T> rememberListDetailPaneScaffoldNavigator(
    scaffoldDirective: PaneScaffoldDirective? = null,
    initialDestinationHistory: List<ThreePaneScaffoldDestinationItem<T>> = emptyList(),
    initialExtraPaneContentKey: T? = null,
): ThreePaneScaffoldNavigator<T> {
    val directive = scaffoldDirective ?: calculatePaneScaffoldDirective(currentWindowAdaptiveInfo())
    return remember(directive, initialDestinationHistory) {
        ThreePaneScaffoldNavigator<T>(
            initialHistory = if (initialDestinationHistory.isEmpty()) {
                listOf(ThreePaneScaffoldDestinationItem<T>(ListDetailPaneScaffoldRole.List, null))
            } else {
                initialDestinationHistory
            },
            scaffoldDirective = directive,
        )
    }
}

/**
 * Lays the list and detail panes out for the current directive: two columns when the
 * window has room for two partitions (the desktop case this screen exists for) and a
 * single pane otherwise — the same collapse a phone gets.
 */
@Composable
fun <T> NavigableListDetailPaneScaffold(
    navigator: ThreePaneScaffoldNavigator<T>,
    modifier: Modifier = Modifier,
    listPane: @Composable () -> Unit,
    detailPane: @Composable () -> Unit,
) {
    val twoPane = navigator.scaffoldDirective.maxHorizontalPartitions >= 2
    Box(modifier.fillMaxSize()) {
        if (twoPane) {
            Row(Modifier.fillMaxSize()) {
                listPane()
                Box(Modifier.weight(1f)) { detailPane() }
            }
        } else if (navigator.currentDestination?.pane == ListDetailPaneScaffoldRole.Detail) {
            detailPane()
        } else {
            listPane()
        }
    }
}
