package com.openminis.desktop.system

import androidx.compose.ui.awt.ComposeWindow
import com.openminis.app.logging.AppLogger
import com.openminis.app.ui.navigation.Routes
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.awt.Frame
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.awt.event.WindowFocusListener
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import javax.swing.SwingUtilities

/**
 * The main window as the shell needs it: hide-to-tray, raise, single-window
 * navigation, and a way for a toast click to land in the right conversation.
 *
 * **Decision #1 is not touched here.** The window keeps its Windows-native
 * decorations — `Main.kt` creates it with `Window(...)` and no `undecorated`,
 * so the title bar, the snap layouts, the DPI behaviour and the accessibility
 * tree are all the operating system's. This object only adds the parts a native
 * frame does not have: a close that hides instead of exits, a tray that can bring
 * it back, and navigation requests from outside the composition.
 *
 * ### Navigation without touching upstream
 * `AppNavigation` (an upstream file, compiled verbatim) accepts a
 * `NavHostController`; `Main.kt` remembers one and passes it here. A tray menu or
 * a toast click therefore becomes a [NavRequest] that `Main.kt`'s
 * `LaunchedEffect` applies with `navigate(route)` — the same route strings the
 * app itself uses (`Routes.chat("<sessionId>")`, `Routes.chat("__new__<uuid>")`).
 * Nothing is faked and no upstream file is edited.
 */
object WindowController {

    private const val TAG = "WindowController"

    /** Where to go next; consumed exactly once by `Main.kt`. */
    data class NavRequest(val route: String, val sessionId: String?, val seq: Long)

    @Volatile
    private var window: ComposeWindow? = null

    @Volatile
    private var exitAction: (() -> Unit)? = null

    /** Guards [exit]: the tray's 退出, the close-to-exit decision and the hook can all race. */
    private val exiting = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var shownCloseHint = false

    private val seq = AtomicLong()

    private val _navRequest = MutableStateFlow<NavRequest?>(null)
    val navRequest: StateFlow<NavRequest?> = _navRequest.asStateFlow()

    val isAttached: Boolean get() = window != null

    /**
     * Called once from the composition (`LaunchedEffect(window)`), i.e. on the
     * EDT with a real frame. Installs the tray icon, the focus tracking that
     * decision #7 depends on, and the close behaviour.
     */
    fun attach(frame: ComposeWindow, exit: () -> Unit) {
        if (window != null) return
        window = frame
        exitAction = exit

        // Native decorations keep the exe's icon; this only matters for a
        // `gradle run`, where there is no exe to take it from.
        runCatching { frame.iconImage = java.awt.Toolkit.getDefaultToolkit().createImage(iconBytes()) }

        frame.addWindowFocusListener(object : WindowFocusListener {
            override fun windowGainedFocus(event: WindowEvent?) = ForegroundState.refresh()
            override fun windowLostFocus(event: WindowEvent?) = ForegroundState.refresh()
        })
        frame.addWindowListener(object : WindowAdapter() {
            override fun windowActivated(event: WindowEvent?) = ForegroundState.refresh()
            override fun windowDeactivated(event: WindowEvent?) = ForegroundState.refresh()
            override fun windowIconified(event: WindowEvent?) = ForegroundState.refresh()
            override fun windowDeiconified(event: WindowEvent?) = ForegroundState.refresh()
            override fun windowOpened(event: WindowEvent?) {
                ForegroundState.refresh()
                // v0.9.2 (defect 1): one check on the frame AWT actually placed,
                // after Compose applied `windowState.position`. It is a no-op for
                // a window that is inside the work area or maximised, and it is
                // what makes "a window dragged off-screen comes back visible"
                // true even when the saved rectangle itself was in range.
                runCatching { WindowGeometryStore.ensureVisible(frame, "window-opened") }
            }
        })

        installRepaintGuards(frame)

        ForegroundState.refresh()
        TrayIcon.ensureInstalled { exit() }
        AppLogger.info(TAG, "window attached; tray=${TrayIcon.statusText()}")
    }

