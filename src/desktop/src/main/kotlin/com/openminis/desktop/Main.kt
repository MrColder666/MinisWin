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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import com.openminis.app.BuildConfig
import com.openminis.app.MinisApp
import com.openminis.app.i18n.Strings
import com.openminis.app.logging.AppLogger
import com.openminis.app.ui.navigation.AppNavigation
import com.openminis.app.ui.navigation.Routes
import com.openminis.desktop.ui.DesktopTheme
import com.openminis.desktop.ui.LocalDesktopPalette
import com.openminis.desktop.dock.DockController
import com.openminis.desktop.dock.DockPanel
import com.openminis.desktop.platform.AppContext
import com.openminis.desktop.platform.AppIcon
import com.openminis.desktop.platform.AppPaths
import com.openminis.desktop.platform.DesktopAppearance
import com.openminis.desktop.platform.ComputerUse
import com.openminis.desktop.platform.FilePickers
import com.openminis.desktop.system.CrashHandler
import com.openminis.desktop.system.DesktopSettingsScreen
import com.openminis.desktop.system.DesktopSettingsWindow
import com.openminis.desktop.system.NotificationBanner
import com.openminis.desktop.system.Shutdown
import com.openminis.desktop.system.SystemIntegration
import com.openminis.desktop.system.WindowController
import com.openminis.desktop.system.WindowGeometryStore
import com.openminis.desktop.web.CefBrowserEngine
import kotlinx.coroutines.flow.collectLatest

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
    // ---------------------------------------------------------------- 0. crash
    // Nothing below this line may fail invisibly. v0.8.2 installed no handler
    // at all, so a startup exception on a real Windows machine left nothing
    // behind: no window, no log, no message (the "打不开 / 没反应" report).
    // Installed *first*, before any code that could throw.
    CrashHandler.install()

    // ------------------------------------------------------- 0b. UI thread id
    // `android.os.Looper.isCurrentThread` used to freeze to whichever thread
    // first *touched* the main looper — on the desktop that is usually a worker
    // (the first tool call), so every "are we on the UI thread?" question was
    // answered about the wrong thread (audit C P2-19). The AWT event dispatch
    // thread is this app's UI thread; register it explicitly, before any
    // upstream code can post from a background thread.
    runCatching {
        javax.swing.SwingUtilities.invokeLater { android.os.Looper.registerUiThread() }
    }.onFailure { AppLogger.warning("Desktop", "could not register the UI thread: ${it.message}") }

    // -------------------------------------------------------------- 1. storage
    // Before anything touches %LOCALAPPDATA%: probe every root directory, and if
    // one is not writable ask the user (改用 %TEMP%\Minis / 退出) instead of
    // continuing into a launch that will die on its first preference write.
    if (!ensureDataDirectory()) {
        AppLogger.warning("Desktop", "startup stopped: the data directory is not writable")
        return
    }

    // -------------------------------------------------------------- 2. logging
    // Prime + initialise AppLogger now that AppPaths is known, and switch file
    // logging ON by default: the user who cannot get far enough to open
    // Settings is exactly the one who needs the log.
    startLogging()

    // ------------------------------------------------------------- 3. shutdown
    // Every exit path converges on Shutdown.run() (see item 3): the JVM hook
    // covers Ctrl-C, Task Manager's End Task and any System.exit we miss.
    Shutdown.installHook()

    try {
        AppLogger.info("Desktop", "Minis ${BuildConfig.VERSION_NAME} starting: root=${AppPaths.describe()}")

        // System shell: settings, AUMID file, single instance, launch
        // arguments, notification sources. A `false` return means a Minis is
        // already running and this process handed its arguments over *and had
        // them acknowledged* (a toast click, a second Start-Menu launch).
        if (!SystemIntegration.install(args)) {
            AppLogger.info("Desktop", "arguments forwarded to the running instance; exiting")
            Shutdown.run(reason = "forwarded")
            return
        }

        // Settings → Appearance is the app's own preference file; read it before
        // the first frame and follow it afterwards (MinisTheme below is driven by
        // it). Since v0.8.3 this only reads local files: the Windows dark-mode
        // query it used to run inline (`reg.exe`, 1.5 s timeout) now happens in
        // the background, so a locked-down machine cannot add seconds in front of
        // the first frame.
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
        // skill that teaches the agent how to drive it. Writes three small files
        // next to the data directory; a failure costs the helper, never the launch.
        runCatching { ComputerUse.install(BuildConfig.VERSION_NAME) }
            .onFailure {
                CrashHandler.record(it, origin = "bootstrap[ComputerUse.install]", fatal = false)
            }

        // Touch the app object once here, deliberately: its init() is where the
        // persisted offload permissions are loaded and where the scheduled tasks are
        // re-armed (Android does both in Application.onCreate). Waiting for the first
        // screen to reach MinisApp would leave alarms unarmed if the user only ever
        // sits on the window that fails to compose.
        runCatching { MinisApp.subsystemsReady() }
            .onFailure { AppLogger.error("Desktop", "app init failed: ${it.message}") }

        runApp()
    } catch (t: Throwable) {
        // Either the bootstrap threw, or the Compose application block did.
        // Log it, show "Minis 启动失败" + the crash log path, exit cleanly.
        CrashHandler.fatalStartup(t, phase = "startup")
    }
}

