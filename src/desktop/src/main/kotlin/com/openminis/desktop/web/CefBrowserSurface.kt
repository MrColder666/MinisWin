package com.openminis.desktop.web

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import com.openminis.app.browser.BrowserUseManager
import com.openminis.app.browser.BrowserWebViewHandle
import com.openminis.app.browser.TabRenderer
import com.openminis.app.logging.AppLogger
import org.cef.CefClient
import org.cef.browser.CefBrowser
import org.cef.network.CefCookieManager
import java.awt.Component
import javax.swing.JPanel
import javax.swing.SwingUtilities

/**
 * A real Chromium view inside the Compose hierarchy.
 *
 * Compose cannot host an AWT component itself, so the `CefBrowser`'s AWT
 * component is bridged through `SwingPanel`. Everything that allocates or frees
 * that component runs on the AWT thread — `CefBrowser` is a heavyweight native
 * window and must never be created or destroyed from the composition thread.
 *
 * The browser follows the composable's lifecycle: created on first composition,
 * closed in `onDispose`. Only the visible tab of `BrowserTabPool` is mounted, so
 * switching tabs closes this browser and reopens it in the next tab; M2's tab
 * pool keeps the browser alive and swaps the component instead.
 */
@Composable
fun CefBrowserSurface(handle: BrowserWebViewHandle, modifier: Modifier = Modifier) {
    val manager = handle.manager
    val host = remember(manager) { CefBrowserHost(manager) }
    DisposableEffect(host) {
        host.attach()
        onDispose { host.detach() }
    }
    SwingPanel(
        modifier = modifier,
        factory = { host.component() },
    )
}

/** The client + browser of one mounted tab, plus the renderer the tab drives. */
internal class CefBrowserHost(private val manager: BrowserUseManager) {

    private var client: CefClient? = null
    private var browser: CefBrowser? = null

    fun attach() {
        if (!CefRuntime.isAvailable) return
        onAwt { ensureBrowser() }
    }

    /** Called by `SwingPanel` (AWT thread): the component Chromium draws into. */
    fun component(): Component = callOnAwt { ensureBrowser()?.uiComponent } ?: JPanel()

    fun detach() {
        onAwt {
            val closed = browser
            browser = null
            manager.renderer = null
            if (closed == null) {
                // No browser was ever created, so no onBeforeClose will arrive.
                client?.let { runCatching { it.dispose() } }
                client = null
                return@onAwt
            }
            // Detach before closing: a windowed CEF browser must not be
            // destroyed while still parented in a live Swing container.
            runCatching { closed.uiComponent?.parent?.remove(closed.uiComponent) }
            runCatching { closed.close(true) }
                .onFailure {
                    AppLogger.warning(TAG, "jcef: close failed: ${it.message}")
                    client?.let { current -> runCatching { current.dispose() } }
                    client = null
                }
        }
    }

    private fun ensureBrowser(): CefBrowser? {
        browser?.let { return it }
        val events = object : CefRuntime.PageEvents {
            override fun onAddressChanged(url: String) {
                manager.publishUrl(url)
            }

            override fun onTitleChanged(title: String) {
                manager.publishTitle(title)
            }

            override fun onLoadingStateChanged(isLoading: Boolean, canGoBack: Boolean, canGoForward: Boolean) {
                manager.publishNavState(isLoading, canGoBack, canGoForward)
            }

            override fun onBrowserClosed() {
                // The browser is gone; the client it served has nothing left.
                val served = client
                client = null
                served?.let { runCatching { it.dispose() } }
            }
        }
        val newClient = CefRuntime.createClient(events) ?: return null
        val created = try {
            // windowed: isTransparent = false, isOffscreenRendered = false
            newClient.createBrowser(startUrl(), false, false)
        } catch (t: Throwable) {
            AppLogger.error(TAG, "jcef: createBrowser failed: ${t::class.simpleName}: ${t.message}")
            runCatching { newClient.dispose() }
            return null
        }
        client = newClient
        browser = created
        manager.renderer = object : TabRenderer {
            override fun loadURL(url: String) = guarded { created.loadURL(url) }
            override fun stopLoading() = guarded { created.stopLoad() }
            override fun reload() = guarded { created.reload() }
            override fun goBack() = guarded { created.goBack() }
            override fun goForward() = guarded { created.goForward() }

            override fun clearCache() {
                guarded { created.reloadIgnoreCache() }
                guarded { CefCookieManager.getGlobalManager()?.deleteCookies(null, null) }
            }
        }
        return created
    }

    /** A tab that has never navigated starts blank; anything else is restored. */
    private fun startUrl(): String {
        val url = manager.currentURL.value
        return if (url.isBlank() || url == ABOUT_BLANK) ABOUT_BLANK else url
    }

    private inline fun guarded(block: () -> Unit) {
        runCatching(block).onFailure {
            AppLogger.warning(TAG, "jcef: browser call failed: ${it.message}")
        }
    }

    private fun onAwt(block: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) {
            block()
            return
        }
        runCatching { SwingUtilities.invokeAndWait { block() } }
            .onFailure { AppLogger.warning(TAG, "jcef: AWT call failed: ${it::class.simpleName}: ${it.message}") }
    }

    private fun callOnAwt(block: () -> Component?): Component? {
        if (SwingUtilities.isEventDispatchThread()) return block()
        var result: Component? = null
        runCatching { SwingUtilities.invokeAndWait { result = block() } }
            .onFailure { AppLogger.warning(TAG, "jcef: AWT call failed: ${it::class.simpleName}: ${it.message}") }
        return result
    }

    private companion object {
        const val TAG = "CefBrowser"
        const val ABOUT_BLANK = "about:blank"
    }
}
