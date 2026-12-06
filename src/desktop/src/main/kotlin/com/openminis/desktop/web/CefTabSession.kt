package com.openminis.desktop.web

import com.openminis.app.browser.BrowserUseManager
import com.openminis.app.browser.TabRenderer
import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.cef.CefClient
import org.cef.browser.CefBrowser
import org.cef.browser.CefDevToolsClient
import org.cef.network.CefCookie
import org.cef.network.CefCookieManager
import org.json.JSONObject
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Container
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.SwingUtilities

/**
 * One tab's Chromium browser: the unit of ownership M2 introduces.
 *
 * `BrowserTabPool` creates one session per `Tab`, so the browser outlives a
 * mount/unmount of the view — switching tabs hands a *different* AWT component
 * to the `SwingPanel` instead of closing and recreating Chromium. The agent side
 * (`CefBrowserEngine`) talks to the same object, so a `browser_use` call and the
 * visible view are always acting on the same page.
 *
 * ## Why every browser is windowed (and why agent tabs still work)
 *
 * `docs/BROWSER-DESIGN.md` planned off-screen (OSR) browsers for agent tabs.
 * JCEF 152's OSR path is OpenGL-only: `CefBrowserOsr`/`CefRenderer` reference
 * `com.jogamp.opengl.**`, `CefBrowserOsr`'s constructor calls `createGLCanvas()`,
 * and `CefBrowserOsr.onPaint` *returns immediately* when the `GLCanvas` has no
 * live `GLContext` — so the `CefRenderHandler` (and its `onPaint` buffer) can
 * never deliver a frame without JOGL, a realized canvas and a working GL driver.
 * jcefmaven 152.0.6 does not ship JOGL, and adding it would make agent tabs fail
 * on exactly the machines this app must survive (RDP, VMs, no GPU driver).
 *
 * So: every tab gets a normal windowed `CefBrowserWr`, and an *agent* tab is
 * simply one whose component is never handed to a `SwingPanel`. Pixels come from
 * CDP `Page.captureScreenshot` (the renderer's own compositor, works for a
 * browser that is not on screen), with an AWT re-paint as the fallback. That
 * keeps the ownership model the design asked for (one browser per tab, no
 * recreate on switch) without depending on a GL context.
 *
 * Everything here is main-thread-safe: native browser creation/close runs on the
 * AWT event thread, all page work goes through the devtools channel and is
 * suspending.
 */
