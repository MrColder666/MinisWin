package com.openminis.desktop.web

import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.cef.CefClient
import org.cef.browser.CefBrowser
import org.cef.browser.CefDevToolsClient
import org.json.JSONObject
import java.awt.Component
import java.awt.Container
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

/**
 * A `CefBrowser` that belongs to no tab.
 *
 * Two features need Chromium but not the tab model: the KaTeX render service
 * (one hidden browser that typesets formulas) and the in-chat HTML preview
 * (a browser the user looks at, but which is not a browser tab and has no
 * `BrowserUseManager`). Both only need "make a browser, talk CDP to it, mount
 * its component, close it" — which is what this class is.
 *
 * A windowed browser on purpose: JCEF 152's off-screen implementation is
 * GL-only (`docs/BROWSER-DESIGN.md`, M2 notes), so an OSR browser would never
 * paint on a machine without a GL driver. A windowed browser that is never
 * added to a visible container behaves like a hidden one, and CDP
 * `Page.captureScreenshot` reads its compositor regardless.
 */
internal class CefDetachedBrowser(private val tag: String) {

    @Volatile
    private var client: CefClient? = null

    @Volatile
    private var browser: CefBrowser? = null

    @Volatile
    private var devTools: CefDevToolsClient? = null

    @Volatile
    private var created = false

    @Volatile
    private var closed = false

    private val createMonitor = Object()

    private val stateLock = Any()

    /** Lifecycle state, so the caller can tell "no Chromium" from "not yet". */
    val isAlive: Boolean
        get() = !closed && browser != null

    /**
     * Creates the browser (idempotent) and loads [url].
     *
     * [events] is optional page-level reporting (the preview wants title/URL/
     * loading state; KaTeX does not). Returns null when Chromium is not up or
     * refuses the browser.
     */
    fun open(url: String, events: CefRuntime.PageEvents? = null): CefBrowser? {
        if (closed) return null
        browser?.let { existing ->
            runCatching { existing.loadURL(url) }
            return existing
        }
        if (!CefRuntime.isAvailable) return null
        val cefBrowser = synchronized(stateLock) {
            browser ?: createLocked(url, events)?.also { browser = it }
        } ?: return null
        // A freshly created browser already loaded [url]; only an existing one
        // is re-pointed (the caller asked for a different page).
        return cefBrowser
    }

    private fun createLocked(url: String, events: CefRuntime.PageEvents?): CefBrowser? = try {
        onAwt {
            val newClient = CefRuntime.createClient(wrap(events)) ?: return@onAwt null
            val created = try {
                newClient.createBrowser(url.ifBlank { "about:blank" }, false, false)
            } catch (t: Throwable) {
                runCatching { newClient.dispose() }
                throw t
            }
            client = newClient
            created
        }?.also {
            if (!SwingUtilities.isEventDispatchThread()) awaitCreated(5_000)
            AppLogger.info(tag, "browser created for $url")
        }
    } catch (t: Throwable) {
        AppLogger.error(tag, "could not create a browser: ${t::class.simpleName}: ${t.message}")
        null
    }

    /** Forwards lifecycle callbacks while keeping our own "created" flag in sync. */
    private fun wrap(events: CefRuntime.PageEvents?): CefRuntime.PageEvents {
        val monitor = object : CefRuntime.PageEvents {
            override fun onAddressChanged(url: String) {
                events?.onAddressChanged(url)
            }

            override fun onTitleChanged(title: String) {
                events?.onTitleChanged(title)
            }

            override fun onLoadingStateChanged(isLoading: Boolean, canGoBack: Boolean, canGoForward: Boolean) {
                events?.onLoadingStateChanged(isLoading, canGoBack, canGoForward)
            }

            override fun onLoadFinished(url: String, httpStatusCode: Int) {
                events?.onLoadFinished(url, httpStatusCode)
            }

            override fun onBrowserCreated() {
                created = true
                synchronized(createMonitor) { createMonitor.notifyAll() }
                events?.onBrowserCreated()
            }

            override fun onBrowserClosed() {
                created = false
                synchronized(stateLock) {
                    browser = null
                    devTools = null
                    client?.let { served -> runCatching { served.dispose() } }
                    client = null
                }
                events?.onBrowserClosed()
            }

            override fun onRenderProcessTerminated(status: String, exitCode: Int, url: String) {
                AppLogger.error(tag, "renderer died: $status ($exitCode) on $url")
                created = false
                events?.onRenderProcessTerminated(status, exitCode, url)
            }
        }
        return monitor
    }

