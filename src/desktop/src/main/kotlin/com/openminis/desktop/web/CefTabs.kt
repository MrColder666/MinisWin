package com.openminis.desktop.web

import com.openminis.app.browser.BrowserUseManager
import com.openminis.app.logging.AppLogger
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Which `CefBrowser` belongs to which tab.
 *
 * `BrowserTabPool` owns the tab lifecycle and therefore creates the sessions; the
 * visible view (`CefBrowserSurface`) and the agent engine (`CefBrowserEngine`)
 * both look one up here by `BrowserUseManager`, which is the only handle those
 * two get. The map is keyed on the manager itself (a `WeakHashMap`, so a pool
 * dropped by a closed chat takes its browsers with it) and every session is also
 * reachable by tab id for `list_tabs` / `close_tab`.
 *
 * Creation is idempotent: whoever asks first (a pool dispatch, or the view being
 * composed before any action ran) creates the browser; everyone else gets the
 * same one, which is what makes "switch tabs without recreating the browser"
 * true.
 */
object CefTabs {

    private const val TAG = "CefTabs"

    private val byManager: MutableMap<BrowserUseManager, CefTabSession> =
        Collections.synchronizedMap(WeakHashMap())

    private val sessions = CopyOnWriteArrayList<CefTabSession>()

    /** Ids for sessions the engine had to create itself (no pool tab behind them). */
    private val detachedIds = AtomicInteger(1000)

    /** The session of [manager], creating it if this is the first ask. */
    fun ensure(
        manager: BrowserUseManager,
        tabId: Int = -1,
        callbacks: CefTabSession.Callbacks = CefTabSession.Callbacks.NONE,
        agentOwned: Boolean = false,
    ): CefTabSession {
        byManager[manager]?.let { existing ->
            if (tabId >= 0 && existing.tabId != tabId) existing.tabId = tabId
            if (callbacks !== CefTabSession.Callbacks.NONE) existing.callbacks = callbacks
            if (agentOwned) existing.agentOwned = true
            return existing
        }
        val id = if (tabId >= 0) tabId else detachedIds.getAndIncrement()
        val created = CefTabSession(manager, id, callbacks)
        created.agentOwned = agentOwned
        byManager[manager] = created
        sessions.add(created)
        AppLogger.info(TAG, "session for tab $id (total ${sessions.size})")
        return created
    }

    fun sessionFor(manager: BrowserUseManager): CefTabSession? = byManager[manager]

    /** Every live session, oldest first. */
    fun all(): List<CefTabSession> = sessions.toList()

    fun close(manager: BrowserUseManager) {
        val session = byManager.remove(manager) ?: return
        sessions.remove(session)
        runCatching { session.close() }
            .onFailure { AppLogger.warning(TAG, "close failed: ${it.message}") }
    }

    fun closeById(tabId: Int, preferred: BrowserUseManager? = null): Boolean {
        val candidates = sessions.filter { it.tabId == tabId }
        val target = candidates.firstOrNull { it.manager === preferred } ?: candidates.firstOrNull()
        target ?: return false
        byManager.remove(target.manager)
        sessions.remove(target)
        runCatching { target.close() }
        return true
    }

    /** Called from [CefTabSession.close]; keeps the indexes in step. */
    fun forget(session: CefTabSession) {
        byManager.remove(session.manager)
        sessions.remove(session)
    }

    /** For tests/diagnostics: drop every session without touching Chromium. */
    fun reset() {
        sessions.clear()
        byManager.clear()
    }
}
