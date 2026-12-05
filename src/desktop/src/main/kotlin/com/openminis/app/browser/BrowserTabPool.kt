package com.openminis.app.browser

import android.content.Context
import com.openminis.desktop.web.CefTabSession
import com.openminis.desktop.web.CefTabs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.Date

/**
 * Desktop replacement for upstream `browser/BrowserTabPool` (1966 lines of
 * WebView plumbing: tab lifecycle, downloads, cookie store, idle eviction,
 * per-tab locks, persisted tab state).
 *
 * What survives is the API surface the compiled UI and the agent loop call —
 * [tabs], [selectedTabId], [activeManager], [Tab], [execute], [ensureTabForUI],
 * [selectOrCreateTabForURL], [releaseTabs], [setSession], [onDownloadEvent] and
 * the quota constants — with the tab bookkeeping implemented for real (owner
 * quotas, selection, close/release are all enforced here) and page rendering
 * delegated to [BrowserUseManager.engine]. Downloads, cookie persistence and
 * WebView state files are Android plumbing and are not reproduced.
 *
 * ## Browser ownership (M2)
 *
 * Each `Tab` owns exactly one Chromium browser: [newTab] registers a
 * [CefTabSession] for the tab's manager in [CefTabs], and closing the tab closes
 * that browser. Switching tabs therefore only swaps the AWT component the
 * `SwingPanel` shows — the browser, its history and its page state survive.
 * Downloads and renderer crashes of any tab are reported back here, so the
 * downloads sheet and the tab's [BrowserUseManager.isRendererDead] flag are
 * driven by the real browser rather than by the agent's guesses.
 */
class BrowserTabPool(private val context: Context) {

    companion object {
        /** Tabs one agent (or one chat) may hold at once. */
        const val AGENT_TAB_QUOTA = 2

        /** Hard cap on tabs when agents are active. */
        const val MAX_TABS_WITH_AGENTS = 6

        const val DEFAULT_IDLE_TIMEOUT_MINUTES = 15
        const val PREF_IDLE_TIMEOUT_MINUTES = "idle_timeout_minutes"
        const val MIN_IDLE_TIMEOUT_MINUTES = 1
        const val MAX_IDLE_TIMEOUT_MINUTES = 240
        const val PREF_GLOBAL_VIEWPORT_WIDTH = "browser_custom_viewport_width"
        const val PREF_GLOBAL_VIEWPORT_HEIGHT = "browser_custom_viewport_height"

        /** Middle-truncate a long URL/title for tab chips. */
        fun middleTruncated(name: String, head: Int = 22, tail: Int = 10): String {
            if (name.length <= head + tail + 1) return name
            return name.substring(0, head) + "…" + name.substring(name.length - tail)
        }

        /**
         * Delete the persisted tab state of [sessionId]. Upstream writes
         * `filesDir/browser_tabs/<sid>.json`; the desktop keeps no such file, so
         * this removes it if an earlier build left one behind and is otherwise a
         * no-op — the desktop pool is per-view-model and in memory.
         */
        fun deletePersistedData(context: Context, sessionId: String) {
            runCatching {
                File(File(context.filesDir, "browser_tabs"), "$sessionId.json").delete()
            }
        }
    }

    data class Tab(
        val id: Int,
        val manager: BrowserUseManager,
        var inUse: Boolean = false,
        var lastActivityDate: Date = Date(),
        /** Owner that opened the tab (a chat or an agent id), null for the UI. */
        var owner: String? = null,
    )

    private val _tabs = MutableStateFlow<List<Tab>>(emptyList())
    val tabs: StateFlow<List<Tab>> = _tabs.asStateFlow()

    private val _selectedTabId = MutableStateFlow(0)
    val selectedTabId: StateFlow<Int> = _selectedTabId.asStateFlow()

    private val _userAgentProfile = MutableStateFlow(UserAgentProfile.DESKTOP_CHROME)
    val currentUserAgentProfile: StateFlow<UserAgentProfile> = _userAgentProfile.asStateFlow()

    private val lock = Mutex()
    private var nextId = 0
    private var sessionId: String? = null
    private val lastTabByOwner = mutableMapOf<String, Int>()

    /** Upstream surfaces download start/finish as notices in the chat. */
    var onDownloadEvent: ((String) -> Unit)? = null

    val isAgentBusy: Boolean get() = _tabs.value.any { it.inUse }

    /** The manager of the selected tab, or of the last tab when none matches. */
    val activeManager: BrowserUseManager?
        get() {
            val all = _tabs.value
            if (all.isEmpty()) return null
            return (all.firstOrNull { it.id == _selectedTabId.value } ?: all.last()).manager
        }

