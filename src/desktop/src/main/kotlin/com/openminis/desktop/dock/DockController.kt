package com.openminis.desktop.dock

import android.content.Context
import com.openminis.app.browser.BrowserHistoryStore
import com.openminis.app.browser.BrowserTabPool
import com.openminis.app.sandbox.TerminalSession
import com.openminis.app.ui.preview.WebViewHolder
import com.openminis.app.ui.sandbox.FileItem
import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * The three surfaces the desktop shell docks on the right.
 *
 * Decision #2 of `docs/DESKTOP-SHELL.md`: 终端 / 浏览器 / 文件预览 are a
 * persistent right-hand dock, never a modal. Everything that used to pop a
 * dialog or take over the window (upstream `TerminalScreen`, the browser sheet,
 * `WebPreviewBottomSheet`/`WebPreviewFullscreenScreen`, the sandbox file browser
 * and file preview) now calls into [DockController] and renders a small
 * "opened on the right" notice instead.
 */
enum class DockTab(val label: String) {
    TERMINAL("终端"),
    BROWSER("浏览器"),
    FILES("文件"),
}

/**
 * Which inline panel the browser tab shows above the page. Downloads / history /
 * browser settings used to be separate dialogs; in the dock they are panels of
 * the browser tab, so no modal is needed for them either.
 */
enum class BrowserPanel { NONE, DOWNLOADS, HISTORY, SETTINGS }

/** Persisted + transient state of the dock. */
data class DockState(
    val visible: Boolean = false,
    val tab: DockTab = DockTab.FILES,
    /** Width as a fraction of the window width; the drag handle edits this. */
    val widthFraction: Float = DockController.DEFAULT_WIDTH_FRACTION,
    /** Narrow strip: icons only, the panel body is not composed. */
    val collapsed: Boolean = false,
    /**
     * Tabs something asked for while the user was busy elsewhere (audit B).
     *
     * A browser/preview/file request used to switch the dock outright, which
     * yanked the user off the console they were typing in. Now the request only
     * claims the panel when it is closed, collapsed, or already on that tab;
     * otherwise the tab is marked here and the strip icon shows a badge until the
     * user goes there.
     */
    val pendingTabs: Set<DockTab> = emptySet(),
)

/** A terminal request: which shell session the 终端 tab should show. */
data class TerminalTarget(
    val session: TerminalSession? = null,
    val initCommand: String? = null,
    val sessionId: String? = null,
    /** Bumped per request so the tab re-sends `initCommand` for a new request. */
    val seq: Long = 0L,
)

/** A browser request: which tab pool (and optionally which panel) to show. */
data class BrowserTarget(
    val pool: BrowserTabPool? = null,
    val url: String? = null,
    val panel: BrowserPanel = BrowserPanel.NONE,
    val historyStore: BrowserHistoryStore? = null,
    /** Upstream's `onNavigate` for a history row; the dock loads it in its own tab when absent. */
    val onNavigate: ((String) -> Unit)? = null,
    /** Upstream's dismiss handler — called when the user closes the dock browser. */
    val onClose: (() -> Unit)? = null,
    val seq: Long = 0L,
)

/** A web-preview request (`WebPreviewBottomSheet` / fullscreen), hosted by the 浏览器 tab. */
data class PreviewTarget(
    val holder: WebViewHolder,
    val title: String = "",
    val onClose: (() -> Unit)? = null,
    val seq: Long = 0L,
)

/** A file request: a directory to browse and/or a file to preview in the 文件 tab. */
data class FilesTarget(
    val directory: File? = null,
    val file: FileItem? = null,
    val sessionId: String? = null,
    /** Upstream `onPreviewFile`; the dock calls it and lets the caller's route re-enter. */
    val onOpenFile: ((FileItem) -> Unit)? = null,
    val seq: Long = 0L,
)

/**
 * Single source of truth for the dock: visibility, active tab, width, and what
 * each tab is currently showing.
 *
 * It is an `object` because the callers are upstream composables that receive no
 * handle to the shell (`TerminalScreen`, `FilePreviewScreen`, …), and because the
 * dock outlives the screens that open it: closing a route must not close the
 * console or the page.
 */
