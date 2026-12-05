package com.openminis.app.browser

import android.graphics.Bitmap
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The live renderer behind one tab — implemented by the embedded Chromium view
 * in `com.openminis.desktop.web`. Null while a tab has no mounted browser, which
 * is why every method below keeps working on pure tab state in that case.
 */
interface TabRenderer {
    fun loadURL(url: String)
    fun stopLoading()
    fun reload()
    fun goBack()
    fun goForward()
    fun clearCache()
}

/**
 * Desktop replacement for upstream `browser/BrowserUseManager`, which is a thin
 * wrapper around one Android `WebView`.
 *
 * The Windows build hosts a real Chromium browser per mounted tab: the view sets
 * [renderer] while it is on screen, and the navigation helpers below then drive
 * that `CefBrowser`. With no renderer (Chromium unavailable, or the tab is not
 * the visible one) the same calls only update state.
 */
class BrowserUseManager {

    private val _currentURL = MutableStateFlow("about:blank")
    val currentURL: StateFlow<String> = _currentURL.asStateFlow()

    private val _pageTitle = MutableStateFlow("")
    val pageTitle: StateFlow<String> = _pageTitle.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _canGoBack = MutableStateFlow(false)
    val canGoBack: StateFlow<Boolean> = _canGoBack.asStateFlow()

    private val _canGoForward = MutableStateFlow(false)
    val canGoForward: StateFlow<Boolean> = _canGoForward.asStateFlow()

    private val _profile = MutableStateFlow(UserAgentProfile.DESKTOP_CHROME)
    val profileFlow: StateFlow<UserAgentProfile> = _profile.asStateFlow()

    /** Set when the tab's renderer died; the pool recreates such a tab. */
    @Volatile
    var isRendererDead: Boolean = false


    /** Desktop stand-in for the tab's WebView. */
    val webView: BrowserWebViewHandle by lazy { BrowserWebViewHandle(this) }

    /**
     * The Chromium browser currently mounted for this tab, when there is one.
     * Set and cleared by the view (`desktop/web/CefBrowserSurface.kt`).
     */
    @Volatile
    var renderer: TabRenderer? = null

    /** Toolbar navigation: drives the mounted Chromium browser, if any. */
    fun loadURL(url: String) {
        val target = url.trim()
        _currentURL.value = target
        val renderer = renderer ?: return
        _isLoading.value = true
        runCatching { renderer.loadURL(target) }
            .onFailure { AppLogger.warning("BrowserUseManager", "loadURL failed: ${it.message}") }
    }

    fun stopLoading() {
        val renderer = renderer
        if (renderer == null) {
            _isLoading.value = false
            return
        }
        runCatching { renderer.stopLoading() }
        _isLoading.value = false
    }

    fun reload() {
        val renderer = renderer
        if (renderer == null) {
            _isLoading.value = true
            return
        }
        _isLoading.value = true
        runCatching { renderer.reload() }
    }

    fun goBack() {
        val renderer = renderer
        if (renderer == null) {
            _canGoForward.value = true
            _canGoBack.value = false
            return
        }
        runCatching { renderer.goBack() }
    }

    fun goForward() {
        val renderer = renderer
        if (renderer == null) {
            _canGoBack.value = true
            _canGoForward.value = false
            return
        }
        runCatching { renderer.goForward() }
    }

    /** Upstream clears the tab's cache; the browser has no such method itself. */
    fun clearCache() {
        runCatching { renderer?.clearCache() }
            .onFailure { AppLogger.warning("BrowserUseManager", "clearCache failed: ${it.message}") }
    }

    fun setProfile(profile: UserAgentProfile) {
        _profile.value = profile
        profile.userAgentString?.let { com.openminis.desktop.web.CefRuntime.setUserAgent(it) }
    }

    /** Test/UI hook: publish a URL the renderer reached. */
    fun publishUrl(url: String, title: String? = null) {
        _currentURL.value = url
        if (title != null) _pageTitle.value = title
    }

    /** Chromium's display handler: the page title changed. */
    fun publishTitle(title: String) {
        _pageTitle.value = title
    }

    /** Chromium's load handler: loading flag plus back/forward availability. */
    fun publishNavState(isLoading: Boolean, canGoBack: Boolean, canGoForward: Boolean) {
        _isLoading.value = isLoading
        _canGoBack.value = canGoBack
        _canGoForward.value = canGoForward
    }

    /**
     * Run one action against this tab's page.
     *
     * With no [engine] installed (the default desktop build) this answers a
     * clear error instead of pretending to browse, so the model reads why the
     * call failed rather than a fabricated empty page.
     */
    suspend fun execute(input: BrowserActionInput): BrowserActionResult {
        val render = engine
            ?: return BrowserActionResult.error(
                "browser rendering is not available in this build " +
                    "(no desktop renderer installed for action '${input.action.value}')",
            )
        _isLoading.value = true
        val result = try {
            render(input, this)
        } catch (e: Exception) {
            BrowserActionResult.error("${e::class.simpleName}: ${e.message}")
        } finally {
            _isLoading.value = false
        }
        if (input.action == BrowserAction.NAVIGATE && result.success && input.url != null) {
            _currentURL.value = input.url
        }
        return result
    }

    /**
     * Current page as a Bitmap for the live-snapshot thumbnail. Suspending like
     * upstream, because capturing a real renderer is asynchronous.
     */
    suspend fun captureLiveSnapshot(): Bitmap? = snapshotter?.invoke(this)

    companion object {
        /**
         * The desktop renderer, installed once at startup. Every tab shares it;
         * it receives the [BrowserUseManager] whose page it should act on.
         */
        @Volatile
        var engine: (suspend (BrowserActionInput, BrowserUseManager) -> BrowserActionResult)? = null

        /** Optional thumbnail source for `rememberBrowserLiveSnapshot`. */
        @Volatile
        var snapshotter: (suspend (BrowserUseManager) -> Bitmap?)? = null
    }
}