    /** The AWT component to mount; null before creation or without Chromium. */
    fun component(): Component? {
        val existing = browser ?: return null
        return onAwt { runCatching { existing.uiComponent }.getOrNull() }
    }

    /** Detaches the component from a Swing container without closing the page. */
    fun releaseComponent(component: Component?) {
        component ?: return
        onAwt { runCatching { (component.parent as? Container)?.remove(component) } }
    }

    fun url(): String = runCatching { browser?.url }.getOrNull() ?: ""

    fun close() {
        closed = true
        onAwt {
            val current = synchronized(stateLock) {
                val b = browser
                browser = null
                devTools = null
                b
            }
            if (current == null) {
                client?.let { served -> runCatching { served.dispose() } }
                client = null
                return@onAwt
            }
            runCatching { (current.uiComponent?.parent as? Container)?.remove(current.uiComponent) }
            runCatching { current.close(true) }.onFailure {
                client?.let { served -> runCatching { served.dispose() } }
                client = null
            }
        }
    }

    // ------------------------------------------------------------------ CDP

    private fun devToolsClient(): CefDevToolsClient? {
        devTools?.let { if (!it.isClosed) return it }
        val existing = browser ?: return null
        val created = runCatching { existing.devToolsClient }.getOrNull() ?: return null
        devTools = created
        return created
    }

    /** One CDP call; null means "no channel / timed out", never an exception. */
    suspend fun cdp(method: String, params: JSONObject? = null, timeoutMs: Long = 15_000): JSONObject? {
        browser ?: return null
        val devToolsClient = devToolsClient() ?: withContext(Dispatchers.IO) {
            val deadline = System.currentTimeMillis() + 4_000
            var found: CefDevToolsClient? = null
            while (found == null && System.currentTimeMillis() < deadline) {
                awaitCreated(200)
                found = devToolsClient()
                if (found == null) Thread.sleep(50)
            }
            found
        } ?: return null
        val future = runCatching { devToolsClient.executeDevToolsMethod(method, params?.toString()) }.getOrNull()
            ?: return null
        val raw = await(future, timeoutMs) ?: return null
        return runCatching { JSONObject(raw) }.getOrElse { JSONObject().put("__raw", raw) }
    }

    /**
     * `Runtime.evaluate` with `returnByValue`. Returns the value as a string for
     * primitives, or its JSON text for objects, and null on a JS error.
     */
    suspend fun evaluate(
        expression: String,
        awaitPromise: Boolean = false,
        timeoutMs: Long = 15_000,
    ): String? {
        val params = JSONObject()
            .put("expression", expression)
            .put("returnByValue", true)
            .put("awaitPromise", awaitPromise)
            .put("userGesture", true)
            .put("allowUnsafeEvalBlockedByCSP", true)
        val response = cdp("Runtime.evaluate", params, timeoutMs) ?: return null
        response.optJSONObject("exceptionDetails")?.let { details ->
            val text = details.optJSONObject("exception")?.optString("description")
                ?: details.optString("text")
            AppLogger.warning(tag, "js error: ${text?.take(200)}")
            return null
        }
        val result = response.optJSONObject("result") ?: return null
        if (result.optString("type") == "undefined") return ""
        val value = result.opt("value")
        return when (value) {
            null, JSONObject.NULL -> result.optString("description")
            is String -> value
            else -> value.toString()
        }
    }

    /** Polls [expression] until it evaluates to a truthy value, or gives up. */
    suspend fun awaitTruthy(expression: String, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val value = evaluate(
                "(function(){try{return !!($expression)}catch(e){return false}})()",
                timeoutMs = 4_000,
            )
            if (value == "true") return true
            kotlinx.coroutines.delay(120)
        }
        return false
    }

    private fun awaitCreated(timeoutMs: Long): Boolean {
        if (created) return true
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(createMonitor) {
            while (!created) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) return false
                runCatching { createMonitor.wait(minOf(remaining, 100L)) }
            }
        }
        return true
    }

    private suspend fun <T> await(future: CompletableFuture<T>, timeoutMs: Long): T? =
        withContext(Dispatchers.IO) {
            runCatching { future.get(timeoutMs, TimeUnit.MILLISECONDS) }.getOrNull()
        }

    private fun <T> onAwt(block: () -> T?): T? {
        if (SwingUtilities.isEventDispatchThread()) return block()
        var result: T? = null
        runCatching { SwingUtilities.invokeAndWait { result = block() } }
            .onFailure { AppLogger.warning(tag, "AWT call failed: ${it::class.simpleName}: ${it.message}") }
        return result
    }
}