object DockController {

    const val MIN_WIDTH_FRACTION = 0.22f
    const val MAX_WIDTH_FRACTION = 0.68f
    const val DEFAULT_WIDTH_FRACTION = 0.42f

    /**
     * Icons-only strip width (audit B item 12: was 46 dp, i.e. narrower than the
     * 48 dp `IconButton` it contains, so every icon was clipped and no label or
     * tooltip had room). 56 dp fits the button with 4 dp breathing space and
     * still leaves the chat the window minus the strip.
     */
    const val COLLAPSED_WIDTH_DP = 56

    private val _state = MutableStateFlow(load())
    val state: StateFlow<DockState> = _state.asStateFlow()

    private val _terminal = MutableStateFlow<TerminalTarget?>(null)
    val terminalTarget: StateFlow<TerminalTarget?> = _terminal.asStateFlow()

    private val _browser = MutableStateFlow<BrowserTarget?>(null)
    val browserTarget: StateFlow<BrowserTarget?> = _browser.asStateFlow()

    private val _preview = MutableStateFlow<PreviewTarget?>(null)
    val previewTarget: StateFlow<PreviewTarget?> = _preview.asStateFlow()

    private val _files = MutableStateFlow<FilesTarget?>(null)
    val filesTarget: StateFlow<FilesTarget?> = _files.asStateFlow()

    private var seq = 0L

    /**
     * Width the dock currently occupies, in dp (0 while it is not shown).
     *
     * The chat's session-list/message split is decided from
     * `currentWindowAdaptiveInfo()`, which measures the *window* — so with the
     * dock open the list still kept 340 dp and the message column was left with
     * ~344 dp on a 1280 dp window, narrower than a phone. The dock publishes its
     * real width here and the desktop `currentWindowAdaptiveInfo()` subtracts it
     * (v0.8.5). Updated from `DockPanel`'s layout, only when the value changes.
     */
    private val _occupiedWidthDp = MutableStateFlow(0)
    val occupiedWidthDp: StateFlow<Int> = _occupiedWidthDp.asStateFlow()

    fun setOccupiedWidth(widthDp: Int) {
        val clamped = widthDp.coerceAtLeast(0)
        if (_occupiedWidthDp.value != clamped) _occupiedWidthDp.value = clamped
    }

    /**
     * The shell for the 终端 tab when no route handed one over. Kept here (not in
     * the composable) so switching dock tabs does not spawn a second PowerShell.
     */
    private var defaultSession: TerminalSession? = null

    /**
     * The 终端 tab's own shell. Registered with [Shutdown] (v0.8.3) so 退出 kills
     * the PowerShell process (and its children) instead of leaving an orphan
     * behind — a shell started from the dock used to survive the app. This is
     * the *only* session the dock keeps when a route replaces it (see
     * [openTerminal]).
     */
    fun defaultTerminalSession(context: Context): TerminalSession =
        defaultSession ?: TerminalSession(context.applicationContext).also {
            defaultSession = it
            com.openminis.desktop.system.Shutdown.registerSession(it)
        }

    /** The dock's own shell, if it was ever created (shutdown uses it). */
    val dockOwnedSession: TerminalSession? get() = defaultSession

    /** Tabs in display order (the strip and the tab row both walk it). */
    val visibleTabs: List<DockTab> get() = DockTab.entries

    // -- Opening ---------------------------------------------------------------

    /** 终端: attach a shell session (upstream creates one per route) and show it. */
    fun openTerminal(
        session: TerminalSession? = null,
        initCommand: String? = null,
        sessionId: String? = null,
    ) {
        // A shell handed over by a route is still a process this dock shows —
        // and still needs to be terminated on exit.
        com.openminis.desktop.system.Shutdown.registerSession(session)
        // v0.8.5: every "open terminal" used to *drop* the previous session and
        // leave its powershell.exe running (TerminalSession.stop() had no caller
        // outside restart()). Stop the replaced shell unless it is the dock's own
        // default, which stays alive for the tab strip.
        val previous = _terminal.value?.session
        if (previous != null && previous !== session && previous !== defaultSession) {
            runCatching { previous.stop() }
        }
        _terminal.value = TerminalTarget(session, initCommand, sessionId, ++seq)
        request(DockTab.TERMINAL)
    }