    /**
     * `onCloseRequest` of the window. Decision #3: close means "minimise to the
     * tray" by default, with 桌面设置 able to switch to a real exit.
     *
     * The tray must actually exist for hiding to be safe — hiding with no icon
     * would leave a running process the user cannot reach — so a failed tray
     * install makes this exit.
     */
    fun onCloseRequested() {
        val closeToTray = DesktopSettings.current().closeToTray
        if (closeToTray) {
            hideToTray()
        } else {
            AppLogger.info(TAG, "close requested -> exit (closeToTray=false)")
            exit()
        }
    }

    /**
     * Hide to the tray — but only into a tray icon that is **verified present**.
     *
     * Two defects of the 0.8.5 behaviour are fixed here (audit A P1-9):
     *
     *  1. **The notice went to the wrong channel.** It used
     *     [Notifier.showBanner], an in-app banner — shown to a window that had
     *     just been hidden, so "still running in the tray" was never seen. The
     *     notice now goes through [Notifier.notify], i.e. the system channels in
     *     their documented order: WinRT toast → tray balloon → (in-app banner as
     *     the last resort, which a hidden window still cannot show but which is
     *     at least visible if the window was only minimised).
     *  2. **"Installed" was a stale field.** `TrayIcon.install` runs via
     *     `invokeLater`, and after an Explorer restart AWT's icon list is emptied
     *     while `trayIcon != null` still said "installed" — hiding then left a
     *     running process with no way back. [TrayIcon.ensurePresent] now checks
     *     `SystemTray.getSystemTray().getTrayIcons()` and re-adds the icon.
     *
     * If the icon cannot be restored, the window is **minimised normally** (the
     * taskbar button stays) and the reason is logged and shown, because hiding
     * would be unrecoverable.
     */
    fun hideToTray() {
        val frame = window ?: return
        if (!TrayIcon.ensurePresent()) {
            val why = TrayIcon.statusText()
            AppLogger.warning(TAG, "not hiding: tray icon unavailable ($why) — minimising instead")
            minimise(frame)
            Notifier.showBanner(
                Notifier.Kind.FAILURE,
                "无法最小化到托盘，已改为最小化窗口",
                "$why。托盘图标不可用时不隐藏窗口，否则就没有办法把 Minis 找回来了。",
                null,
            )
            return
        }
        onEdt { runCatching { frame.isVisible = false } }
        if (!shownCloseHint) {
            shownCloseHint = true
            // System channel on purpose: the window is hidden from here on, so an
            // in-app banner would be invisible (that was the 0.8.5 bug).
            Notifier.notify(
                Notifier.Kind.TURN_END,
                "Minis 仍在后台运行",
                "已最小化到托盘（右下角图标）。右键托盘图标可以退出；也可以在 桌面设置 里改成关窗即退出。",
                sessionId = null,
                tag = "close-to-tray",
                force = true,
            )
        }
        AppLogger.info(TAG, "window hidden to tray")
    }

    /**
     * Shutdown-hook path (v0.9.0, P1-4): take the frame off screen **before**
     * Chromium is disposed, without blocking the caller. Never raises: the EDT
     * may already be gone, in which case there is nothing to hide anyway.
     */
    fun hideForShutdown() {
        val frame = window ?: return
        onEdt { runCatching { if (frame.isDisplayable) frame.isVisible = false } }
    }

    /** Minimise without hiding: the taskbar button keeps a way back. */
    private fun minimise(frame: ComposeWindow) {
        onEdt {
            runCatching {
                if (!frame.isDisplayable) return@runCatching
                frame.extendedState = frame.extendedState or Frame.ICONIFIED
            }.onFailure { AppLogger.warning(TAG, "minimise failed: ${it.message}") }
        }
    }