class CefTabSession(
    val manager: BrowserUseManager,
    @Volatile var tabId: Int,
    @Volatile var callbacks: Callbacks = Callbacks.NONE,
) {

    /** Where this session reports downloads and renderer death. */
    interface Callbacks {
        fun onDownloadStart(fileName: String) {}
        fun onDownloadProgress(fileName: String, percent: Int) {}
        fun onDownloadDone(fileName: String, path: String) {}
        fun onRendererGone(reason: String) {}

        companion object {
            val NONE: Callbacks = object : Callbacks {}
        }
    }

    /** Default viewport for a tab nobody is looking at. */
    var viewportWidth: Int = 1280
    var viewportHeight: Int = 800

    /** Set when this tab was opened by the agent rather than by the UI. */
    @Volatile
    var agentOwned: Boolean = false

    @Volatile
    private var client: CefClient? = null

    @Volatile
    private var browser: CefBrowser? = null

    @Volatile
    private var devTools: CefDevToolsClient? = null

    /** Guards [browser], [client] and [devTools] creation and teardown. */
    private val stateLock = Any()

    private val loadMonitor = Object()

    @Volatile
    private var loading = false

    /** Monotonic counters so "wait for the load this call started" has no race. */
    private var loadStartSeq = 0
    private var loadEndSeq = 0

    @Volatile
    private var lastLoadEndAt = 0L

    @Volatile
    private var lastLoadUrl = ""

    @Volatile
    private var closed = false

    /** Flipped by [CefRuntime.PageEvents.onBrowserCreated]. */
    @Volatile
    private var created = false

    /**
     * [created] as Compose state (v0.8.5).
     *
     * `component()` can legitimately return null while CEF is still building the
     * browser (`onAfterCreated` has not run yet). A composable that remembered
     * that null showed "this tab has no browser yet" for the life of the screen —
     * closing and reopening the dock did not help, because the browser *was*
     * created later, quietly. The UI keys its mount effect on this instead.
     */
    private val _createdState = MutableStateFlow(false)
    val createdState: StateFlow<Boolean> = _createdState.asStateFlow()

    private val createMonitor = Object()

    /** A cookie / download / CDP request needs the browser alive. */
    private fun events(): CefRuntime.PageEvents = object : CefRuntime.PageEvents {
        override fun onAddressChanged(url: String) {
            manager.publishUrl(url)
        }

        override fun onTitleChanged(title: String) {
            manager.publishTitle(title)
        }

        override fun onLoadingStateChanged(isLoading: Boolean, canGoBack: Boolean, canGoForward: Boolean) {
            synchronized(loadMonitor) {
                if (isLoading && !loading) loadStartSeq++
                loading = isLoading
                loadMonitor.notifyAll()
            }
            manager.publishNavState(isLoading, canGoBack, canGoForward)
        }

        override fun onLoadFinished(url: String, httpStatusCode: Int) {
            synchronized(loadMonitor) {
                loading = false
                loadEndSeq++
                lastLoadEndAt = System.currentTimeMillis()
                lastLoadUrl = url
                loadMonitor.notifyAll()
            }
            if (url.isNotBlank()) manager.publishUrl(url)
        }

        override fun onBrowserCreated() {
            created = true
            _createdState.value = true
            synchronized(createMonitor) { createMonitor.notifyAll() }
        }

        override fun onBrowserClosed() {
            created = false
            _createdState.value = false
            synchronized(stateLock) {
                browser = null
                val served = client
                client = null
                devTools = null
                served?.let { runCatching { it.dispose() } }
            }
        }

        override fun onRenderProcessTerminated(status: String, exitCode: Int, url: String) {
            manager.isRendererDead = true
            synchronized(loadMonitor) {
                loading = false
                loadEndSeq++
                loadMonitor.notifyAll()
            }
            AppLogger.error(TAG, "jcef: renderer of tab $tabId died: $status (exit $exitCode) on $url")
            callbacks.onRendererGone("renderer $status (exit $exitCode)")
        }

        override fun onDownloadBeforeDownload(
            suggestedName: String,
            url: String,
            mimeType: String,
            totalBytes: Long,
        ): File? {
            val target = downloadTarget(suggestedName)
            AppLogger.info(TAG, "jcef: download ${target.name} from $url")
            callbacks.onDownloadStart(target.name)
            return target
        }

        override fun onDownloadProgress(
            fileName: String,
            percent: Int,
            path: String,
            isComplete: Boolean,
            isCanceled: Boolean,
        ) {
            when {
                isCanceled -> callbacks.onDownloadDone(fileName, path)
                isComplete -> callbacks.onDownloadDone(fileName, path)
                else -> callbacks.onDownloadProgress(fileName, percent)
            }
        }
    }

    // -- lifecycle ------------------------------------------------------------

    /**
     * The browser of this tab, created on first use.
     *
     * Null when Chromium is unavailable — callers turn that into a readable
     * error instead of pretending to browse.
     */
    fun ensureBrowser(startUrl: String? = null): CefBrowser? {
        if (closed) return null
        browser?.let { return it }
        if (!CefRuntime.isAvailable) return null
        return synchronized(stateLock) { createLocked(startUrl) }
    }

    private fun createLocked(startUrl: String?): CefBrowser? {
        browser?.let { return it }
        if (closed) return null
        val url = startUrl ?: manager.currentURL.value.ifBlank { ABOUT_BLANK }
        return try {
            val created = onAwt {
                val newClient = CefRuntime.createClient(events()) ?: return@onAwt null
                val cefBrowser = try {
                    // windowed: isTransparent = false, isOffscreenRendered = false
                    newClient.createBrowser(url, false, false)
                } catch (t: Throwable) {
                    runCatching { newClient.dispose() }
                    throw t
                }
                client = newClient
                cefBrowser
            }
            if (created == null) {
                AppLogger.error(TAG, "jcef: no client available for tab $tabId")
                return null
            }
            installRenderer(created)
            browser = created
            // CEF creates the browser asynchronously: until onAfterCreated,
            // getDevToolsClient() is null and a load has nowhere to land.
            if (!SwingUtilities.isEventDispatchThread()) awaitCreated(5_000)
            AppLogger.info(TAG, "jcef: tab $tabId opened at $url")
            created
        } catch (t: Throwable) {
            // Chromium can refuse a browser for reasons outside our control
            // (native init raced a shutdown, out of handles). The tab keeps its
            // state and the caller reports the failure.
            AppLogger.error(TAG, "jcef: createBrowser failed for tab $tabId: ${t::class.simpleName}: ${t.message}")
            null
        }
    }

    /**
     * The AWT component to mount; null when Chromium is not up *yet*.
     *
     * Blocking by nature (it creates the browser on the EDT and waits for
     * `onAfterCreated`): call it from [Dispatchers.IO], never from composition.
     * Prefer [attachTo], which never hands the composition a null.
     */
    fun component(): Component? {
        val created = ensureBrowser() ?: return null
        return onAwt { runCatching { created.uiComponent }.getOrNull() }
    }

    /**
     * Attaches this tab's Chromium component to [host] — a stable Swing wrapper
     * the composition owns and mounts immediately (v0.8.5).
     *
     * Returns true when the browser is live and its component is in [host]. The
     * wrapper exists before Chromium does, so the composition never receives a
     * null component to remember: a browser created a second later just appears
     * in the panel that is already on screen.
     *
     * Call from [Dispatchers.IO]: with no browser yet this creates one (on the
     * EDT, blocking this thread until CEF reports it).
     */
    fun attachTo(host: Container): Boolean {
        val browser = ensureBrowser() ?: return false
        return onAwt {
            val component = runCatching { browser.uiComponent }.getOrNull()
            if (component == null) {
                false
            } else {
                if (component.parent !== host) {
                    runCatching { (component.parent as? Container)?.remove(component) }
                    host.removeAll()
                    host.add(component, BorderLayout.CENTER)
                    host.revalidate()
                    host.repaint()
                }
                true
            }
        } ?: false
    }

    /** Unparents the browser component from [host]; the page stays alive. */
    fun detachFrom(host: Component) {
        onAwt {
            val container = host as? Container
            if (container != null) {
                container.components.toList().forEach { releaseComponent(it) }
                container.removeAll()
                container.revalidate()
                container.repaint()
            }
            true
        }
    }

    /**
     * Throws the current browser away and builds a fresh one.
     *
     * This is the "crashed renderer" path: JCEF keeps the `CefBrowser` object of a
     * dead renderer (its component paints nothing), so re-mounting it can never
     * recover. Closing and recreating does, and the tab keeps its id and its pool
     * slot — the page URL comes back from `manager.currentURL`.
     */
    fun recreate(): Boolean {
        if (closed) return false
        onAwt {
            val current = synchronized(stateLock) {
                val b = browser
                browser = null
                devTools = null
                b
            }
            current?.let {
                runCatching { (it.uiComponent?.parent as? Container)?.remove(it.uiComponent) }
                runCatching { it.close(true) }
            }
            synchronized(stateLock) {
                client?.let { served -> runCatching { served.dispose() } }
                client = null
            }
            created = false
            _createdState.value = false
            true
        }
        manager.isRendererDead = false
        AppLogger.info(TAG, "jcef: recreating the browser of tab $tabId")
        return ensureBrowser() != null
    }

    /** Detach the component from whatever Swing container still holds it. */
    fun releaseComponent(component: Component?) {
        component ?: return
        onAwt {
            runCatching {
                (component.parent as? Container)?.remove(component)
            }
        }
    }

    /** The live browser, without creating one. */
    fun browserOrNull(): CefBrowser? = browser

    fun url(): String = runCatching { browser?.url }.getOrNull() ?: manager.currentURL.value

    fun close() {
        closed = true
        _createdState.value = false
        onAwt {
            val current = synchronized(stateLock) {
                val b = browser
                browser = null
                devTools = null
                b
            }
            if (current == null) {
                synchronized(stateLock) {
                    client?.let { runCatching { it.dispose() } }
                    client = null
                }
                return@onAwt
            }
            runCatching { (current.uiComponent?.parent as? Container)?.remove(current.uiComponent) }
            runCatching { current.close(true) }
                .onFailure {
                    AppLogger.warning(TAG, "jcef: close failed for tab $tabId: ${it.message}")
                    synchronized(stateLock) {
                        client?.let { served -> runCatching { served.dispose() } }
                        client = null
                    }
                }
        }
        manager.renderer = null
        CefTabs.forget(this)
    }

    /** The toolbar / `BrowserUseManager` navigation contract. */
    private fun installRenderer(cefBrowser: CefBrowser) {
        manager.renderer = object : TabRenderer {
            override fun loadURL(url: String) {
                guarded { cefBrowser.loadURL(url) }
            }

            override fun stopLoading() {
                guarded { cefBrowser.stopLoad() }
            }

            override fun reload() {
                guarded { cefBrowser.reload() }
            }

            override fun goBack() {
                guarded { cefBrowser.goBack() }
            }

            override fun goForward() {
                guarded { cefBrowser.goForward() }
            }

            override fun clearCache() {
                guarded { cefBrowser.reloadIgnoreCache() }
                guarded { CefCookieManager.getGlobalManager()?.deleteCookies(null, null) }
            }
        }
    }

    // -- navigation -----------------------------------------------------------

    /** Loads [url] and waits for the resulting load to finish (bounded). */
    suspend fun navigate(url: String, timeoutMs: Long = 30_000): LoadOutcome {
        val cefBrowser = ensureBrowser()
            ?: return LoadOutcome(false, false, "no browser (Chromium unavailable)")
        val token = loadToken()
        runCatching { cefBrowser.loadURL(url) }
            .onFailure { return LoadOutcome(false, false, "loadURL failed: ${it.message}") }
        manager.publishUrl(url)
        val settled = withContext(Dispatchers.IO) { awaitLoadAfter(token, timeoutMs) }
        return LoadOutcome(true, settled, if (settled) "" else "load did not finish within ${timeoutMs}ms")
    }

    suspend fun goBack(timeoutMs: Long = 15_000): LoadOutcome {
        val cefBrowser = ensureBrowser() ?: return LoadOutcome(false, false, "no browser")
        if (!runCatching { cefBrowser.canGoBack() }.getOrDefault(false)) {
            return LoadOutcome(false, true, "no history entry to go back to")
        }
        val token = loadToken()
        runCatching { cefBrowser.goBack() }
        val settled = withContext(Dispatchers.IO) { awaitLoadAfter(token, timeoutMs) }
        return LoadOutcome(true, settled, if (settled) "" else "back navigation did not settle")
    }

    suspend fun goForward(timeoutMs: Long = 15_000): LoadOutcome {
        val cefBrowser = ensureBrowser() ?: return LoadOutcome(false, false, "no browser")
        if (!runCatching { cefBrowser.canGoForward() }.getOrDefault(false)) {
            return LoadOutcome(false, true, "no history entry to go forward to")
        }
        val token = loadToken()
        runCatching { cefBrowser.goForward() }
        val settled = withContext(Dispatchers.IO) { awaitLoadAfter(token, timeoutMs) }
        return LoadOutcome(true, settled, if (settled) "" else "forward navigation did not settle")
    }

    suspend fun reload(timeoutMs: Long = 30_000): LoadOutcome {
        val cefBrowser = ensureBrowser() ?: return LoadOutcome(false, false, "no browser")
        val token = loadToken()
        runCatching { cefBrowser.reload() }
        val settled = withContext(Dispatchers.IO) { awaitLoadAfter(token, timeoutMs) }
        return LoadOutcome(true, settled, if (settled) "" else "reload did not settle")
    }

    data class LoadOutcome(val started: Boolean, val settled: Boolean, val detail: String)

    private fun loadToken(): Int = synchronized(loadMonitor) { loadEndSeq }

    /** Waits until a load *end* newer than [token] arrives. */
    private fun awaitLoadAfter(token: Int, timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        synchronized(loadMonitor) {
            while (loadEndSeq <= token) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) return false
                runCatching { loadMonitor.wait(minOf(remaining, 200L)) }
            }
            return true
        }
    }

    // -- devtools (CDP) -------------------------------------------------------

    /** Waits (bounded) for CEF's `onAfterCreated` for this browser. */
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

    private fun devToolsClient(): CefDevToolsClient? {
        devTools?.let { if (!it.isClosed) return it }
        val cefBrowser = browser ?: return null
        val created = runCatching { cefBrowser.devToolsClient }.getOrNull() ?: return null
        devTools = created
        return created
    }

    /**
     * One CDP method call. `null` means "no devtools channel" (Chromium not up,
     * browser closed, or the call timed out) — never an exception the caller has
     * to distinguish from a page error.
     */
    suspend fun cdp(method: String, params: JSONObject? = null, timeoutMs: Long = 15_000): JSONObject? {
        // A brand-new browser answers "client is closed" for its first few
        // milliseconds; retrying beats reporting a failure for a page that is
        // simply still starting.
        val client = devToolsClient() ?: withContext(Dispatchers.IO) {
            val deadline = System.currentTimeMillis() + DEVTOOLS_WAIT_MS
            var found: CefDevToolsClient? = null
            while (found == null && System.currentTimeMillis() < deadline) {
                awaitCreated(200)
                found = devToolsClient()
                if (found == null) Thread.sleep(50)
            }
            found
        } ?: return null
        val body = params?.toString()
        val future = runCatching { client.executeDevToolsMethod(method, body) }.getOrNull() ?: return null
        val raw = await(future, timeoutMs) ?: return null
        return runCatching { JSONObject(raw) }.getOrElse { JSONObject().put("__raw", raw) }
    }

    /** Result of one `Runtime.evaluate`. */
    data class EvalResult(
        val ok: Boolean,
        val text: String?,
        val json: String?,
        val error: String?,
    )

    /**
     * Evaluates [expression] in the page and returns whatever it produced.
     *
     * `Runtime.evaluate` is the only two-way JS channel JCEF exposes:
     * `CefBrowser.executeJavaScript(code, url, line)` is fire-and-forget (no
     * return value, no exception), so a `browser_use` action could never read a
     * result through it. With `returnByValue` the CDP call hands back a JSON
     * value; injected scripts return a JSON *string*, which lands in [EvalResult.text].
     */
    suspend fun evaluate(
        expression: String,
        timeoutMs: Long = 20_000,
        awaitPromise: Boolean = false,
    ): EvalResult {
        if (closed) return EvalResult(false, null, null, "tab is closed")
        if (ensureBrowser() == null) return EvalResult(false, null, null, "no browser (Chromium unavailable)")
        val params = JSONObject()
            .put("expression", expression)
            .put("returnByValue", true)
            .put("awaitPromise", awaitPromise)
            .put("userGesture", true)
            .put("allowUnsafeEvalBlockedByCSP", true)
        val response = cdp("Runtime.evaluate", params, timeoutMs)
            ?: return EvalResult(false, null, null, "devtools channel unavailable (the page did not answer in ${timeoutMs}ms)")

        response.optJSONObject("exceptionDetails")?.let { details ->
            val text = details.optJSONObject("exception")?.optString("description")
                ?: details.optString("text")
            return EvalResult(false, null, null, text?.ifBlank { "script threw" } ?: "script threw")
        }
        val result = response.optJSONObject("result")
            ?: return EvalResult(false, null, null, "devtools returned no result: ${response.toString().take(200)}")
        val type = result.optString("type")
        if (type == "undefined") return EvalResult(true, null, null, null)
        if (type == "object" && result.isNull("value")) {
            // returnByValue can still miss exotic objects; fall back to the description.
            return EvalResult(true, result.optString("description"), null, null)
        }
        val value = result.opt("value")
        val text = when (value) {
            null, JSONObject.NULL -> null
            is String -> value
            else -> value.toString()
        }
        return EvalResult(true, text, if (value is String) null else text, null)
    }

    /**
     * Runs an injected script body ([InjectedScripts]) with `__a` = [args] and
     * parses the JSON it returns. Null when the script failed or the channel was
     * unavailable; [lastScriptError] then says why.
     */
    @Volatile
    var lastScriptError: String? = null

    suspend fun runScript(
        body: String,
        args: JSONObject = JSONObject(),
        timeoutMs: Long = 20_000,
        async: Boolean = false,
    ): JSONObject? {
        val expression = if (async) {
            InjectedScripts.callAsync(body, args)
        } else {
            InjectedScripts.call(body, args)
        }
        val result = evaluate(expression, timeoutMs, awaitPromise = async)
        if (!result.ok) {
            lastScriptError = result.error ?: "script failed"
            return null
        }
        val raw = result.text ?: return JSONObject()
        val parsed = runCatching { JSONObject(raw) }.getOrElse {
            // A script that returned a bare scalar (rare) is wrapped so callers
            // always see an object.
            runCatching { JSONObject().put("value", raw) }.getOrNull()
        }
        parsed?.optString("__error")?.takeIf { it.isNotBlank() }?.let {
            lastScriptError = it
            return null
        }
        lastScriptError = null
        return parsed
    }

    // -- pixels ---------------------------------------------------------------

    /** One captured frame, before it is turned into a file. */
    data class Capture(val image: BufferedImage, val via: String)

    /**
     * Captures the page.
     *
     * Order of attempts:
     *  1. CDP `Page.captureScreenshot` — the renderer's compositor, works for a
     *     browser that is not on screen and can capture beyond the viewport.
     *  2. `CefBrowser.createScreenshot(true)` — only the OSR implementation
     *     supports it; a windowed browser throws
     *     `UnsupportedOperationException("Unsupported for windowed rendering")`.
     *  3. A re-paint of the AWT component (works when the tab is mounted).
     */
    suspend fun capture(fullPage: Boolean = false, timeoutMs: Long = 25_000): Capture? {
        val cefBrowser = ensureBrowser() ?: return null

        cdpScreenshot(fullPage, timeoutMs)?.let { return Capture(it, "cdp") }

        val native = runCatching { cefBrowser.createScreenshot(true) }.getOrNull()
        if (native != null) {
            await(native, timeoutMs)?.let { if (!isBlankFrame(it)) return Capture(it, "createScreenshot") }
        }

        val painted = paintComponent()
        if (painted != null && !isBlankFrame(painted)) return Capture(painted, "awt")
        return null
    }

    private suspend fun cdpScreenshot(fullPage: Boolean, timeoutMs: Long): BufferedImage? {
        val metrics = cdp("Page.getLayoutMetrics", timeoutMs = timeoutMs)
        val viewport = metrics?.optJSONObject("cssLayoutViewport")
        val content = metrics?.optJSONObject("cssContentSize")
        val width = (content?.optInt("width") ?: 0).takeIf { it > 0 }
            ?: (viewport?.optInt("clientWidth") ?: 0).takeIf { it > 0 }
            ?: viewportWidth
        val viewportHeightUsed = (viewport?.optInt("clientHeight") ?: 0).takeIf { it > 0 } ?: viewportHeight
        val height = if (fullPage) {
            (content?.optInt("height") ?: 0).coerceAtLeast(viewportHeightUsed)
        } else {
            viewportHeightUsed
        }
        val clip = JSONObject()
            .put("x", 0)
            .put("y", 0)
            .put("width", width.coerceAtLeast(1))
            .put("height", height.coerceAtLeast(1))
            .put("scale", 1)
        val params = JSONObject()
            .put("format", "png")
            .put("fromSurface", true)
            .put("captureBeyondViewport", fullPage)
            .put("clip", clip)
        val response = cdp("Page.captureScreenshot", params, timeoutMs) ?: return null
        val data = response.optString("data").takeIf { it.isNotBlank() } ?: return null
        val bytes = runCatching { Base64.getDecoder().decode(data) }.getOrNull() ?: return null
        return runCatching { ImageIO.read(bytes.inputStream()) }.getOrNull()
    }

    private fun paintComponent(): BufferedImage? {
        val cefBrowser = browser ?: return null
        return onAwt {
            runCatching {
                val component = cefBrowser.uiComponent ?: return@runCatching null
                val w = component.width
                val h = component.height
                if (w <= 0 || h <= 0) return@runCatching null
                val image = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
                val g = image.createGraphics()
                try {
                    component.paint(g)
                } finally {
                    g.dispose()
                }
                image
            }.getOrNull()
        }
    }

    /** A frame of a single flat colour means the renderer had not painted yet. */
    private fun isBlankFrame(image: BufferedImage): Boolean {
        if (image.width <= 1 || image.height <= 1) return true
        val first = image.getRGB(0, 0)
        var x = 0
        while (x < image.width) {
            var y = 0
            while (y < image.height) {
                if (image.getRGB(x, y) != first) return false
                y += maxOf(1, image.height / 16)
            }
            x += maxOf(1, image.width / 16)
        }
        return true
    }

    // -- viewport / user agent ------------------------------------------------

    /** `set_viewport`: override the CSS viewport through CDP. */
    suspend fun setViewport(width: Int, height: Int, reset: Boolean = false): String {
        ensureBrowser() ?: return "no browser (Chromium unavailable)"
        if (reset) {
            cdp("Emulation.clearDeviceMetricsOverride", JSONObject(), 8_000)
            viewportWidth = 1280
            viewportHeight = 800
            return "viewport override cleared (back to the window size)"
        }
        val w = width.coerceIn(200, 4000)
        val h = height.coerceIn(200, 4000)
        val params = JSONObject()
            .put("width", w)
            .put("height", h)
            .put("deviceScaleFactor", 1)
            .put("mobile", false)
        val response = cdp("Emulation.setDeviceMetricsOverride", params, 8_000)
        viewportWidth = w
        viewportHeight = h
        return if (response == null) {
            "viewport requested (${w}x$h) but the page did not acknowledge the override"
        } else {
            "viewport set to ${w}x$h"
        }
    }

    fun setUserAgent(ua: String?) {
        CefRuntime.setUserAgent(ua)
    }

    // -- cookies --------------------------------------------------------------

    /** Lists cookies visible to the current page (or all, when [url] is null). */
    suspend fun cookies(url: String?, keyword: String?, fuzzy: Boolean): List<String> =
        withContext(Dispatchers.IO) {
            val manager = CefCookieManager.getGlobalManager() ?: return@withContext emptyList()
            val out = java.util.Collections.synchronizedList(mutableListOf<String>())
            val visitor = org.cef.callback.CefCookieVisitor { cookie, _, _, _ ->
                if (cookie != null) {
                    val matches = keyword.isNullOrBlank() || if (fuzzy) {
                        cookie.name.contains(keyword, ignoreCase = true)
                    } else {
                        cookie.name.equals(keyword, ignoreCase = true)
                    }
                    if (matches) {
                        val expires = if (cookie.hasExpires && cookie.expires != null) {
                            cookie.expires.toInstant().toString()
                        } else {
                            "session"
                        }
                        out.add(
                            "${cookie.name}=${cookie.value}; domain=${cookie.domain}; path=${cookie.path}" +
                                "; secure=${cookie.secure}; httpOnly=${cookie.httponly}; expires=$expires",
                        )
                    }
                }
                out.size < MAX_COOKIES
            }
            runCatching {
                if (url.isNullOrBlank()) manager.visitAllCookies(visitor)
                else manager.visitUrlCookies(url, true, visitor)
            }.onFailure { AppLogger.warning(TAG, "cookie read failed: ${it.message}") }
            // The visitor runs on CEF's thread; give it a moment to drain.
            val deadline = System.currentTimeMillis() + 3_000
            while (out.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(50)
            out.toList()
        }

    /** Writes one cookie; returns a human-readable outcome. */
    suspend fun setCookie(
        url: String,
        name: String,
        value: String,
        domain: String?,
        path: String,
        secure: Boolean,
        httpOnly: Boolean,
        expires: java.util.Date?,
    ): Boolean = withContext(Dispatchers.IO) {
        val manager = CefCookieManager.getGlobalManager() ?: return@withContext false
        val host = domain?.takeIf { it.isNotBlank() }
            ?: runCatching { java.net.URI(url).host }.getOrNull()
            ?: ""
        val cookie = CefCookie(
            name,
            value,
            domain?.takeIf { it.isNotBlank() } ?: host,
            path.ifBlank { "/" },
            secure,
            httpOnly,
            java.util.Date(),
            java.util.Date(),
            expires != null,
            expires,
        )
        runCatching { manager.setCookie(url, cookie) }
            .onFailure { AppLogger.warning(TAG, "cookie write failed: ${it.message}") }
            .getOrDefault(false)
    }

    suspend fun deleteCookies(url: String?, name: String?): Boolean = withContext(Dispatchers.IO) {
        val manager = CefCookieManager.getGlobalManager() ?: return@withContext false
        runCatching { manager.deleteCookies(url, name) }.getOrDefault(false)
    }

    // -- helpers --------------------------------------------------------------

    private fun downloadTarget(suggestedName: String): File {
        val dir = AppPaths.downloads
        runCatching { java.nio.file.Files.createDirectories(dir) }
        val safe = suggestedName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "download" }
        var candidate = dir.resolve(safe)
        var index = 1
        while (java.nio.file.Files.exists(candidate)) {
            val dot = safe.lastIndexOf('.')
            val renamed = if (dot > 0) {
                safe.substring(0, dot) + " ($index)" + safe.substring(dot)
            } else {
                "$safe ($index)"
            }
            candidate = dir.resolve(renamed)
            index++
        }
        return candidate.toFile()
    }

    private suspend fun <T> await(future: CompletableFuture<T>, timeoutMs: Long): T? =
        withContext(Dispatchers.IO) {
            runCatching { future.get(timeoutMs, TimeUnit.MILLISECONDS) }.getOrNull()
        }

    private inline fun guarded(block: () -> Unit) {
        runCatching(block).onFailure {
            AppLogger.warning(TAG, "jcef: browser call failed on tab $tabId: ${it.message}")
        }
    }

    private fun <T> onAwt(block: () -> T?): T? {
        if (SwingUtilities.isEventDispatchThread()) return block()
        var result: T? = null
        runCatching { SwingUtilities.invokeAndWait { result = block() } }
            .onFailure { AppLogger.warning(TAG, "jcef: AWT call failed: ${it::class.simpleName}: ${it.message}") }
        return result
    }

    /** PNG bytes for the screenshot file. */
    fun encodePng(image: BufferedImage): ByteArray {
        val out = ByteArrayOutputStream()
        ImageIO.write(image, "png", out)
        return out.toByteArray()
    }

    /** JPEG bytes for the vision payload of `BrowserActionResult.base64Image`. */
    fun encodeJpeg(image: BufferedImage): ByteArray {
        val rgb = if (image.type == BufferedImage.TYPE_INT_RGB) {
            image
        } else {
            BufferedImage(image.width, image.height, BufferedImage.TYPE_INT_RGB).also { target ->
                target.createGraphics().let { g ->
                    g.drawImage(image, 0, 0, java.awt.Color.WHITE, null)
                    g.dispose()
                }
            }
        }
        val out = ByteArrayOutputStream()
        ImageIO.write(rgb, "jpg", out)
        return out.toByteArray()
    }

    companion object {
        private const val TAG = "CefTab"
        private const val ABOUT_BLANK = "about:blank"
        private const val MAX_COOKIES = 200
        private const val DEVTOOLS_WAIT_MS = 4_000L
    }
}