/**
 * Item 5 of the stability batch: the data directory is probed **before** any
 * other code writes into it.
 *
 * `%LOCALAPPDATA%` can exist and still reject writes — a roaming profile on a
 * read-only share, a redirected folder, an antivirus lock, a full disk. v0.8.2
 * swallowed every `mkdirs()` failure and died later, inside the composition,
 * with nothing on screen. Here the user is told which exact path failed and is
 * offered the two options that actually work: run from `%TEMP%\Minis` this time,
 * or quit.
 *
 * ### v0.9.0 (P1-5): an abort leaves a record, and a machine with no screen still starts
 * v0.8.7 called [askChoice] unconditionally. Its "could not show a dialog" path
 * returns the **last** option — 退出 — so on a headless host or a disconnected
 * RDP session a totally writable-profile failure ended the launch with *nothing*:
 * no dialog, no log (returning here happens before `startLogging()`), no crash
 * record. A silent exit is the exact failure this whole batch exists to remove,
 * so:
 *
 *  - every `return false` below writes a `startup[dataDir]` record first
 *    (`fatal = false`: the process is leaving on purpose, not crashing);
 *  - when there is no interactive desktop to ask, the `%TEMP%\Minis` fallback is
 *    taken **by default** and startup continues — a worsened-in-place profile
 *    should not turn into "Minis does not open".
 *
 * @return true to continue starting (possibly from the fallback root).
 */
private fun ensureDataDirectory(): Boolean {
    val probes = runCatching { AppPaths.ensureWritable() }.getOrElse { emptyList() }
    val failed = probes.filter { !it.ok }
    if (failed.isEmpty()) return true

    val details = failed.joinToString("\n") { probe ->
        "${probe.dir}\n    ${probe.error ?: "不可写"}"
    }
    val interactive = hasInteractiveDesktop()
    val choice = if (interactive) {
        askChoice(
            title = "Minis 无法写入数据目录",
            message = buildString {
                append("Minis 需要在这些目录里读写文件，但写入失败：\n\n")
                append(details)
                append("\n\n如果只是本次临时使用，可以改用 %TEMP%\\Minis 启动（设置和对话历史会留在临时目录）。")
            },
            options = arrayOf("改用 %TEMP%\\Minis 启动", "退出"),
        )
    } else {
        // Nobody to ask (headless / disconnected session / service start).
        System.err.println("Minis: 数据目录不可写，且没有可交互的桌面；自动改用 %TEMP%\\Minis。\n$details")
        0
    }
    if (choice != 0) {
        // Never continue silently into a data directory we know is unusable —
        // and never leave without a record either.
        recordDataDirAbort(
            failed = failed,
            decision = "退出（用户在提示框里选择，或无交互桌面时的默认值不可用）",
            detail = details,
        )
        return false
    }
    val retried = runCatching { AppPaths.adoptFallbackRoot() }.getOrElse { emptyList() }
    val stillFailing = retried.filter { !it.ok }
    if (stillFailing.isNotEmpty()) {
        val why = stillFailing.joinToString("\n") { "${it.dir} — ${it.error ?: "不可写"}" }
        if (interactive) {
            askChoice(
                title = "Minis 无法启动",
                message = "临时目录也无法写入：\n\n$why\n\n请检查磁盘空间或安全软件设置后再试。",
                options = arrayOf("退出"),
            )
        }
        recordDataDirAbort(failed = stillFailing, decision = "退出（临时目录同样不可写）", detail = why)
        return false
    }
    return true
}