    /** 浏览器: show a tab pool (the same browsers `browser_use` drives). */
    fun openBrowser(
        pool: BrowserTabPool? = null,
        url: String? = null,
        panel: BrowserPanel = BrowserPanel.NONE,
        historyStore: BrowserHistoryStore? = null,
        onNavigate: ((String) -> Unit)? = null,
        onClose: (() -> Unit)? = null,
    ) {
        if (url != null) {
            // Opening a URL means the page area, not a panel.
            _preview.value = null
        }
        _browser.value = BrowserTarget(
            pool = pool,
            url = url,
            panel = panel,
            historyStore = historyStore,
            onNavigate = onNavigate,
            onClose = onClose,
            seq = ++seq,
        )
        request(DockTab.BROWSER)
    }

    /** 浏览器 in preview mode: an in-chat HTML page, same dock, same Chromium. */
    fun openPreview(holder: WebViewHolder, title: String = "", onClose: (() -> Unit)? = null) {
        _preview.value = PreviewTarget(holder, title, onClose, ++seq)
        request(DockTab.BROWSER)
    }

    /** 文件: browse [directory] (default `%LOCALAPPDATA%\\Minis`) and/or preview [file]. */    fun openFiles(
        directory: File? = null,
        file: FileItem? = null,
        sessionId: String? = null,
        onOpenFile: ((FileItem) -> Unit)? = null,
    ) {
        _files.value = FilesTarget(directory, file, sessionId, onOpenFile, ++seq)
        request(DockTab.FILES)
    }

    /**
     * Show [tab], expanding a collapsed strip. An explicit action (the strip, a
     * notice's button) always switches, and clears the tab's badge.
     */
    fun open(tab: DockTab) = show(tab)

    /** The 浏览器 tab opened the request's URL: a revisit must not reload it. */
    fun consumeBrowserUrl() {
        val current = _browser.value ?: return
        if (current.url != null) _browser.value = current.copy(url = null)
    }

    /** The 文件 tab applied the requested directory/file to its own browsing state. */
    fun consumeFilesRequest() {
        val current = _files.value ?: return
        if (current.directory != null || current.file != null) {
            _files.value = current.copy(directory = null, file = null)
        }
    }

    /**
     * The 终端 tab typed the request's `initCommand`: drop it so a later revisit
     * of the tab does not type the same command a second time.
     */
    fun consumeInitCommand() {
        val current = _terminal.value ?: return
        if (current.initCommand != null) _terminal.value = current.copy(initCommand = null)
    }

    /**
     * A request from outside the dock (`openTerminal` / `openBrowser` /
     * `openPreview` / `openFiles`), as opposed to the user clicking the strip.
     *
     * It claims the panel only when the user is not working in it — closed,
     * collapsed, or already on that tab (audit B). Anything else is recorded as a
     * badge on the strip icon; the current tab is left alone. That is the whole
     * fix for "an incoming preview request yanks you out of the console".
     */
    private fun request(tab: DockTab) {
        val state = _state.value
        val claims = !state.visible || state.collapsed || state.tab == tab
        if (!claims) {
            if (tab !in state.pendingTabs) {
                _state.value = state.copy(pendingTabs = state.pendingTabs + tab)
                save()
            }
            AppLogger.info(
                "DockController",
                "request for ${tab.label} parked behind ${state.tab.label} (badge shown)",
            )
            return
        }
        show(tab)
    }

