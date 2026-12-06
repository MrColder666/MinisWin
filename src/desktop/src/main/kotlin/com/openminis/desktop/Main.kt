package com.openminis.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.openminis.app.MinisApp
import com.openminis.app.i18n.Strings
import com.openminis.app.logging.AppLogger
import com.openminis.app.ui.navigation.AppNavigation
import com.openminis.app.ui.navigation.Routes
import com.openminis.app.ui.theme.MinisTheme
import com.openminis.desktop.dock.DockPanel
import com.openminis.desktop.platform.AppContext
import com.openminis.desktop.platform.AppIcon
import com.openminis.desktop.platform.DesktopAppearance
import com.openminis.desktop.platform.ComputerUse
import com.openminis.desktop.platform.FilePickers
import com.openminis.desktop.system.DesktopSettingsScreen
import com.openminis.desktop.system.DesktopSettingsWindow
import com.openminis.desktop.system.NotificationBanner
import com.openminis.desktop.system.SystemIntegration
import com.openminis.desktop.system.WindowController
import com.openminis.desktop.web.CefBrowserEngine

/**
 * The Windows app: the upstream navigation graph, rendered by Compose
 * Multiplatform. Every screen is upstream's own code — this file only opens
 * the windows and hands the app-level repositories to the graph.
 *
 * Since v0.8.0 it is also the shell of `docs/DESKTOP-SHELL.md`: a resident tray
 * icon (decision #3/#9), a close button that hides instead of exiting, WinRT
 * toasts that land back in the right conversation (#6/#7/#8) and the desktop's
 * own settings window (#4 lives there) — all of it in
 * `com.openminis.desktop.system`, installed by [SystemIntegration.install]
 * before the first frame.
 *
 * **The window keeps its native decorations** (decision #1): no `undecorated`,
 * no custom title bar. What the tray adds is behaviour, not chrome.
 *
 * The window body is `[ AppNavigation | dock ]` in one `Row` (decision #2 of
 * `docs/DESKTOP-SHELL.md`): the right-hand dock for 终端 / 浏览器 / 文件 is a
 * sibling of the chat, so opening the console reflows the chat instead of
 * covering it. `DockPanel` collapses to a 46 dp icon strip and remembers its
 * width, so the split is the user's to set and it survives a restart.
 */