    /** Which chat's files downloads land in. Kept for parity with upstream. */
    fun setSession(sessionId: String) {
        this.sessionId = sessionId
    }

    // -- UI-facing surface (desktop stand-in) ---------------------------------
    //
    // Upstream keeps these on the WebView-backed pool: the Compose browser
    // sheet lists downloads, badges the toolbar and drives the page from the
    // toolbar. The desktop browser is headless, so a download is recorded as
    // soon as it is handed to the agent and the page controls ask the engine.

    private val _downloads = MutableStateFlow<List<DownloadEntry>>(emptyList())

    /** Newest-last download list shown by [BrowserDownloadsSheet]. */
    val downloads: StateFlow<List<DownloadEntry>> = _downloads.asStateFlow()

    private val _activeDownload = MutableStateFlow<DownloadUiState?>(null)

    /** Non-null while a download is in flight. */
    val activeDownload: StateFlow<DownloadUiState?> = _activeDownload.asStateFlow()

    /** Badge count: in-flight plus unseen entries, hidden at zero. */
    fun downloadBadgeCount(entries: List<DownloadEntry>): Int = entries.count { !it.seen } + if (_activeDownload.value != null) 1 else 0

    fun noteDownload(fileName: String) {
        _downloads.value = _downloads.value + DownloadEntry(fileName = fileName, progress = 1f, done = true)
    }

    fun noteDownloadStart(fileName: String) {
        _activeDownload.value = DownloadUiState(filename = fileName, progress = 0f)
    }

    /** Progress of the download in flight, as Chromium reports it. */
    fun noteDownloadProgress(fileName: String, progress: Float) {
        val current = _activeDownload.value
        if (current == null) {
            _activeDownload.value = DownloadUiState(filename = fileName, progress = progress.coerceIn(0f, 1f))
        } else {
            _activeDownload.value = current.copy(progress = progress.coerceIn(0f, 1f))
        }
    }

    fun noteDownloadDone() {
        _activeDownload.value?.let { dl -> noteDownload(dl.filename) }
        _activeDownload.value = null
    }

    fun clearDownloads() {
        _downloads.value = emptyList()
        _activeDownload.value = null
    }