    /**
     * The panel switches to [tab]. Called by [request] when it claims the panel
     * and by [open]/[toggle] for an explicit user action, which always wins.
     */
    private fun show(tab: DockTab) {
        val previous = _state.value.tab
        // v0.8.5: a preview request takes the whole 浏览器 tab. Switching to
        // 终端/文件 and back used to show that page *forever* (the request was
        // never cleared), so the browser tab could never be used again. Leaving
        // BROWSER drops it; the page itself belongs to its owner and stays alive.
        if (tab != DockTab.BROWSER) _preview.value = null
        _state.value = _state.value.copy(
            visible = true,
            tab = tab,
            collapsed = false,
            // Going there consumes the badge.
            pendingTabs = _state.value.pendingTabs - tab,
        )
        // Leaving the browser tab unmounts the embedded Chromium (audit B,
        // JCEF focus): its AWT component keeps the keyboard focus otherwise, so
        // the chat composer needed a second click before it would accept a
        // keystroke.
        if (previous == DockTab.BROWSER && tab != DockTab.BROWSER) {
            com.openminis.desktop.system.WindowController.returnFocusToCompose("left 浏览器 tab")
        }
        save()
    }

    /** Click on the tab's own icon: active tab closes, any other switches to it. */
    fun toggle(tab: DockTab) {
        val state = _state.value
        if (state.visible && !state.collapsed && state.tab == tab) {
            close()
        } else {
            show(tab)
        }
    }

    /**
     * Hide the panel. Sessions, tabs and pages stay alive for the next open —
     * but a *preview* request does not: it is owned by the route that asked for
     * it, and keeping it meant reopening the dock always showed that page again
     * with no way back to the browser (v0.8.5).
     */
    fun close() {
        _preview.value = null
        val wasBrowser = _state.value.tab == DockTab.BROWSER
        _state.value = _state.value.copy(visible = false)
        save()
        // Closing the dock removes the embedded browser from the hierarchy; hand
        // the keyboard back to the shell (audit B, JCEF focus).
        if (wasBrowser) com.openminis.desktop.system.WindowController.returnFocusToCompose("dock closed")
    }

    /** Close the dock and release the page/panel the upstream caller handed over. */
    fun closeBrowser() {
        val closing = _browser.value
        _browser.value = null
        closing?.onClose?.invoke()
    }

    /** The preview's own close button: tell upstream (it owns the holder) and clear. */
    fun closePreview() {
        val closing = _preview.value
        _preview.value = null
        closing?.onClose?.invoke()
    }

    /** Leaving a downloads/history/settings panel goes back to the page. */
    fun closePanel() {
        _browser.value = _browser.value?.copy(panel = BrowserPanel.NONE)
    }

    // -- Geometry --------------------------------------------------------------

    fun setWidthFraction(fraction: Float) {
        val clamped = fraction.coerceIn(MIN_WIDTH_FRACTION, MAX_WIDTH_FRACTION)
        if (clamped == _state.value.widthFraction) return
        _state.value = _state.value.copy(widthFraction = clamped)
    }

    fun toggleCollapsed() {
        _state.value = _state.value.copy(collapsed = !_state.value.collapsed)
        save()
    }

    /** Called once the drag ends: one write per gesture, not one per frame. */
    fun persistWidth() = save()

    // -- Persistence -----------------------------------------------------------

    private val prefsFile: File get() = AppPaths.config.resolve("dock.txt").toFile()

    private fun load(): DockState {
        val defaults = DockState()
        return runCatching {
            val file = prefsFile
            if (!file.isFile) return@runCatching defaults
            var fraction = defaults.widthFraction
            var tab = defaults.tab
            file.readLines().forEach { line ->
                val parts = line.split('=', limit = 2)
                if (parts.size != 2) return@forEach
                val key = parts[0].trim()
                val value = parts[1].trim()
                when (key) {
                    "width" -> value.toFloatOrNull()?.let { fraction = it }
                    "tab" -> DockTab.entries.firstOrNull { it.name == value }?.let { tab = it }
                }
            }
            defaults.copy(widthFraction = fraction.coerceIn(MIN_WIDTH_FRACTION, MAX_WIDTH_FRACTION), tab = tab)
        }.getOrDefault(defaults)
    }

    private fun save() {
        runCatching {
            val state = _state.value
            val file = prefsFile
            file.parentFile?.mkdirs()
            file.writeText("width=${state.widthFraction}\ntab=${state.tab.name}\n")
        }
    }
}