    /** Raise and focus. Safe from any thread; no-op before [attach]. */
    fun show() {
        val frame = window ?: return
        onEdt {
            runCatching {
                if (!frame.isDisplayable) return@runCatching
                frame.isVisible = true
                if ((frame.extendedState and Frame.ICONIFIED) != 0) {
                    frame.extendedState = frame.extendedState and Frame.ICONIFIED.inv()
                }
                frame.toFront()
                frame.requestFocus()
                // Windows will not hand the foreground to a background process
                // through toFront() alone; a momentary always-on-top flip is the
                // documented way to raise without stealing focus permanently.
                frame.isAlwaysOnTop = true
                frame.isAlwaysOnTop = false
            }.onFailure { AppLogger.warning(TAG, "show failed: ${it.message}") }
            // Audit A P2-13: `isVisible = true` on a frame that was hidden to the
            // tray can leave the client area grey/white until the user resizes
            // it — Windows' DWM is asked to show a surface whose Compose scene
            // was never re-rasterised. Force the repaint *after* the frame is on
            // screen (see forceRepaint).
            forceRepaint(frame, reason = "tray-reshow")
        }
        ForegroundState.refresh()
    }

    fun toggle() {
        val frame = window ?: return
        val visibleAndActive = frame.isVisible && frame.isActive
        if (visibleAndActive) hideToTray() else show()
    }

    /**
     * Forces a real repaint of the client area (audit A P2-13).
     *
     * Two situations produce the same symptom — a grey/white window that only
     * comes back after the user resizes it:
     *
     *  - **re-show from the tray.** `isVisible = true` makes the window manager
     *    show the last surface it has; the Compose scene underneath is not
     *    re-rasterised because nothing in the AWT hierarchy was invalidated.
     *  - **a DPI change.** Windows resizes the frame when it crosses a monitor
     *    with a different scale factor; Compose re-lays out from the new density
     *    but the old pixels can survive until the next resize.
     *
     * ## v0.9.2: no `setSize()` anywhere in here (defect 1)
     *
     * v0.9.1 used the classic "1 px jiggle" — `setSize(w + 1, h)` then
     * `setSize(w, h)` — and guarded it with `extendedState and MAXIMIZED_BOTH`.
     * On a real machine that guard was not enough, and the jiggle is what moved
     * the window: a `setSize()` on a frame whose "maximised" state lives in
     * Compose (`WindowPlacement.Maximized`, the state this app restores from
     * `desktop.json`) rather than in AWT's `extendedState` makes AWT apply a
     * *new* user-space size, which un-maximises the window and drops it back onto
     * the floating rectangle it came from. If that rectangle was off-screen — the
     * bug [WindowGeometryStore] now also clamps — the window reappeared shifted
     * left with its first column clipped. Reproduced by the dock: opening and
     * collapsing the dock changes the Compose layout, which resizes nothing, but
     * the settled-resize listener below still called this, and the jiggle did the
     * rest. 45 px is the width of a scrollbar-plus-padding column: exactly what a
     * restored-off-screen rectangle hides.
     *
     * So the repaint is now **geometry-free by construction**:
     *
     *  1. AWT level: `invalidate()/validate()/repaint()` on the frame, its content
     *     pane and the whole component tree (which covers the embedded Chromium);
     *  2. Compose level: [requestComposeRedraw] bumps a token that `Main.kt` reads
     *     inside a `drawWithContent` modifier, so the scene is re-recorded and
     *     re-rasterised. That is the part a size change used to provide.
     *
     * Nothing here reads or writes `size`, `bounds`, `extendedState` or
     * `placement`, so a maximised frame stays maximised and a floating frame stays
     * where the user put it. The only geometry left is a *conditional* call to
     * [WindowGeometryStore.ensureVisible], which is a no-op unless the frame is
     * non-maximised and actually outside the work area.
     */
    internal fun forceRepaint(frame: ComposeWindow? = window, reason: String = "repaint") {
        val target = frame ?: return
        onEdt {
            if (!target.isDisplayable) return@onEdt
            runCatching {
                target.invalidate()
                target.validate()
                target.repaint()
                (target.contentPane as? java.awt.Container)?.let { pane ->
                    pane.invalidate()
                    pane.validate()
                    pane.repaint()
                }
                // A child AWT component (the embedded Chromium) paints itself;
                // repaint it too so it does not stay at the old scale.
                repaintTree(target)
            }.onFailure { AppLogger.warning(TAG, "repaint failed: ${it.message}") }
            // Compose re-records the frame it draws with (see Main.kt).
            requestComposeRedraw()
            // Never touch a maximised frame; the helper refuses those itself, and
            // is a no-op for a frame that is already inside the work area.
            WindowGeometryStore.ensureVisible(target, reason)
        }
    }