/**
 * Writes the `startup[dataDir]` record for an abort. `fatal = false` on purpose:
 * this is a decision, not a crash — but it must be *visible*, which is what
 * v0.8.7 got wrong (it returned before the logger existed, leaving no trace).
 */
private fun recordDataDirAbort(failed: List<AppPaths.Probe>, decision: String, detail: String) {
    val error = java.io.IOException(
        "数据目录不可写：" + failed.joinToString("; ") { "${it.dir} — ${it.error ?: "不可写"}" },
    )
    runCatching {
        CrashHandler.record(
            error,
            origin = "startup[dataDir]",
            detail = "$decision\n$detail",
            fatal = false,
        )
    }.onFailure {
        // The crash file lives in the very root that failed: stderr is the floor.
        System.err.println("Minis: startup aborted ($decision); crash record could not be written: ${it.message}")
    }
    runCatching { System.err.println("Minis: startup aborted — $decision") }
}

/**
 * Is there a desktop a dialog could actually appear on? `false` for a headless
 * JVM (a service, a CI runner), for a window station with no screen device, and
 * for a session whose graphics are gone (a disconnected RDP session).
 */
private fun hasInteractiveDesktop(): Boolean {
    if (java.awt.GraphicsEnvironment.isHeadless()) return false
    return runCatching {
        val ge = java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
        ge.screenDevices.isNotEmpty() && ge.defaultScreenDevice != null &&
            java.awt.Toolkit.getDefaultToolkit().screenSize.width > 0
    }.getOrDefault(false)
}

/**
 * Initialises the upstream logger and turns file logging on.
 *
 * Desktop policy (v0.8.3): **on by default**. The setting still exists in
 * upstream's 设置 → 日志, but a fresh install must not require it — the app that
 * cannot open its settings window is precisely the one whose log is needed.
 */
private fun startLogging() {
    runCatching {
        // BEFORE AppLogger swaps System.out for its capture stream: remember the
        // real stdout so `android.util.Log` never writes through the capture
        // stream (that pair of locks deadlocks — see Log.rawOut).
        android.util.Log.rawOut = System.out
        AppLogger.primeContext(AppContext)
        AppLogger.init(AppContext)
        if (!AppLogger.isEnabled(AppContext)) AppLogger.setEnabled(AppContext, true)
        // Banner only now: the data directory has already been probed, so the
        // file is written where the crash records will really land.
        CrashHandler.armed(source = "v${BuildConfig.VERSION_NAME}")
        AppLogger.info(
            "Desktop",
            "logging ready (dir=${AppPaths.logs}) crash log=${CrashHandler.describe()}",
        )
    }.onFailure {
        // A failed logger must not stop the app; the crash log still works.
        System.err.println("Minis: AppLogger init failed: ${it.message}")
        CrashHandler.record(it, origin = "bootstrap[AppLogger.init]", fatal = false)
    }
}

/**
 * A pure-Swing multiple-choice box, safe to call from `main()` (i.e. not on the
 * EDT) before Compose exists. The last option is the default, which is always
 * the conservative one ("退出").
 */
