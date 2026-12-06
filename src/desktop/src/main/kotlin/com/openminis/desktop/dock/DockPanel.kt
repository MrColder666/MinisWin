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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
            // Keyed on what the gesture reads (audit B): `pointerInput(Unit)` froze
            // the *first* containerWidth and density into the drag block, so after
            // a window resize (or a DPI change) every drag moved the handle by the
            // old scale and the dock jumped. Re-keying restarts the gesture when
            // either value changes — which is exactly when its arithmetic became
            // stale.
            .pointerInput(containerWidth, density) {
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
            DockController.visibleTabs.forEach { tab ->
                val pending = tab in state.pendingTabs
                Tab(
                    selected = state.tab == tab,
                    onClick = { DockController.open(tab) },
                    // The badge exists here too: a request parked behind the tab
                    // the user is working in is marked on the tab row while the
                    // panel is open, and on the strip icon while it is collapsed.
                    text = {
                        Text(
                            text = if (pending) "${tab.label} •" else tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (pending) MaterialTheme.colorScheme.tertiary else Color.Unspecified,
                        )
                    },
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

/**
 * Collapsed state: one icon per tab, plus expand.
 *
 * Audit B: the strip is 56 dp wide ([DockController.COLLAPSED_WIDTH_DP]) because
 * it was 46 dp while `IconButton` reserves 48 dp — the icons were clipped on both
 * sides, there was no room for a label, and nothing said what an icon did. The
 * strip is clipped to its own bounds so a wide child cannot bleed into the chat,
 * and every button carries a tooltip with its name.
 *
 * A tab that something requested while the user was elsewhere shows a badge
 * (audit B, item 13) instead of stealing the panel.
 */
@Composable
private fun DockStrip() {
    val state by DockController.state.collectAsState()
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .fillMaxWidth()
            .clipToBounds(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        StripButton(
            icon = Icons.Outlined.ChevronLeft,
            label = "展开面板",
            pending = false,
            onClick = { DockController.toggleCollapsed() },
        )
        DockController.visibleTabs.forEach { tab ->
            StripButton(
                icon = dockIcon(tab),
                label = tab.label,
                active = state.tab == tab && state.visible,
                pending = tab in state.pendingTabs,
                onClick = { DockController.open(tab) },
            )
        }
        StripButton(
            icon = Icons.Outlined.Close,
            label = "关闭面板",
            pending = false,
            onClick = { DockController.close() },
        )
    }
}

/**
 * One strip icon: tooltip with its name, an optional "something is waiting here"
 * badge, and a 40 dp touch target inside the 56 dp strip.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun StripButton(
    icon: ImageVector,
    label: String,
    pending: Boolean,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Box {
        androidx.compose.foundation.TooltipArea(
            tooltip = {
                Surface(
                    color = MaterialTheme.colorScheme.inverseSurface,
                    shape = MaterialTheme.shapes.small,
                    tonalElevation = 2.dp,
                ) {
                    Text(
                        text = if (pending) "$label · 有新的请求" else label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            },
            delayMillis = 500,
        ) {
            IconButton(onClick = onClick) {
                Icon(
                    icon,
                    contentDescription = label,
                    tint = when {
                        active -> MaterialTheme.colorScheme.primary
                        pending -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        if (pending) {
            // The badge itself: a dot at the icon's top-right corner.
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 8.dp, end = 8.dp)
                    .size(8.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape)
                    .background(MaterialTheme.colorScheme.error),
            )
        }
    }
}

private fun dockIcon(tab: DockTab): ImageVector = when (tab) {
    DockTab.TERMINAL -> Icons.Outlined.Terminal
    DockTab.BROWSER -> Icons.Outlined.Language
    DockTab.FILES -> Icons.Outlined.Folder
}