fun main(args: Array<String>) {
    // System shell first: settings, AUMID file, single instance, launch
    // arguments, notification sources. A `false` return means a Minis is
    // already running and this process just handed its arguments over (a toast
    // click, a second Start-Menu launch) — nothing else to start.
    if (!SystemIntegration.install(args)) return

    // Settings → Appearance is the app's own preference file; read it before the
    // first frame and follow it afterwards (MinisTheme below is driven by it).
    DesktopAppearance.install(AppContext)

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
    val exit: () -> Unit = { exitApplication() }
    val settingsVisible by DesktopSettingsWindow.visible.collectAsState()
    // The window/taskbar icon. Without it Compose Desktop falls back to the
    // default Kotlin logo; `AppIcon` loads the same PNG jpackage puts into the
    // .exe, so the title bar, Alt-Tab, the taskbar and the file icon agree.
    // Compose's `Window(icon = …)` takes a Painter, so the ImageBitmap is
    // wrapped once and remembered instead of per recomposition.
    val windowIcon = remember { AppIcon.load()?.let { BitmapPainter(it) } }

    // Settings → Appearance, lifted to the top. These are Compose states: the
    // preference listener in DesktopAppearance bumps them and both windows
    // recompose, so a theme/font/language change is visible immediately instead
    // of after a restart (v0.8.1 hardcoded dark and ignored all three).
    val darkTheme by DesktopAppearance.darkTheme
    val fontScale by DesktopAppearance.fontScale
    // Reading the language revision here also remounts the shell below when the
    // language changes: every `stringResource` subscribes on its own, and this
    // key covers the labels a screen captured in `remember { }` before the change.
    val languageTag = Strings.activeTag
    val languageRevision = Strings.revision
    LaunchedEffect(Unit) {
        // Theme = "System": Windows can switch at sunset (or on a schedule), and
        // nothing notifies a non-Activity process. Poll while the app runs; the
        // query itself is coalesced and runs off the UI thread.
        while (true) {
            DesktopAppearance.refreshSystemTheme()
            kotlinx.coroutines.delay(30_000)
        }
    }

    Window(
        // Decision #3: hide to the tray by default, really exit when the user
        // turned that off (or when there is no tray to hide into).
        onCloseRequest = { WindowController.onCloseRequested() },
        title = "Minis",
        icon = windowIcon,
        state = rememberWindowState(size = DpSize(1180.dp, 820.dp)),
    ) {
        // The frame exists only inside this scope: hand it to the shell once,
        // which installs the tray icon, the focus tracking decision #7 needs
        // and the exit action behind the tray's 退出.
        LaunchedEffect(window) {
            WindowController.attach(window, exit)
            SystemIntegration.onWindowReady()
            // A real-machine nicety: coming back to the window is the moment the
            // user expects the system theme to have been re-read.
            window.addWindowFocusListener(object : java.awt.event.WindowFocusListener {
                override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                    DesktopAppearance.refreshSystemTheme()
                }

                override fun windowLostFocus(e: java.awt.event.WindowEvent?) = Unit
            })
        }
        MinisTheme(darkTheme = darkTheme, fontScale = fontScale) {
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

            // Tray menu / toast click / second launch → one place. The route
            // strings are the app's own (`Routes.chat(id)`), so a notification
            // lands exactly where tapping the session in the list would.
            val navController = rememberNavController()
            val navRequest by WindowController.navRequest.collectAsState()
            LaunchedEffect(navRequest?.seq) {
                val request = navRequest ?: return@LaunchedEffect
                runCatching {
                    navController.navigate(request.route) {
                        popUpTo(Routes.SESSION_LIST) { inclusive = false }
                        launchSingleTop = true
                    }
                }.onFailure {
                    AppLogger.warning("Desktop", "navigate(${request.route}) failed: ${it.message}")
                }
                WindowController.consumeNavRequest(request.seq)
            }

            // Re-keyed on the language: a change remounts the shell once, so
            // even a label a screen captured in `remember { }` comes back in the
            // new language. The NavHost keeps its own controller, so the visible
            // screen stays the one the user was on.
            key(languageTag, languageRevision) {
                Box(Modifier.fillMaxSize()) {
                    DesktopShell(navController)
                    NotificationBanner(Modifier.align(Alignment.TopCenter))
                }
            }
        }
    }

    // 桌面设置: the desktop's own settings surface (decision #3's close
    // behaviour, #4 autostart, #6–#8 notifications). A second Compose `Window`
    // must be declared inside this `application` block — that is the only way
    // Compose Desktop allows a second top-level window.
    if (settingsVisible) {
        Window(
            onCloseRequest = { DesktopSettingsWindow.close() },
            title = "桌面设置 · Minis",
            icon = windowIcon,
            state = rememberWindowState(size = DpSize(580.dp, 780.dp)),
        ) {
            MinisTheme(darkTheme = darkTheme, fontScale = fontScale) {
                DesktopSettingsScreen()
            }
        }
    }
}

/**
 * The shell: upstream's navigation graph and the dock, side by side.
 *
 * `BoxWithConstraints` is what the dock's drag handle needs — the width is a
 * fraction of the window, so the same 42 % works on a 1280×800 laptop and on a
 * 2560×1440 monitor.
 *
 * [navController] is owned here (not by `AppNavigation`'s default argument) so
 * the tray and the notifier can navigate: they only publish a route into
 * [WindowController], and this controller applies it.
 */
@Composable
private fun DesktopShell(navController: NavHostController) {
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
                    navController = navController,
                )
            }
            DockPanel(containerWidth = windowWidth)
        }
    }
}