private fun askChoice(title: String, message: String, options: Array<String>): Int {
    var choice = options.size - 1
    runCatching {
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            choice = showChoice(title, message, options)
        } else {
            javax.swing.SwingUtilities.invokeAndWait {
                choice = showChoice(title, message, options)
            }
        }
    }.onFailure {
        System.err.println("Minis: $title — could not show a dialog (${it.message}): $message")
    }
    return choice
}

private fun showChoice(title: String, message: String, options: Array<String>): Int =
    try {
        javax.swing.JOptionPane.showOptionDialog(
            null,
            message,
            title,
            javax.swing.JOptionPane.DEFAULT_OPTION,
            javax.swing.JOptionPane.ERROR_MESSAGE,
            null,
            options,
            options.last(),
        )
    } catch (t: Throwable) {
        System.err.println("Minis: $title — $message")
        options.size - 1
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
    // Settings → Appearance → Language (audit A P2-20). This used to wrap the
    // shell in `key(languageTag, languageRevision)`, which disposed the whole
    // `NavHost` on every language change — and with it the `viewModel` whose
    // `viewModelScope` was streaming the reply being written, so switching
    // language cancelled an answer mid-sentence and dropped its partial text.
    //
    // Nothing needs that remount: `stringResource` (and `pluralStringResource`)
    // read `Strings.revision` themselves, so every composable that renders a
    // label recomposes on its own. Reading the revision here too keeps *this*
    // level in sync (the window title, the tray menu) and gives one log line per
    // switch — without recreating the navigation graph.
    val languageRevision = Strings.revision
    LaunchedEffect(languageRevision) {
        AppLogger.info(
            "Desktop",
            "language -> ${Strings.activeTag} (revision $languageRevision): labels re-resolve, the shell stays mounted",
        )
    }
    // Window geometry (audit A P2-12): restored from
    // `%LOCALAPPDATA%\Minis\config\desktop.json` and clamped to this screen, so a
    // 1366×768 @150 % laptop cannot open a window taller than the desktop.
    val geometry = remember { WindowGeometryStore.restore(DEFAULT_WINDOW_SIZE) }
    val windowState = rememberWindowState(
        size = geometry.size,
        position = geometry.position ?: WindowPosition.PlatformDefault,
        placement = WindowGeometryStore.placement(geometry.maximized),
    )
    // Persist size/position/maximised. `collectLatest` restarts the delay on
    // every change, so a drag writes once when it settles instead of once per
    // frame; nothing here runs on the UI thread (the write is a few hundred
    // bytes into the config directory).
    LaunchedEffect(windowState) {
        snapshotFlow {
            Triple(windowState.size, windowState.position, windowState.placement)
        }.collectLatest { (size, position, placement) ->
            kotlinx.coroutines.delay(600)
            WindowGeometryStore.save(size, position, placement == WindowPlacement.Maximized)
        }
    }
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
        state = windowState,
    ) {
        // The frame exists only inside this scope: hand it to the shell once,
        // which installs the tray icon, the focus tracking decision #7 needs
        // and the exit action behind the tray's 退出.
        //
        // v0.8.3: both calls are wrapped, and onWindowReady runs in a `finally`.
        // A throwing `attach` (no tray, no Toolkit) used to abort the effect, so
        // the launch tokens of the click that started the app were never
        // flushed — the app opened on the wrong screen with no explanation.
        LaunchedEffect(window) {
            try {
                runCatching { WindowController.attach(window, exit) }
                    .onFailure {
                        AppLogger.error("Desktop", "window attach failed: ${it::class.simpleName}: ${it.message}")
                        CrashHandler.record(it, origin = "ui[WindowController.attach]", fatal = false)
                    }
            } finally {
                // v0.9.0: the window exists, so a UI-thread exception is no
                // longer "the app never started" — CrashHandler switches to
                // record-and-survive (with a 3-in-60 s escalation) from here on.
                runCatching { CrashHandler.markLive(source = "window-attached") }
                runCatching { SystemIntegration.onWindowReady() }
                    .onFailure {
                        AppLogger.warning("Desktop", "onWindowReady failed: ${it.message}")
                        CrashHandler.record(it, origin = "ui[SystemIntegration.onWindowReady]", fatal = false)
                    }
            }
            // A real-machine nicety: coming back to the window is the moment the
            // user expects the system theme to have been re-read.
            runCatching {
                window.addWindowFocusListener(object : java.awt.event.WindowFocusListener {
                    override fun windowGainedFocus(e: java.awt.event.WindowEvent?) {
                        DesktopAppearance.refreshSystemTheme()
                    }

                    override fun windowLostFocus(e: java.awt.event.WindowEvent?) = Unit
                })
            }.onFailure { AppLogger.warning("Desktop", "focus listener not installed: ${it.message}") }
        }
        DesktopTheme(darkTheme = darkTheme, fontScale = fontScale) {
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

            // The shell is **not** keyed on the language any more (audit A
            // P2-20): a remount disposed the NavHost and cancelled whatever
            // `viewModelScope` coroutine was streaming, so a language switch
            // truncated the reply in flight. `stringResource` subscribes to
            // `Strings.revision` on its own, which is all a label needs.
            // P2-4: the dock's occupied width is a *property of this window*, so
            // it is provided here instead of being read as a process global
            // inside Adaptive.kt — the 桌面设置 window used to subtract it too.
            val dockWidthDp by DockController.occupiedWidthDp.collectAsState()
            // Repaint without resizing (v0.9.2, defect 1). `WindowController`
            // cannot reach into the Compose tree, and the old way of forcing a
            // repaint — resize the frame by 1 px — is what un-maximised the
            // window and dropped it onto an off-screen rectangle. Reading this
            // token inside `drawWithContent` gives the same effect with no AWT
            // geometry involved: a bump recomposes *this* Box (not the NavHost
            // below it), the draw modifier is re-created and the whole subtree is
            // redrawn and re-rasterised.
            val redrawToken by WindowController.redrawToken.collectAsState()
            Box(
                Modifier
                    .fillMaxSize()
                    // The window canvas, one step below the panes: this is the
                    // line the native title bar sits on, and the reason the app
                    // no longer looks like a black rectangle (DesktopTheme).
                    .background(LocalDesktopPalette.current.windowBg)
                    .drawWithContent {
                        if (redrawToken < 0) return@drawWithContent
                        drawContent()
                    },
            ) {
                androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.material3.adaptive.LocalDockOccupiedWidthDp provides dockWidthDp,
                ) {
                    DesktopShell(navController)
                }
                NotificationBanner(Modifier.align(Alignment.TopCenter))
            }
        }
    }

    // 桌面设置: the desktop's own settings surface (decision #3's close
    // behaviour, #4 autostart, #6–#8 notifications). A second Compose `Window`
    // must be declared inside this `application` block — that is the only way
    // Compose Desktop allows a second top-level window.
    if (settingsVisible) {
        // Clamped like the main window: on a 1366×768 @150 % screen the usable
        // desktop is 910×512 dp, so a fixed 780 dp height put this window's
        // bottom row (确定 / 测试通知) off-screen with no way to reach it
        // (audit A P2-12).
        val settingsSize = remember { WindowGeometryStore.clampSize(SETTINGS_WINDOW_SIZE) }
        Window(
            onCloseRequest = { DesktopSettingsWindow.close() },
            title = "桌面设置 · Minis",
            icon = windowIcon,
            state = rememberWindowState(size = settingsSize),
        ) {
            DesktopTheme(darkTheme = darkTheme, fontScale = fontScale) {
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

/** A sane start when nothing was saved yet; the screen clamp shrinks it. */
private val DEFAULT_WINDOW_SIZE = DpSize(1180.dp, 820.dp)

/** 桌面设置 opens this big, clamped to the screen (see WindowGeometryStore). */
private val SETTINGS_WINDOW_SIZE = DpSize(580.dp, 780.dp)
