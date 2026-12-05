package com.openminis.desktop.web

import android.graphics.Bitmap
import com.openminis.app.browser.BrowserAction
import com.openminis.app.browser.BrowserActionInput
import com.openminis.app.browser.BrowserActionResult
import com.openminis.app.browser.BrowserUseManager
import com.openminis.app.browser.UserAgentProfile
import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import org.json.JSONArray
import org.json.JSONObject
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Date

/**
 * The real renderer behind `browser_use` on Windows (milestone M2).
 *
 * Installed once at startup into `BrowserUseManager.engine` / `snapshotter`;
 * every action is answered by the tab's own Chromium browser (see
 * [CefTabSession] and [CefTabs]). Three mechanisms are used, and which one each
 * action takes is a deliberate choice:
 *
 * **Native** (`org.cef.browser.CefBrowser`) — navigation (`loadURL`, `goBack`,
 * `goForward`, `reload`, `stopLoad`), the tab's AWT component, `url`, `close`.
 *
 * **CDP** (`CefBrowser.getDevToolsClient().executeDevToolsMethod`) — everything
 * that has to return a value or synthesise input, because JCEF offers no other
 * two-way channel: `Runtime.evaluate` for all page JS, `Input.dispatchMouseEvent`
 * / `Input.insertText` for click/type fallbacks, `Page.captureScreenshot` for
 * pixels, `Emulation.setDeviceMetricsOverride` for `set_viewport`,
 * `Page.getLayoutMetrics` for the page box. `CefBrowser.executeJavaScript(code,
 * url, line)` exists but is fire-and-forget — it cannot carry a result back, so
 * it is only used to *fire* a script whose effect needs no reply.
 *
 * **CefCookieManager** — `get_cookies` / `set_cookies`, so the cookie jar is the
 * same one the pages use (CDP `Network.*` would bypass the browser's store).
 *
 * Nothing here returns "not supported": every value of [BrowserAction] has an
 * implementation. Where an action cannot do something (a screenshot of a page
 * whose renderer just died, `type` without a focused element) it returns an
 * error that says exactly what was wrong with the page, not with the engine.
 */
object CefBrowserEngine {

    private const val TAG = "CefBrowserEngine"

    /** Wires the engine into [BrowserUseManager]; idempotent. */
    fun install() {
        BrowserUseManager.engine = { input, manager -> execute(input, manager) }
        BrowserUseManager.snapshotter = { manager -> snapshot(manager) }
        AppLogger.info(TAG, "browser_use renderer installed (JCEF)")
    }