    /**
     * The Compose half of [forceRepaint]: `Main.kt` collects this and reads it
     * inside a `drawWithContent` modifier, so a bump re-runs the root draw and
     * the scene is re-rasterised — without a resize, a remount or a new NavHost.
     */
    private val _redrawToken = MutableStateFlow(0)
    val redrawToken: StateFlow<Int> = _redrawToken.asStateFlow()

    private fun requestComposeRedraw() {
        _redrawToken.value = _redrawToken.value + 1
    }

    private fun repaintTree(component: java.awt.Component) {
        component.repaint()
        (component as? java.awt.Container)?.components?.forEach { repaintTree(it) }
    }

    /**
     * Repaints once a resize has settled — a DPI change arrives as one, and the
     * user's own resize can also leave stale pixels. Debounced by 250 ms so a
     * drag does not schedule a repaint per frame.
     *
     * v0.9.2: this no longer re-enters anything. It used to call a repaint that
     * resized the frame by 1 px, which is why it needed a re-entry flag; with the
     * jiggle gone ([forceRepaint] is geometry-free) a settled resize can only
     * cause a repaint, and the only geometry it can touch is
     * `WindowGeometryStore.ensureVisible`, which refuses maximised frames and
     * frames that are already inside the work area.
     */
    private fun installRepaintGuards(frame: ComposeWindow) {
        runCatching {
            frame.addComponentListener(object : java.awt.event.ComponentAdapter() {
                private var timer: javax.swing.Timer? = null
                override fun componentResized(event: java.awt.event.ComponentEvent?) {
                    timer?.stop()
                    val pending = javax.swing.Timer(250) { forceRepaint(frame, reason = "resize-settled") }
                    pending.isRepeats = false
                    timer = pending
                    pending.start()
                }
            })
        }.onFailure { AppLogger.warning(TAG, "repaint guard not installed: ${it.message}") }
    }

    /**
     * Hands keyboard focus back to the Compose tree (audit B, JCEF focus).
     *
     * The embedded Chromium is a real AWT component: once the user clicks inside
     * it, the AWT focus owner is the JCEF canvas. Closing the dock (or switching
     * away from 浏览器) removes that component, but the *focus* stays registered
     * on the now-empty container, so the chat composer needs a second click
     * before it accepts a keystroke. Requesting focus on the window's content
     * pane — the Compose panel itself — puts the keyboard back where the user is
     * looking.
     */
    fun returnFocusToCompose(reason: String) {
        val frame = window ?: return
        onEdt {
            runCatching {
                if (!frame.isDisplayable) return@runCatching
                frame.contentPane?.requestFocusInWindow()
                AppLogger.info(TAG, "focus returned to the shell ($reason)")
            }.onFailure { AppLogger.warning(TAG, "focus return failed: ${it.message}") }
        }
    }

    /** Open an existing conversation (toast click, tray activation). */
    fun openSession(sessionId: String) {
        val id = sessionId.trim()
        if (id.isEmpty()) return
        request(Routes.chat(id), id)
    }

    /** 新会话: the same "fresh draft" route the app's own button uses. */
    fun newSession() {
        request(Routes.chat("__new__${UUID.randomUUID()}"), null)
    }

