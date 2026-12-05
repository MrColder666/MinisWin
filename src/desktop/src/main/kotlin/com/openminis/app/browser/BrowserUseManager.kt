package com.openminis.app.browser

import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Desktop replacement for upstream `browser/BrowserUseManager`, which is a thin
 * wrapper around one Android `WebView`.
 *
 * The Windows build has no WebView: page state is whatever a renderer installed
 * through [engine] reports. Everything the UI touches is preserved —
 * [currentURL] / [pageTitle] / [isLoading] / [canGoBack] / [canGoForward] flows,
 * `execute`, and [captureLiveSnapshot] — so `tab.manager.currentURL.value` and
 * the live-snapshot thumbnail keep compiling and, with an engine installed,
 * keep working.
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

    /** Toolbar navigation. The headless engine is driven through [execute]. */
    fun loadURL(url: String) {
        _currentURL.value = url
        _isLoading.value = true
    }

    fun stopLoading() {
        _isLoading.value = false
    }

    fun reload() {
        _isLoading.value = true
    }

    fun goBack() {
        _canGoForward.value = true
        _canGoBack.value = false
    }

    fun goForward() {
        _canGoBack.value = true
        _canGoForward.value = false
    }

    /** Upstream clears cookies for the tab; headless tabs keep none. */
    fun clearCache() = Unit

    fun setProfile(profile: UserAgentProfile) {
        _profile.value = profile
    }

    /** Test/UI hook: publish a URL the renderer reached. */
    fun publishUrl(url: String, title: String? = null) {
        _currentURL.value = url
        if (title != null) _pageTitle.value = title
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