    /** The "+" button on the tab strip. */
    suspend fun newTabFromUI(): Tab? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ensureTabForUI() }

    /** The tab-strip close button. */
    suspend fun closeTabFromUI(tabId: Int) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { closeTab(tabId) }

    /** Hand every agent-held tab back to the user (takeover button). */
    fun releaseAllTabsToUser() {
        _tabs.value = _tabs.value.map { it.copy(inUse = false, owner = null) }
    }

    /** Tab ids, for the UI's selected-tab lookup. */
    fun tabForUI(): Tab? = _tabs.value.firstOrNull { it.id == _selectedTabId.value } ?: _tabs.value.lastOrNull()

    // -- Tab lifecycle --------------------------------------------------------

    private fun newTab(owner: String?): Tab {
        val id = nextId++
        val manager = BrowserUseManager().also { it.setProfile(_userAgentProfile.value) }
        val tab = Tab(id = id, manager = manager, owner = owner)
        _tabs.value = _tabs.value + tab
        if (owner != null) lastTabByOwner[owner] = id
        // The browser lives as long as the tab: registered here, closed in
        // closeTab(), never recreated by a mount/unmount of the view.
        CefTabs.ensure(manager, id, cefCallbacks(), agentOwned = owner != null)
        return tab
    }

    /** The session (and browser) of [tab], created if an older tab predates M2. */
    fun sessionFor(tab: Tab): CefTabSession =
        CefTabs.ensure(tab.manager, tab.id, cefCallbacks(), agentOwned = tab.owner != null)

    /**
     * What the browser of any of this pool's tabs reports back: download
     * progress into [downloads] / [activeDownload], renderer death into the tab.
     */
    private fun cefCallbacks(): CefTabSession.Callbacks = object : CefTabSession.Callbacks {
        override fun onDownloadStart(fileName: String) {
            noteDownloadStart(fileName)
            onDownloadEvent?.invoke("Downloading $fileName…")
        }

        override fun onDownloadProgress(fileName: String, percent: Int) {
            noteDownloadProgress(fileName, percent / 100f)
        }

        override fun onDownloadDone(fileName: String, path: String) {
            noteDownloadDone()
            onDownloadEvent?.invoke(if (path.isBlank()) "Downloaded $fileName" else "Saved $fileName to $path")
        }

        override fun onRendererGone(reason: String) {
            // CEF calls this on its own thread: close the browser off-thread so
            // the tab can be recreated on its next use without blocking CEF.
            Thread({
                val dead = _tabs.value.filter { it.manager.isRendererDead }
                dead.forEach { CefTabs.close(it.manager) }
                if (dead.isNotEmpty()) {
                    com.openminis.app.logging.AppLogger.warning(
                        "BrowserTabPool",
                        "[renderer] ${dead.size} tab(s) lost their renderer ($reason); they reopen on next use",
                    )
                }
            }, "cef-renderer-restart").apply { isDaemon = true }.start()
        }
    }

    /** Ids of [owner]'s tabs, in creation order. */
    private fun tabIdsOwnedBy(owner: String): List<Int> =
        _tabs.value.filter { it.owner == owner }.map { it.id }

    fun closeTab(id: Int) {
        _tabs.value.firstOrNull { it.id == id }?.let { closing ->
            // Closing the tab closes its browser; nothing else references it.
            CefTabs.close(closing.manager)
        }
        _tabs.value = _tabs.value.filterNot { it.id == id }
        lastTabByOwner.entries.removeAll { it.value == id }
        if (_selectedTabId.value == id) {
            _selectedTabId.value = _tabs.value.lastOrNull()?.id ?: 0
        }
    }

    fun selectTab(id: Int) {
        if (_tabs.value.any { it.id == id }) _selectedTabId.value = id
    }

    /** Open (or focus) a tab for the UI — the sheet / overflow menu path. */
    fun ensureTabForUI(): Tab = synchronized(this) {
        val first = _tabs.value.firstOrNull()
        if (first != null) {
            if (_tabs.value.none { it.id == _selectedTabId.value }) _selectedTabId.value = first.id
            return first
        }
        newTab(owner = null).also { _selectedTabId.value = it.id }
    }

    /**
     * Focus the tab already showing [url], else reuse the caller's last tab,
     * else open one. Mirrors upstream's UI path (never fans out per agent rules).
     */
    fun selectOrCreateTabForURL(url: String): Tab? {
        if (url.isBlank()) return _tabs.value.firstOrNull()
        val current = _tabs.value
        val match = current.firstOrNull { it.manager.currentURL.value == url }
        if (match != null) {
            _selectedTabId.value = match.id
            return match
        }
        val reusable = current.lastOrNull()
        if (reusable != null) {
            _selectedTabId.value = reusable.id
            reusable.manager.publishUrl(url)
            return reusable
        }
        val tab = newTab(owner = null)
        tab.manager.publishUrl(url)
        _selectedTabId.value = tab.id
        return tab
    }

    /** Release every tab [owner] opened (a sub agent finishing, a chat closing). */
    suspend fun releaseTabs(owner: String) {
        val mine = tabIdsOwnedBy(owner)
        for (id in mine) closeTab(id)
        lastTabByOwner.remove(owner)
        if (mine.isNotEmpty()) {
            com.openminis.app.logging.AppLogger.info("BrowserTabPool", "[agent] released ${mine.size} tab(s) of $owner")
        }
    }

    /** Close every tab of this pool (chat removal). */
    fun destroyAllTabs() {
        _tabs.value.forEach { tab -> CefTabs.close(tab.manager) }
        _tabs.value = emptyList()
        lastTabByOwner.clear()
        _selectedTabId.value = 0
    }

    /** Clear the `inUse` marks but keep the tabs (upstream's older semantics). */
    fun releaseAllTabs() {
        _tabs.value = _tabs.value.map { it.copy(inUse = false) }
    }

    fun deletePersistedData() {
        sessionId?.let { deletePersistedData(context, it) }
    }

    // -- Dispatch -------------------------------------------------------------

    /**
     * Run [input] for [owner] (null = the user's own UI).
     *
     * Tab bookkeeping is real: `new_tab` / `close_tab` / `list_tabs` are handled
     * here, everything else runs on the resolved tab. A non-privileged owner is
     * held to [AGENT_TAB_QUOTA]; exceeding it answers an explanatory error the
     * model can act on, exactly like upstream.
     */
    suspend fun execute(input: BrowserActionInput, owner: String? = null): BrowserActionResult = lock.withLock {
        when (input.action) {
            BrowserAction.LIST_TABS -> {
                val mine = if (owner == null) _tabs.value else _tabs.value.filter { it.owner == owner }
                val lines = mine.joinToString("\n") { tab ->
                    val sel = if (tab.id == _selectedTabId.value) " (selected)" else ""
                    "[${tab.id}]${sel} ${tab.manager.pageTitle.value} — ${tab.manager.currentURL.value}"
                }
                return@withLock BrowserActionResult(
                    text = lines.ifEmpty { "No tabs open." },
                    tabId = mine.firstOrNull()?.id,
                )
            }

            BrowserAction.NEW_TAB -> {
                if (owner != null && tabIdsOwnedBy(owner).size >= AGENT_TAB_QUOTA) {
                    return@withLock BrowserActionResult.error(
                        "you already hold $AGENT_TAB_QUOTA tabs (the per-agent quota); " +
                            "use action: navigate on one of your existing tabs instead of opening another",
                    )
                }
                val tab = newTab(owner)
                _selectedTabId.value = tab.id
                tab.inUse = owner != null
                val res = if (input.url.isNullOrBlank()) {
                    BrowserActionResult(text = "Opened tab ${tab.id}.", tabId = tab.id)
                } else {
                    // Re-dispatch on the fresh tab, outside this tab-list branch.
                    tab.manager.execute(input.copy(action = BrowserAction.NAVIGATE))
                }
                return@withLock res.copy(tabId = tab.id)
            }

            BrowserAction.CLOSE_TAB -> {
                val target = input.tabId ?: _selectedTabId.value
                if (_tabs.value.none { it.id == target }) {
                    return@withLock BrowserActionResult.error("Tab not found: $target")
                }
                closeTab(target)
                return@withLock BrowserActionResult(text = "Closed tab $target.")
            }

            else -> Unit
        }

        // Resolve the tab: explicit id, else the owner's last tab, else the
        // selected one, else open a tab for this owner.
        val tabsNow = _tabs.value
        val owned = owner?.let { lastTabByOwner[it] }
        val targetId = input.tabId
            ?: owned?.takeIf { id -> tabsNow.any { it.id == id && (owner == null || it.owner == owner) } }
            ?: _selectedTabId.value.takeIf { id -> tabsNow.any { it.id == id } }
        val tab = tabsNow.firstOrNull { it.id == targetId }
            ?: if (tabsNow.isEmpty() || owner != null) newTab(owner) else tabsNow.last()

        if (owner != null) {
            if (tab.owner != null && tab.owner != owner) {
                return@withLock BrowserActionResult.error(
                    "tab ${tab.id} belongs to another agent; use list_tabs to see your own tabs",
                )
            }
            tab.owner = owner
            lastTabByOwner[owner] = tab.id
            tab.inUse = true
        }
        tab.lastActivityDate = Date()
        if (_selectedTabId.value != tab.id && input.action.opensNewPage) _selectedTabId.value = tab.id

        // Make sure the tab has its browser before the action runs: the engine
        // needs a session, and this is the only place that knows the tab id.
        sessionFor(tab)
        val result = tab.manager.execute(input)
        result.copy(tabId = tab.id)
    }

    /** Tab a debug/host caller should read when it did not name one. */
    fun resolveTab(tabId: Int?): Tab? = _tabs.value.firstOrNull { it.id == tabId }
        ?: _tabs.value.firstOrNull { it.id == _selectedTabId.value }
        ?: _tabs.value.firstOrNull()
}

/** One row in the browser downloads sheet. */
data class DownloadEntry(
    val fileName: String,
    val progress: Float = 0f,
    val done: Boolean = false,
    var seen: Boolean = false,
)

/** Progress banner state while a download runs. */
data class DownloadUiState(
    val filename: String,
    val progress: Float,
)

/**
 * The Compose side's handle on one browser tab.
 *
 * Navigation runs through [BrowserUseManager], so the same call drives the real
 * `CefBrowser` while the tab is mounted and only updates tab state while it is
 * not (or while Chromium is unavailable) — see `desktop/web/CefBrowserSurface.kt`.
 */
class BrowserWebViewHandle internal constructor(internal val manager: BrowserUseManager) {
    val url: String get() = manager.currentURL.value
    val title: String get() = manager.pageTitle.value
    val isLoading: Boolean get() = manager.isLoading.value
    val canGoBack: Boolean get() = manager.canGoBack.value
    val canGoForward: Boolean get() = manager.canGoForward.value

    fun loadURL(url: String) = manager.loadURL(url)

    fun stopLoading() = manager.stopLoading()

    fun reload() = manager.reload()

    fun goBack() = manager.goBack()

    fun goForward() = manager.goForward()

    fun clearCache() = manager.clearCache()
}