    fun openSettingsWindow() = DesktopSettingsWindow.open()

    fun consumeNavRequest(requestSeq: Long) {
        val current = _navRequest.value ?: return
        if (current.seq == requestSeq) _navRequest.value = null
    }

    private fun request(route: String, sessionId: String?) {
        AppLogger.info(TAG, "nav request -> $route")
        _navRequest.value = NavRequest(route, sessionId, seq.incrementAndGet())
    }

    fun requestRoute(route: String) = request(route, null)

    /**
     * Real exit: one path for everything.
     *
     * v0.8.2 dropped the tray icon and asked Compose to end — the dock's
     * PowerShell children, the bundled Chromium and the single-instance files
     * outlived the window until the JVM hook noticed. [Shutdown.run] is
     * idempotent, so the JVM hook firing afterwards is a no-op.
     *
     * ### v0.9.0 (P1-4): quit is two phases, and neither runs on the EDT
     * v0.8.7 ran [Shutdown.run] *synchronously* on the caller's thread — which
     * for a 关窗即退出 is the EDT — before asking Compose to end. [Shutdown] caps
     * every step but the caps add up (1.5 s tray + 4 s sessions + 3 s CEF +
     * 1.5 s instance): the window sat frozen for 1.5–10 s with its tray icon
     * already gone, i.e. "Minis 没反应" during a *normal quit*. Worse, it disposed
     * CEF while live `CefBrowserSurface`s were still composed, which can throw on
     * the EDT — and with the v0.8.7 crash handler that turned a clean quit into a
     * "Minis 启动失败" dialog.
     *
     * Now:
     *  1. hide the window first (the user asked to leave — stop showing them a
     *     dying frame, and CEF has nothing left to paint into);
     *  2. run [Shutdown] on a background thread;
     *  3. `exitApplication()` back on the EDT once cleanup is done (or after a
     *     hard cap, so a wedged step can never keep the process alive).
     *
     * The JVM shutdown hook stays as the backstop for a path that never gets here.
     */
    fun exit() {
        if (!exiting.compareAndSet(false, true)) {
            AppLogger.info(TAG, "exit already in progress; ignoring a second request")
            return
        }
        AppLogger.info(TAG, "exit requested")
        val frame = window
        onEdt { runCatching { if (frame != null && frame.isDisplayable) frame.isVisible = false } }

        val action = exitAction
        val finish: () -> Unit = {
            onEdt {
                if (action != null) {
                    runCatching { action() }.onFailure { AppLogger.warning(TAG, "exit failed: ${it.message}") }
                } else {
                    // Before the composition is up (a very early failure): end
                    // the process the only way left.
                    runCatching { System.exit(0) }
                }
            }
        }

        runCatching {
            Thread({
                runCatching { Shutdown.run(reason = "window-exit") }
                    .onFailure { AppLogger.warning(TAG, "shutdown cleanup failed: ${it.message}") }
                finish()
            }, "minis-exit").apply { isDaemon = false }.start()
        }.onFailure {
            // No thread available: never block the EDT, just leave.
            AppLogger.warning(TAG, "exit thread could not start (${it.message}); exiting directly")
            finish()
        }
    }

    private fun onEdt(block: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeLater(block)
    }

    /**
     * The packaged icon for the frame (Compose's `Window(icon = …)` already
     * covers the window; this keeps the AWT frame correct before/without it).
     * Prefers the official `icons/minis.png` that ships with the app, falls back
     * to the tray mark; an empty array is a valid no-op image.
     */
    private fun iconBytes(): ByteArray = runCatching {
        val official = javaClass.getResourceAsStream("/icons/minis.png")?.use { it.readBytes() }
        official ?: javaClass.getResourceAsStream("/system/minis-tray-64.png")?.use { it.readBytes() }
    }.getOrNull() ?: ByteArray(0)
}
