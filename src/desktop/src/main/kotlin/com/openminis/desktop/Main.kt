package com.openminis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.openminis.app.MinisApp
import com.openminis.app.logging.AppLogger
import com.openminis.app.ui.navigation.AppNavigation
import com.openminis.app.ui.theme.MinisTheme
import com.openminis.desktop.web.CefBrowserEngine
import com.openminis.desktop.platform.ComputerUse
import com.openminis.desktop.dock.DockPanel
import com.openminis.desktop.platform.FilePickers

/**
 * The Windows app: the upstream navigation graph, rendered by Compose
 * Multiplatform. Every screen is upstream's own code — this file only opens
 * the window and hands the app-level repositories to the graph.
 *
 * The window body is `[ AppNavigation | dock ]` in one `Row` (decision #2 of
 * `docs/DESKTOP-SHELL.md`): the right-hand dock for 终端 / 浏览器 / 文件 is a
 * sibling of the chat, so opening the console reflows the chat instead of
 * covering it. `DockPanel` collapses to a 46 dp icon strip and remembers its
 * width, so the split is the user's to set and it survives a restart.
 */
fun main() {
    // Upstream picks files through SAF; on the desktop this installs the
    // native Windows dialogs behind that contract.
    FilePickers.install()
    // browser_use: every action is answered by the bundled Chromium. Installing
    // the engine is cheap and side-effect free — Chromium itself starts lazily,
    // and if it cannot start the engine answers a readable error per action
    // instead of the app failing to launch.
    CefBrowserEngine.install()
    // Native computer-use helper (screenshot / mouse / keyboard / UIA) plus the
    // skill that teaches the agent how to drive it. Installed next to the data
    // directory and added to every shell command's PATH.
    ComputerUse.install(com.openminis.app.BuildConfig.VERSION_NAME)
    runApp()
}

private fun runApp() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Minis",
        state = rememberWindowState(size = DpSize(1180.dp, 820.dp)),
    ) {
        MinisTheme(darkTheme = true) {
            // Settings > About's "Check for updates automatically" switch and
            // the update badge. Upstream hooks the process lifecycle from
            // Application.onCreate; the desktop has one window for the life of
            // the process, and the observer is registered from the composition
            // so it lands on the same (main) dispatcher the lifecycle runtime
            // expects. The check itself is throttled by UpdatePolicy — at most
            // one request per 24 h (stable) / 6 h (beta) per launch surface —
            // and a failure here only means no automatic check, never a broken
            // startup.
            LaunchedEffect(Unit) {
                runCatching { com.openminis.app.data.UpdateAutoChecker.install(MinisApp) }
                    .onFailure { AppLogger.warning("Desktop", "auto update check not installed: ${it.message}") }
            }
            DesktopShell()
        }
    }
}

/**
 * The shell: upstream's navigation graph and the dock, side by side.
 *
 * `BoxWithConstraints` is what the dock's drag handle needs — the width is a
 * fraction of the window, so the same 42 % works on a 1280×800 laptop and on a
 * 2560×1440 monitor.
 */
@Composable
private fun DesktopShell() {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val windowWidth = maxWidth
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                AppNavigation(
                    chatRepository = MinisApp.chatRepository,
                    providerRepository = MinisApp.providerRepository,
                    skillRepository = MinisApp.skillRepository,
                    mcpRepository = MinisApp.mcpRepository,
                    memoryRepository = MinisApp.memoryRepository,
                )
            }
            DockPanel(containerWidth = windowWidth)
        }
    }
}
