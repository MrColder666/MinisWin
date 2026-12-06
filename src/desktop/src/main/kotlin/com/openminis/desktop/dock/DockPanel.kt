package com.openminis.desktop.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * The right-hand dock (decision #2 of `docs/DESKTOP-SHELL.md`).
 *
 * A **sibling column of the window**, not an overlay: `Main.kt` lays out
 * `[ AppNavigation | DockPanel ]` in one `Row`, so the chat reflows narrower
 * instead of being covered, and the console/page keeps running while the user
 * keeps chatting.
 *
 * Interaction model:
 *  - closed by default; opened by anything that used to pop a modal
 *    (`DockController.openTerminal/openBrowser/openPreview/openFiles`) or by the
 *    collapsed strip's icons;
 *  - the Material3 tab row (终端 / 浏览器 / 文件) switches contents; clicking the
 *    active tab's own icon in the strip, or the ✕, closes the panel;
 *  - the left edge is a 6 dp drag handle: width is a fraction of the window
 *    (22 %–68 %, default 42 %), remembered across launches in
 *    `%LOCALAPPDATA%\Minis\config\dock.txt`;
 *  - the chevron collapses the panel to a 46 dp icon strip (contents stay
 *    mounted nowhere: the strip does not compose the tab bodies, but the shell
 *    process, the browser tabs and the pages they host live in their own
 *    objects, so nothing is lost).
 */
@Composable
fun DockPanel(containerWidth: Dp, modifier: Modifier = Modifier) {
    val state by DockController.state.collectAsState()
    if (!state.visible) {
        // The chat shell's pane decision must see the full window again.
        SideEffect { DockController.setOccupiedWidth(0) }
        return
    }

    val minSide = minOf(320.dp, containerWidth * 0.5f)
    val maxSide = (containerWidth * DockController.MAX_WIDTH_FRACTION).coerceAtLeast(minSide)
    val expandedWidth = (containerWidth * state.widthFraction).coerceIn(minSide, maxSide)
    val panelWidth = if (state.collapsed) DockController.COLLAPSED_WIDTH_DP.dp else expandedWidth
    // The grab bar is only drawn when the body is; the chat must not look at it twice.
    val handleWidth = if (state.collapsed) 0.dp else HANDLE_WIDTH_DP

    // Publish what the dock really takes (handle included) so
    // `currentWindowAdaptiveInfo()` can subtract it: the chat splits its panes on
    // the *content* width, not on the whole window. SideEffect keeps the write out
    // of the composition pass, and the setter de-duplicates.
    SideEffect {
        DockController.setOccupiedWidth((panelWidth + handleWidth).value.roundToInt())
    }

    Row(modifier = modifier.fillMaxHeight()) {
        if (!state.collapsed) {
            DockResizeHandle(containerWidth = containerWidth)
        }
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .width(panelWidth)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .fillMaxWidth(),
        ) {
            if (state.collapsed) {
                DockStrip()
            } else {
                DockHeader()
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    when (state.tab) {
                        DockTab.TERMINAL -> DockTerminalTab()
                        DockTab.BROWSER -> DockBrowserTab()
                        DockTab.FILES -> DockFilesTab()
                    }
                }
            }
        }
    }
}

private val HANDLE_WIDTH_DP = 6.dp

/** 6 dp grab bar on the dock's left edge. Dragging left widens the dock. */
@Composable
private fun DockResizeHandle(containerWidth: Dp) {
    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(HANDLE_WIDTH_DP)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = { DockController.persistWidth() },
                    onDragCancel = { DockController.persistWidth() },
                ) { change, drag ->
                    change.consume()
                    val windowPx = with(density) { containerWidth.toPx() }.coerceAtLeast(1f)
                    // Dragging the handle left (negative dx) makes the dock wider.
                    DockController.setWidthFraction(DockController.state.value.widthFraction - drag.x / windowPx)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .width(2.dp)
                .height(48.dp)
                .background(MaterialTheme.colorScheme.outlineVariant),
        )
    }
}

@Composable
private fun DockHeader() {
    val state by DockController.state.collectAsState()
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TabRow(
            selectedTabIndex = state.tab.ordinal,
            modifier = Modifier.weight(1f),
        ) {
            DockTab.entries.forEach { tab ->
                Tab(
                    selected = state.tab == tab,
                    onClick = { DockController.open(tab) },
                    text = { Text(tab.label, style = MaterialTheme.typography.labelMedium) },
                    icon = { Icon(dockIcon(tab), contentDescription = null, modifier = Modifier.size(18.dp)) },
                )
            }
        }
        IconButton(onClick = { DockController.toggleCollapsed() }) {
            Icon(Icons.Outlined.ChevronRight, contentDescription = "收起面板")
        }
        IconButton(onClick = { DockController.close() }) {
            Icon(Icons.Outlined.Close, contentDescription = "关闭面板")
        }
    }
}

/** Collapsed state: one icon per tab, plus expand. */
@Composable
private fun DockStrip() {
    val state by DockController.state.collectAsState()
    Column(
        modifier = Modifier.fillMaxHeight().fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        IconButton(onClick = { DockController.toggleCollapsed() }) {
            Icon(Icons.Outlined.ChevronLeft, contentDescription = "展开面板")
        }
        DockController.visibleTabs.forEach { tab ->
            IconButton(onClick = { DockController.open(tab) }) {
                Icon(
                    dockIcon(tab),
                    contentDescription = tab.label,
                    tint = if (state.tab == tab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        IconButton(onClick = { DockController.close() }) {
            Icon(Icons.Outlined.Close, contentDescription = "关闭面板")
        }
    }
}

private fun dockIcon(tab: DockTab): ImageVector = when (tab) {
    DockTab.TERMINAL -> Icons.Outlined.Terminal
    DockTab.BROWSER -> Icons.Outlined.Language
    DockTab.FILES -> Icons.Outlined.Folder
}