    private suspend fun execute(input: BrowserActionInput, manager: BrowserUseManager): BrowserActionResult {
        if (!CefRuntime.isAvailable) {
            val reason = CefRuntime.failureReason ?: (CefRuntime.phase.value as? CefRuntime.Phase.Starting)?.message
            return BrowserActionResult.error(
                "the embedded Chromium is not running on this machine" +
                    (reason?.let { " ($it)" } ?: "") +
                    "; the browser cannot perform '${input.action.value}'. " +
                    "The app itself is fine — open the page with your system browser instead.",
            )
        }

        // A renderer that died leaves a browser that looks alive and answers
        // nothing. Drop it and let the next line create a fresh one.
        if (manager.isRendererDead) {
            AppLogger.warning(TAG, "recreating the browser of a tab whose renderer died")
            CefTabs.close(manager)
            manager.isRendererDead = false
        }

        val session = CefTabs.ensure(manager, agentOwned = input.action.opensNewPage)
        if (session.ensureBrowser() == null) {
            return BrowserActionResult.error(
                "the browser for this tab could not be created (Chromium is up but refused a new browser); " +
                    "try list_tabs and open a new tab",
            )
        }

        return try {
            when (input.action) {
                BrowserAction.NAVIGATE -> navigate(session, input)
                BrowserAction.SCREENSHOT -> screenshot(session, manager, input)
                BrowserAction.CLICK -> click(session, input)
                BrowserAction.TYPE -> type(session, input)
                BrowserAction.GET_TEXT -> getText(session)
                BrowserAction.SCROLL -> scroll(session, input)
                BrowserAction.GET_PAGE_INFO -> pageInfo(session)
                BrowserAction.EXECUTE_JS -> executeJs(session, input)
                BrowserAction.FIND_ELEMENTS -> findElements(session, input)
                BrowserAction.HOVER -> hover(session, input)
                BrowserAction.GET_READABLE -> getReadable(session)
                BrowserAction.SET_USER_AGENT -> setUserAgent(session, manager, input)
                BrowserAction.SET_VIEWPORT -> setViewport(session, input)
                BrowserAction.GET_BACKBONE -> getBackbone(session, input)
                BrowserAction.FETCH -> fetch(session, input)
                BrowserAction.NEW_TAB -> newTab(input)
                BrowserAction.CLOSE_TAB -> closeTab(session, manager, input)
                BrowserAction.LIST_TABS -> listTabs(manager)
                BrowserAction.GET_COOKIES -> getCookies(session, input)
                BrowserAction.SET_COOKIES -> setCookies(session, input)
                BrowserAction.SCROLL_AND_COLLECT -> scrollAndCollect(session, input)
                BrowserAction.WAIT_FOR_DOM_STABLE -> waitForDomStable(session, input)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            AppLogger.error(TAG, "action ${input.action.value} failed: ${t::class.simpleName}: ${t.message}")
            BrowserActionResult.error(
                "${input.action.value} failed: ${t::class.simpleName}: ${t.message ?: "no detail"}",
            )
        }
    }

    // ---------------------------------------------------------------- navigation

    private suspend fun navigate(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val raw = input.url?.trim().orEmpty()
        if (raw.isEmpty()) return BrowserActionResult.error("navigate needs a url")
        val url = normaliseUrl(raw)
        val timeout = (input.timeoutMs?.toLong() ?: 30_000L).coerceIn(1_000L, 120_000L)
        val outcome = session.navigate(url, timeout)
        if (!outcome.started) return BrowserActionResult.error("could not navigate to $url: ${outcome.detail}")

        val settled = outcome.settled
        val title = session.manager.pageTitle.value
        val text = buildString {
            append("Navigated to ").append(session.url())
            if (title.isNotBlank()) append(" — \"").append(title).append('"')
            if (!settled) {
                append("\n(the load had not finished after ").append(timeout).append("ms;")
                append(" the page may still be loading — use wait_for_dom_stable or get_text to check)")
            }
        }
        return BrowserActionResult(text = text, pageURL = session.url())
    }

    /** Adds the scheme a model usually omits; leaves every real scheme alone. */
    private fun normaliseUrl(raw: String): String {
        val lowered = raw.lowercase()
        if (lowered.startsWith("http://") || lowered.startsWith("https://") ||
            lowered.startsWith("about:") || lowered.startsWith("data:") ||
            lowered.startsWith("file:") || lowered.startsWith("chrome:") ||
            lowered.startsWith("minis:")
        ) {
            return raw
        }
        if (lowered.startsWith("localhost") || lowered.startsWith("127.0.0.1") ||
            lowered.startsWith("0.0.0.0") || lowered.startsWith("[::1]") ||
            lowered.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?.*"))
        ) {
            return "http://$raw"
        }
        return "https://$raw"
    }

    // ---------------------------------------------------------------- screenshots

    private suspend fun screenshot(
        session: CefTabSession,
        manager: BrowserUseManager,
        input: BrowserActionInput,
    ): BrowserActionResult {
        val capture = session.capture(fullPage = input.fullPage, timeoutMs = (input.timeoutMs?.toLong() ?: 25_000L))
            ?: return BrowserActionResult.error(
                "could not capture the page: the renderer returned no frame " +
                    "(a page that never painted, or a renderer that just died)",
            )
        val image = capture.image
        val png = session.encodePng(image)
        val dir = AppPaths.browser
        runCatching { Files.createDirectories(dir) }
        val name = "shot-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS")) + ".png"
        val file = dir.resolve(name).toFile()
        val saved = runCatching { file.writeBytes(png) }.isSuccess
        val jpeg = runCatching { session.encodeJpeg(image) }.getOrNull()
        val base64 = jpeg?.let { Base64.getEncoder().encodeToString(it) }
        AppLogger.info(TAG, "screenshot ${image.width}x${image.height} via ${capture.via} saved=$saved")
        return BrowserActionResult(
            text = "Screenshot of ${session.url()} (${image.width}x${image.height}, ${capture.via})" +
                if (saved) " saved to ${file.absolutePath}" else " (not written to disk: the browser folder is not writable)",
            base64Image = base64,
            imageFilePath = if (saved) file.absolutePath else null,
            pageURL = session.url(),
        )
    }

    private suspend fun snapshot(manager: BrowserUseManager): Bitmap? {
        if (!CefRuntime.isAvailable) return null
        val session = CefTabs.sessionFor(manager) ?: return null
        val capture = runCatching { session.capture(fullPage = false, timeoutMs = 8_000) }.getOrNull() ?: return null
        return runCatching { Bitmap.wrap(capture.image) }.getOrNull()
    }

    // ---------------------------------------------------------------- input

    private suspend fun click(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val selector = input.selector?.trim().orEmpty()
        val text = input.text?.trim().orEmpty()
        if (selector.isNotEmpty() || text.isNotEmpty()) {
            val resolution = resolveTarget(session, selector, text)
            if (resolution == null) {
                val what = if (selector.isNotEmpty()) "selector \"$selector\"" else "text \"$text\""
                return BrowserActionResult.error("nothing matched $what on ${session.url()}")
            }
            val clicked = session.runScript(
                CLICK_BODY,
                JSONObject().put("selector", resolution.first).put("index", resolution.second),
                timeoutMs = 20_000,
            )
            if (clicked == null) {
                // js click() can be refused (cross-origin frame, pointer-events).
                // Fall back to a real mouse event at the element's centre.
                val rect = lastRect
                if (rect == null) {
                    return BrowserActionResult.error(
                        "click failed: ${session.lastScriptError ?: "the element refused the click"}",
                    )
                }
                mouseClick(session, rect.first, rect.second)
                return BrowserActionResult(
                    text = "Clicked (mouse event at ${rect.first},${rect.second}) ${resolution.first} on ${session.url()}",
                    pageURL = session.url(),
                )
            }
            val desc = clicked.optString("description")
            val tag = clicked.optString("tag")
            val elText = clicked.optString("text")
            return BrowserActionResult(
                text = "Clicked" + (tag.takeIf { it.isNotBlank() }?.let { " <$it>" } ?: "") +
                    (elText.takeIf { it.isNotBlank() }?.let { " \"${it.take(120)}\"" } ?: "") +
                    (if (desc.isNotBlank()) " ($desc)" else "") +
                    " on ${session.url()}",
                pageURL = session.url(),
            )
        }

        val x = input.coordinateX
        val y = input.coordinateY
        if (x == null || y == null) {
            return BrowserActionResult.error(
                "click needs a selector, a text to match, or coordinate_x/coordinate_y",
            )
        }
        mouseClick(session, x, y)
        return BrowserActionResult(
            text = "Clicked at viewport coordinates ($x,$y) on ${session.url()}",
            pageURL = session.url(),
        )
    }

    /** Centre of the element the last [resolveTarget] found, for the mouse fallback. */
    private var lastRect: Pair<Int, Int>? = null

    /**
     * Turns a selector or a text query into `(selector, index)` that the click /
     * hover scripts can act on, and remembers its on-screen centre.
     */
    private suspend fun resolveTarget(
        session: CefTabSession,
        selector: String,
        text: String,
    ): Pair<String, Int>? {
        lastRect = null
        val args = JSONObject()
            .put("selector", selector)
            .put("text", text)
            .put("limit", 20)
        val found = session.runScript(InjectedScripts.findElements, args) ?: return null
        val elements = found.optJSONArray("elements") ?: return null
        if (elements.length() == 0) return null
        val first = elements.optJSONObject(0) ?: return null
        val resolved = first.optString("selector").ifBlank { selector }
        val rect = first.optJSONObject("rect")
        if (rect != null) {
            lastRect = Pair(
                rect.optInt("x") + rect.optInt("width") / 2,
                rect.optInt("y") + rect.optInt("height") / 2,
            )
        }
        // The caller may also have asked for a specific element by index.
        return Pair(resolved, 0)
    }

    private suspend fun mouseClick(session: CefTabSession, x: Int, y: Int) {
        val base = JSONObject()
            .put("x", x)
            .put("y", y)
            .put("button", "left")
            .put("buttons", 1)
            .put("clickCount", 1)
        session.cdp("Input.dispatchMouseEvent", JSONObject(base.toString()).put("type", "mouseMoved").put("buttons", 0), 8_000)
        session.cdp("Input.dispatchMouseEvent", JSONObject(base.toString()).put("type", "mousePressed"), 8_000)
        session.cdp("Input.dispatchMouseEvent", JSONObject(base.toString()).put("type", "mouseReleased"), 8_000)
    }

    private suspend fun type(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val value = input.text ?: return BrowserActionResult.error("type needs the text to type")
        val selector = input.selector?.trim().orEmpty()
        if (selector.isNotEmpty()) {
            val result = session.runScript(
                TYPE_BODY,
                JSONObject().put("selector", selector).put("text", value),
                20_000,
            ) ?: return BrowserActionResult.error(
                "type failed on \"$selector\": ${session.lastScriptError ?: "the field could not be filled"}",
            )
            val problem = result.optString("error")
            if (problem.isNotBlank()) return BrowserActionResult.error("type failed on \"$selector\": $problem")
            return BrowserActionResult(
                text = "Typed ${value.length} character(s) into $selector on ${session.url()}",
                pageURL = session.url(),
            )
        }
        // No selector: type into whatever is focused, through real input events.
        val inserted = session.cdp(
            "Input.insertText",
            JSONObject().put("text", value),
            10_000,
        )
        if (inserted == null) {
            return BrowserActionResult.error(
                "type needs a selector when nothing is focused (the focused-element path did not answer)",
            )
        }
        return BrowserActionResult(
            text = "Typed ${value.length} character(s) into the focused element on ${session.url()}",
            pageURL = session.url(),
        )
    }

    private suspend fun hover(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val selector = input.selector?.trim().orEmpty()
        val text = input.text?.trim().orEmpty()
        val x = input.coordinateX
        val y = input.coordinateY
        if (selector.isNotEmpty() || text.isNotEmpty()) {
            val resolution = resolveTarget(session, selector, text)
                ?: return BrowserActionResult.error(
                    "nothing matched ${selector.ifEmpty { text }} on ${session.url()}",
                )
            val hovered = session.runScript(
                HOVER_BODY,
                JSONObject().put("selector", resolution.first),
                15_000,
            )
            if (hovered == null) {
                return BrowserActionResult.error(
                    "hover failed: ${session.lastScriptError ?: "the element could not be hovered"}",
                )
            }
            val rect = lastRect
            if (rect != null) {
                // A synthetic mouse move makes CSS :hover styles apply for real.
                session.cdp(
                    "Input.dispatchMouseEvent",
                    JSONObject().put("type", "mouseMoved").put("x", rect.first).put("y", rect.second).put("buttons", 0),
                    8_000,
                )
            }
            return BrowserActionResult(
                text = "Hovered ${hovered.optString("tag").ifBlank { resolution.first }} on ${session.url()}",
                pageURL = session.url(),
            )
        }
        if (x == null || y == null) {
            return BrowserActionResult.error("hover needs a selector, text, or coordinate_x/coordinate_y")
        }
        session.cdp(
            "Input.dispatchMouseEvent",
            JSONObject().put("type", "mouseMoved").put("x", x).put("y", y).put("buttons", 0),
            8_000,
        )
        return BrowserActionResult(
            text = "Moved the pointer to ($x,$y) on ${session.url()}",
            pageURL = session.url(),
        )
    }

    private suspend fun scroll(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val amount = (input.amount ?: 600).coerceIn(10, 20_000)
        val dy = if (input.direction == com.openminis.app.browser.ScrollDirection.UP) -amount else amount
        val selector = input.selector?.trim().orEmpty()
        val result = session.runScript(
            SCROLL_BODY,
            JSONObject().put("dx", 0).put("dy", dy).put("selector", selector),
            15_000,
        ) ?: return BrowserActionResult.error(
            "scroll failed: ${session.lastScriptError ?: "the page did not answer"}",
        )
        val scrollY = result.optInt("scrollY")
        val scrollHeight = result.optInt("scrollHeight")
        val viewport = result.optInt("viewportHeight")
        val atEnd = scrollY + viewport >= scrollHeight - 2
        return BrowserActionResult(
            text = "Scrolled ${if (dy < 0) "up" else "down"} ${kotlin.math.abs(dy)}px" +
                (if (scrollY == 0 && dy < 0) " (already at the top)" else "") +
                (if (atEnd) " (reached the bottom of the page)" else "") +
                "; scrollY=$scrollY of ${scrollHeight}px on ${session.url()}",
            pageURL = session.url(),
        )
    }

    // ---------------------------------------------------------------- page reads

    private suspend fun getText(session: CefTabSession): BrowserActionResult {
        val result = session.evaluate(
            "(function(){ var b = document.body; return b ? (b.innerText || '') : ''; })()",
            25_000,
        )
        if (!result.ok) return BrowserActionResult.error("get_text failed: ${result.error}")
        val text = result.text.orEmpty()
        if (text.isBlank()) {
            return BrowserActionResult(
                text = "The page has no visible text yet (${session.url()}). " +
                    "If it was just opened, wait_for_dom_stable then read again.",
                pageURL = session.url(),
            )
        }
        val capped = if (text.length > MAX_TEXT) {
            text.take(MAX_TEXT) + "\n… [truncated: ${text.length - MAX_TEXT} more characters]"
        } else {
            text
        }
        return BrowserActionResult(text = capped, pageURL = session.url())
    }

    private suspend fun pageInfo(session: CefTabSession): BrowserActionResult {
        val info = session.runScript(PAGE_INFO_BODY)
            ?: return BrowserActionResult.error("get_page_info failed: ${session.lastScriptError}")
        val text = buildString {
            append("URL: ").append(info.optString("url")).append('\n')
            append("Title: ").append(info.optString("title")).append('\n')
            append("Ready state: ").append(info.optString("readyState")).append('\n')
            append("Viewport: ").append(info.optInt("innerWidth")).append('x').append(info.optInt("innerHeight"))
            append(" (devicePixelRatio ").append(info.optDouble("dpr", 1.0)).append(")\n")
            append("Document: ").append(info.optInt("scrollWidth")).append('x').append(info.optInt("scrollHeight")).append(" px\n")
            append("Scroll position: x=").append(info.optInt("scrollX")).append(" y=").append(info.optInt("scrollY")).append('\n')
            append("Forms: ").append(info.optInt("forms"))
                .append(", links: ").append(info.optInt("links"))
                .append(", images: ").append(info.optInt("images")).append('\n')
            append("Can go back: ").append(info.optBoolean("canGoBack"))
                .append(", forward: ").append(info.optBoolean("canGoForward"))
        }
        return BrowserActionResult(text = text, pageURL = session.url())
    }

    private suspend fun getReadable(session: CefTabSession): BrowserActionResult {
        val article = session.runScript(InjectedScripts.readability, JSONObject(), 25_000)
            ?: return BrowserActionResult.error("get_readable failed: ${session.lastScriptError}")
        val title = article.optString("title")
        val byline = article.optString("byline")
        val site = article.optString("siteName")
        val body = article.optString("textContent")
        if (body.isBlank()) {
            return BrowserActionResult(
                text = "No article text could be extracted from ${session.url()}; " +
                    "use get_text for the raw page text.",
                pageURL = session.url(),
            )
        }
        val text = buildString {
            if (title.isNotBlank()) append("# ").append(title).append('\n')
            if (site.isNotBlank() || byline.isNotBlank()) {
                append(listOf(site, byline).filter { it.isNotBlank() }.joinToString(" — ")).append('\n')
            }
            append("Source: ").append(article.optString("url")).append('\n')
            append("Length: ").append(article.optInt("length")).append(" characters")
            if (article.optBoolean("truncated")) append(" (truncated)")
            append("\n\n")
            append(body)
        }
        return BrowserActionResult(text = text, pageURL = session.url())
    }

    private suspend fun getBackbone(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val depth = (input.maxDepth ?: 4).coerceIn(1, 12)
        val result = session.runScript(
            InjectedScripts.backbone,
            JSONObject().put("maxDepth", depth).put("maxNodes", 300),
            25_000,
        ) ?: return BrowserActionResult.error("get_backbone failed: ${session.lastScriptError}")
        val tree = result.optString("tree")
        if (tree.isBlank()) {
            return BrowserActionResult.error("get_backbone found no DOM yet on ${session.url()}")
        }
        val text = buildString {
            append("DOM skeleton of ").append(session.url())
            append(" (").append(result.optInt("nodes")).append(" nodes")
            if (result.optBoolean("truncated")) append(", truncated at ").append(300)
            append("):\n\n")
            append(tree)
        }
        return BrowserActionResult(text = text, pageURL = session.url())
    }

    // ---------------------------------------------------------------- JS

    private suspend fun executeJs(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val script = input.script ?: return BrowserActionResult.error("execute_js needs a script")
        val expression = EXECUTE_JS_BODY.replace("__SRC__", JSONObject.quote(script))
        val result = session.evaluate(expression, 30_000, awaitPromise = true)
        if (!result.ok) {
            return BrowserActionResult.error("execute_js failed: ${result.error}")
        }
        val raw = result.text
        if (raw == null) return BrowserActionResult(text = "JS executed (no value returned) on ${session.url()}", pageURL = session.url())
        val parsed = runCatching { JSONObject(raw) }.getOrNull()
        val failure = parsed?.optString("__minisError").orEmpty()
        if (failure.isNotBlank()) {
            return BrowserActionResult.error("execute_js threw: $failure")
        }
        return BrowserActionResult(text = raw, pageURL = session.url())
    }

    private suspend fun findElements(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val selector = input.selector?.trim().orEmpty()
        val text = input.text?.trim().orEmpty()
        if (selector.isEmpty() && text.isEmpty()) {
            return BrowserActionResult.error("find_elements needs a selector or a text to match")
        }
        val limit = (input.amount ?: 40).coerceIn(1, 200)
        val result = session.runScript(
            InjectedScripts.findElements,
            JSONObject().put("selector", selector).put("text", text).put("limit", limit),
            25_000,
        ) ?: return BrowserActionResult.error("find_elements failed: ${session.lastScriptError}")
        val error = result.optString("error")
        if (error.isNotBlank()) return BrowserActionResult.error(error)
        val elements = result.optJSONArray("elements") ?: JSONArray()
        if (elements.length() == 0) {
            return BrowserActionResult(
                text = "No elements matched ${if (selector.isNotEmpty()) "selector \"$selector\"" else "text \"$text\""} " +
                    "on ${session.url()}",
                pageURL = session.url(),
            )
        }
        val builder = StringBuilder()
        builder.append(elements.length()).append(" of ").append(result.optInt("count"))
            .append(" element(s) matched:\n")
        for (i in 0 until elements.length()) {
            val el = elements.optJSONObject(i) ?: continue
            val rect = el.optJSONObject("rect")
            builder.append('[').append(i).append("] <").append(el.optString("tag")).append('>')
            if (el.optString("role").isNotBlank()) builder.append(" role=").append(el.optString("role"))
            val label = el.optString("text")
            if (label.isNotBlank()) builder.append(" \"").append(label.take(120)).append('"')
            if (el.optString("href").isNotBlank()) builder.append(" href=").append(el.optString("href").take(160))
            if (rect != null) {
                builder.append(" rect=(").append(rect.optInt("x")).append(',').append(rect.optInt("y"))
                    .append(' ').append(rect.optInt("width")).append('x').append(rect.optInt("height")).append(')')
            }
            builder.append(" selector=").append(el.optString("selector")).append('\n')
        }
        return BrowserActionResult(text = builder.toString().trimEnd(), pageURL = session.url())
    }

    // ---------------------------------------------------------------- viewport / UA

    private suspend fun setUserAgent(
        session: CefTabSession,
        manager: BrowserUseManager,
        input: BrowserActionInput,
    ): BrowserActionResult {
        val profile = input.userAgent
            ?: return BrowserActionResult.error(
                "unknown user_agent '${input.userAgentRaw ?: ""}'; " +
                    "use one of ${UserAgentProfile.entries.joinToString(", ") { it.value }}",
            )
        manager.setProfile(profile)
        val ua = profile.userAgentString
        if (ua != null) session.setUserAgent(ua)
        val reloaded = if (ua != null) {
            val outcome = session.reload(timeoutMs = 15_000)
            outcome.started
        } else {
            false
        }
        return BrowserActionResult(
            text = "User agent set to ${profile.displayName}" +
                (if (reloaded) " and the page was reloaded to apply it" else "") +
                (if (ua == null) " (custom: the string is whatever the caller set)" else ""),
            pageURL = session.url(),
        )
    }

    private suspend fun setViewport(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val reset = input.reset
        val width = input.viewportWidth ?: session.viewportWidth
        val height = input.viewportHeight ?: session.viewportHeight
        if (!reset && input.viewportWidth == null && input.viewportHeight == null) {
            return BrowserActionResult.error("set_viewport needs viewport_width and/or viewport_height (or reset=true)")
        }
        val message = session.setViewport(width, height, reset)
        return BrowserActionResult(text = message, pageURL = session.url())
    }

    // ---------------------------------------------------------------- fetch

    private suspend fun fetch(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val url = input.url?.trim().orEmpty()
        if (url.isEmpty()) return BrowserActionResult.error("fetch needs a url")
        val target = normaliseUrl(url)
        val result = session.runScript(
            FETCH_BODY,
            JSONObject().put("url", target).put("maxBytes", MAX_FETCH),
            45_000,
            async = true,
        ) ?: return BrowserActionResult.error(
            "fetch failed in the page context: ${session.lastScriptError ?: "no answer from ${session.url()}"}",
        )
        val error = result.optString("error")
        if (error.isNotBlank()) return BrowserActionResult.error("fetch failed: $error")
        val data = result.optString("base64").takeIf { it.isNotBlank() }
            ?: return BrowserActionResult.error("fetch returned no body for $target")
        val bytes = runCatching { Base64.getDecoder().decode(data) }.getOrNull()
            ?: return BrowserActionResult.error("fetch returned an unreadable body for $target")
        val name = fileNameFor(target, result.optString("mime"))
        return BrowserActionResult(
            text = "Fetched $target (HTTP ${result.optInt("status")}, ${result.optString("mime").ifBlank { "unknown type" }}, " +
                "${bytes.size} bytes" +
                (if (result.optBoolean("truncated")) "; truncated at $MAX_FETCH bytes" else "") +
                ") as $name",
            fetchedFileData = bytes,
            fetchedFileName = name,
            pageURL = session.url(),
        )
    }

    private fun fileNameFor(url: String, mime: String): String {
        val fromPath = runCatching {
            val path = java.net.URI(url).path.orEmpty()
            path.substringAfterLast('/').takeIf { it.isNotBlank() && it.contains('.') }
        }.getOrNull()
        if (fromPath != null) return fromPath.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120)
        val ext = when {
            mime.contains("json") -> "json"
            mime.contains("html") -> "html"
            mime.contains("pdf") -> "pdf"
            mime.contains("png") -> "png"
            mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
            mime.contains("csv") -> "csv"
            mime.startsWith("text/") -> "txt"
            else -> "bin"
        }
        return "fetch-" + System.currentTimeMillis() + "." + ext
    }

    // ---------------------------------------------------------------- tabs

    private suspend fun newTab(input: BrowserActionInput): BrowserActionResult {
        // Reached only when no BrowserTabPool handled the action (the pool owns
        // tab ids for UI and agent tabs). A detached tab still gets a real
        // browser, so the following navigate works.
        val manager = BrowserUseManager()
        val session = CefTabs.ensure(manager, -1, agentOwned = true)
        val id = session.tabId
        if (input.url.isNullOrBlank()) {
            return BrowserActionResult(text = "Opened tab $id.", tabId = id, pageURL = session.url())
        }
        val outcome = session.navigate(normaliseUrl(input.url.trim()), (input.timeoutMs?.toLong() ?: 30_000L))
        return BrowserActionResult(
            text = "Opened tab $id at ${session.url()}" + if (outcome.settled) "" else " (still loading)",
            tabId = id,
            pageURL = session.url(),
        )
    }

    private suspend fun closeTab(
        session: CefTabSession,
        manager: BrowserUseManager,
        input: BrowserActionInput,
    ): BrowserActionResult {
        val target = input.tabId ?: session.tabId
        val closed = CefTabs.closeById(target, manager)
        return if (closed) {
            BrowserActionResult(text = "Closed tab $target.")
        } else {
            BrowserActionResult.error("tab not found: $target (list_tabs shows the open tabs)")
        }
    }

    private fun listTabs(manager: BrowserUseManager): BrowserActionResult {
        val all = CefTabs.all()
        if (all.isEmpty()) return BrowserActionResult(text = "No tabs open.")
        val text = all.joinToString("\n") { session ->
            val selected = if (session.manager === manager) " (selected)" else ""
            val state = if (session.manager.isRendererDead) " [renderer dead]" else ""
            "[${session.tabId}]$selected ${session.manager.pageTitle.value} — ${session.url()}$state"
        }
        return BrowserActionResult(text = text, tabId = all.firstOrNull { it.manager === manager }?.tabId)
    }

    // ---------------------------------------------------------------- cookies

    private suspend fun getCookies(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val keyword = input.keywords?.firstOrNull() ?: input.text?.trim()
        val scope = input.url?.trim()?.takeIf { it.isNotEmpty() }
        val rows = session.cookies(scope, keyword, input.fuzzy)
        if (rows.isEmpty()) {
            val scopeText = scope ?: session.url()
            return BrowserActionResult(
                text = "No cookies" + (keyword?.let { " matching \"$it\"" } ?: "") + " for $scopeText",
                pageURL = session.url(),
            )
        }
        return BrowserActionResult(
            text = rows.size.toString() + " cookie(s)" +
                (keyword?.let { " matching \"$it\"" } ?: "") + ":\n" + rows.joinToString("\n"),
            pageURL = session.url(),
        )
    }

    private suspend fun setCookies(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val cookies = input.cookies
        if (cookies.isNullOrEmpty()) {
            return BrowserActionResult.error(
                "set_cookies needs a cookies array of {name, value, domain?, path?, secure?, http_only?, expires?}",
            )
        }
        val scope = input.url?.trim()?.takeIf { it.isNotEmpty() } ?: session.url()
        var ok = 0
        val failures = mutableListOf<String>()
        for (cookie in cookies) {
            val name = cookie["name"]?.toString()?.trim().orEmpty()
            if (name.isEmpty()) {
                failures.add("(entry without a name)")
                continue
            }
            val value = cookie["value"]?.toString().orEmpty()
            val domain = cookie["domain"]?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            val path = cookie["path"]?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: "/"
            val secure = truthy(cookie["secure"])
            val httpOnly = truthy(cookie["http_only"] ?: cookie["httpOnly"])
            val expires = expiryDate(cookie["expires"])
            val written = session.setCookie(scope, name, value, domain, path, secure, httpOnly, expires)
            if (written) ok++ else failures.add(name)
        }
        val text = buildString {
            append("Wrote $ok of ${cookies.size} cookie(s) for ").append(scope)
            if (failures.isNotEmpty()) append("; failed: ").append(failures.joinToString(", "))
        }
        return if (ok == 0) BrowserActionResult.error(text) else BrowserActionResult(text = text, pageURL = session.url())
    }

    private fun truthy(value: Any?): Boolean = when (value) {
        null -> false
        is Boolean -> value
        is Number -> value.toInt() != 0
        else -> value.toString().equals("true", ignoreCase = true) || value.toString() == "1"
    }

    private fun expiryDate(value: Any?): Date? = when (value) {
        null -> null
        is Number -> Date(value.toLong() * 1000L)
        is String -> value.toLongOrNull()?.let { Date(it * 1000L) }
        else -> null
    }

    // ---------------------------------------------------------------- collection

    private suspend fun scrollAndCollect(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val steps = (input.scrollCount ?: 10).coerceIn(1, 20)
        val args = JSONObject()
            .put("itemSelector", input.itemSelector.orEmpty())
            .put("keywords", JSONArray(input.keywords ?: emptyList<String>()))
            .put("scrollCount", steps)
            .put("amount", input.amount ?: 0)
            .put("direction", input.direction?.value ?: "down")
        val result = session.runScript(InjectedScripts.scrollAndCollect, args, 120_000, async = true)
            ?: return BrowserActionResult.error("scroll_and_collect failed: ${session.lastScriptError}")
        val items = result.optJSONArray("items") ?: JSONArray()
        if (items.length() == 0) {
            return BrowserActionResult(
                text = "Scrolled $steps step(s) on ${session.url()} but collected nothing" +
                    (if (input.itemSelector.isNullOrBlank()) " (no item_selector given, so generic items were tried)" else ""),
                pageURL = session.url(),
            )
        }
        val builder = StringBuilder()
        builder.append(items.length()).append(" item(s) collected over ").append(result.optInt("steps"))
            .append(" scroll step(s) on ").append(session.url()).append('\n')
        builder.append("scrollY=").append(result.optInt("scrollTop")).append(" of ")
            .append(result.optInt("scrollHeight")).append("px\n\n")
        for (i in 0 until items.length()) {
            val item = items.optJSONObject(i) ?: continue
            builder.append('[').append(i).append("] ").append(item.optString("text").take(600)).append('\n')
        }
        return BrowserActionResult(text = builder.toString().trimEnd(), pageURL = session.url())
    }

    private suspend fun waitForDomStable(session: CefTabSession, input: BrowserActionInput): BrowserActionResult {
        val timeout = (input.timeoutMs ?: 5_000).coerceIn(200, 60_000)
        val result = session.runScript(
            InjectedScripts.waitForDomStable,
            JSONObject().put("timeout", timeout).put("quietMs", 600).put("intervalMs", 200),
            timeout.toLong() + 20_000,
            async = true,
        ) ?: return BrowserActionResult.error("wait_for_dom_stable failed: ${session.lastScriptError}")
        val stable = result.optBoolean("stable")
        return BrowserActionResult(
            text = (if (stable) "DOM stable" else "DOM still changing after ${timeout}ms") +
                " on ${session.url()} (" + result.optInt("mutations") + " mutation(s) in " +
                result.optInt("waitedMs") + "ms, readyState=" + result.optString("readyState") + ")",
            pageURL = session.url(),
        )
    }

    // ---------------------------------------------------------------- script bodies

    private const val MAX_TEXT = 100_000
    private const val MAX_FETCH = 10 * 1024 * 1024

    /** Clicks the element a resolved selector points at (with a real DOM click). */
    private val CLICK_BODY = """
        var sel = __a.selector;
        var el = null;
        try { el = document.querySelector(sel); } catch (e) { el = null; }
        if (!el) return { error: 'element not found: ' + sel };
        try { el.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) {}
        var box = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
        var style = window.getComputedStyle ? window.getComputedStyle(el) : null;
        if (style && style.pointerEvents === 'none') {
            return { error: 'the element ignores pointer events' };
        }
        if (box && (box.width === 0 || box.height === 0)) {
            return { error: 'the element has no size (it is not rendered)' };
        }
        if (typeof el.focus === 'function') { try { el.focus(); } catch (e) {} }
        el.click();
        return {
            clicked: true,
            tag: el.tagName.toLowerCase(),
            description: (el.getAttribute && (el.getAttribute('aria-label') || el.getAttribute('name') || el.getAttribute('href') || el.getAttribute('id') || '')) + '',
            text: ((el.innerText || el.value || '') + '').replace(/\s+/g, ' ').trim().slice(0, 200)
        };
    """.trimIndent()

    /** Fills a field the way a user would: value + input/change events. */
    private val TYPE_BODY = """
        var sel = __a.selector, text = __a.text;
        var el = null;
        try { el = document.querySelector(sel); } catch (e) { el = null; }
        if (!el) return { error: 'element not found: ' + sel };
        if (typeof el.focus === 'function') { try { el.focus(); } catch (e) {} }
        var tag = el.tagName.toLowerCase();
        if (tag === 'input' || tag === 'textarea' || tag === 'select') {
            if (el.readOnly) return { error: 'the field is read-only' };
            if (el.disabled) return { error: 'the field is disabled' };
            el.value = text;
            el.dispatchEvent(new Event('input', { bubbles: true }));
            el.dispatchEvent(new Event('change', { bubbles: true }));
            return { typed: true, tag: tag, length: text.length };
        }
        if (el.isContentEditable) {
            el.textContent = text;
            el.dispatchEvent(new InputEvent('input', { bubbles: true, data: text, inputType: 'insertText' }));
            return { typed: true, tag: tag, length: text.length, contentEditable: true };
        }
        return { error: 'element <' + tag + '> is not an editable field' };
    """.trimIndent()

    /** Dispatches the hover events a CSS :hover / mouseover handler expects. */
    private val HOVER_BODY = """
        var sel = __a.selector;
        var el = null;
        try { el = document.querySelector(sel); } catch (e) { el = null; }
        if (!el) return { error: 'element not found: ' + sel };
        try { el.scrollIntoView({ block: 'center', inline: 'center' }); } catch (e) {}
        var opts = { bubbles: true, cancelable: true, view: window };
        el.dispatchEvent(new MouseEvent('mouseover', opts));
        el.dispatchEvent(new MouseEvent('mouseenter', opts));
        el.dispatchEvent(new MouseEvent('mousemove', opts));
        return { hovered: true, tag: el.tagName.toLowerCase() };
    """.trimIndent()

    /** Scrolls the window (or a container) and reports where it landed. */
    private val SCROLL_BODY = """
        var sel = __a.selector;
        if (sel) {
            var el = null;
            try { el = document.querySelector(sel); } catch (e) { el = null; }
            if (!el) return { error: 'element not found: ' + sel };
            if (typeof el.scrollBy === 'function') { el.scrollBy(__a.dx, __a.dy); }
            else { el.scrollIntoView({ block: 'center' }); }
        } else {
            window.scrollBy(__a.dx, __a.dy);
        }
        var out = {
            scrollY: Math.round(window.scrollY || 0),
            scrollX: Math.round(window.scrollX || 0),
            scrollHeight: Math.max(document.documentElement ? document.documentElement.scrollHeight : 0, document.body ? document.body.scrollHeight : 0),
            viewportHeight: window.innerHeight
        };
        return out;
    """.trimIndent()

    private val PAGE_INFO_BODY = """
        var doc = document;
        var root = doc.documentElement || {};
        return {
            url: location.href,
            title: doc.title || '',
            readyState: doc.readyState,
            innerWidth: window.innerWidth,
            innerHeight: window.innerHeight,
            dpr: window.devicePixelRatio || 1,
            scrollWidth: Math.max(root.scrollWidth || 0, doc.body ? doc.body.scrollWidth : 0),
            scrollHeight: Math.max(root.scrollHeight || 0, doc.body ? doc.body.scrollHeight : 0),
            scrollX: Math.round(window.scrollX || 0),
            scrollY: Math.round(window.scrollY || 0),
            forms: doc.forms ? doc.forms.length : 0,
            links: doc.links ? doc.links.length : 0,
            images: doc.images ? doc.images.length : 0,
            canGoBack: history.length > 1,
            canGoForward: false
        };
    """.trimIndent()

    /**
     * `execute_js`: evaluate the caller's script as an expression when it parses
     * as one (`document.title`) and as a statement body otherwise
     * (`var a = 1; return a + 1`), then JSON-serialise whatever came back.
     */
    private val EXECUTE_JS_BODY = """
        (function(){
          var __src = __SRC__;
          try {
            var __v;
            try {
              __v = (new Function('return (' + __src + '\n)'))();
            } catch (__e1) {
              __v = (new Function('return (function(){' + __src + '\n})()'))();
            }
            var __s;
            try { __s = JSON.stringify(__v === undefined ? null : __v); }
            catch (__e2) { __s = JSON.stringify(String(__v)); }
            return __s;
          } catch (e) {
            return JSON.stringify({ __minisError: String((e && e.message) || e) });
          }
        })()
    """.trimIndent()

    /**
     * `fetch` in the page's own context, so the request carries the page's
     * cookies, headers and origin. The body comes back base64 because the
     * devtools result is JSON.
     */
    private val FETCH_BODY = """
        var url = __a.url, maxBytes = __a.maxBytes || 10485760;
        function toBase64(view) {
            var bytes = new Uint8Array(view);
            var binary = '';
            var chunk = 0x8000;
            for (var i = 0; i < bytes.length; i += chunk) {
                binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
            }
            return btoa(binary);
        }
        try {
            var response = await fetch(url, { credentials: 'include', redirect: 'follow' });
            var buffer = await response.arrayBuffer();
            var truncated = buffer.byteLength > maxBytes;
            var sliced = truncated ? buffer.slice(0, maxBytes) : buffer;
            return {
                ok: response.ok,
                status: response.status,
                url: response.url,
                mime: (response.headers.get('content-type') || ''),
                length: buffer.byteLength,
                truncated: truncated,
                base64: toBase64(sliced)
            };
        } catch (e) {
            return { error: String((e && e.message) || e) };
        }
    """.trimIndent()
}
