package com.openminis.desktop.web

import com.openminis.app.logging.AppLogger
import org.json.JSONObject

/**
 * The agent-facing JavaScript that ships inside the jar
 * (one file per extractor, in `src/desktop/src/main/resources/webview`).
 *
 * Every script is a *body*, not a whole function: [call] wraps it in
 *
 * ```
 * (function(){ try { var __a = <args>; var __r = (function(__a){ <body> })(__a);
 *    return JSON.stringify(__r === undefined ? null : __r); }
 *    catch (e) { return JSON.stringify({__error: String(e && e.message || e)}); } })()
 * ```
 *
 * and [callAsync] uses the same shell with `await`. The expression always
 * resolves to a JSON *string*: `Runtime.evaluate(returnByValue=true)` then hands
 * back text Kotlin can parse, instead of a devtools-typed value graph, and a
 * script that throws reports it through `__error` rather than a protocol error.
 *
 * The extractors are deliberately small heuristic builds rather than vendored
 * libraries (Mozilla's Readability is ~50 KB plus a parser); each file says what
 * it does and what it returns.
 */
object InjectedScripts {

    private const val TAG = "InjectedScripts"

    /** Article extraction — readability.js. */
    val readability: String by lazy { load("readability") }

    /** Simplified DOM tree — backbone.js. */
    val backbone: String by lazy { load("backbone") }

    /** Selector/text → element list — find_elements.js. */
    val findElements: String by lazy { load("find_elements") }

    /** Infinite-scroll harvesting — scroll_and_collect.js. */
    val scrollAndCollect: String by lazy { load("scroll_and_collect") }

    /** MutationObserver settle loop — wait_dom_stable.js. */
    val waitForDomStable: String by lazy { load("wait_dom_stable") }

    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun load(name: String): String {
        cache[name]?.let { return it }
        val path = "/webview/$name.js"
        val text = runCatching {
            InjectedScripts::class.java.getResourceAsStream(path)?.use { stream ->
                stream.readBytes().toString(Charsets.UTF_8)
            }
        }.onFailure {
            AppLogger.warning(TAG, "webview script $path unreadable: ${it.message}")
        }.getOrNull()
        if (text.isNullOrBlank()) {
            AppLogger.error(TAG, "webview script $path missing from the jar")
            return "return { __error: 'script $name.js is missing from this build' };"
        }
        cache[name] = text
        return text
    }

    /** Synchronous wrapper: returns a JS expression whose value is a JSON string. */
    fun call(body: String, args: JSONObject = JSONObject()): String =
        "(function(){ try { var __a = ${args};" +
            " var __r = (function(__a){ $body })(__a);" +
            " return JSON.stringify(__r === undefined ? null : __r); }" +
            " catch (e) { return JSON.stringify({__error: String((e && e.message) || e)}); } })()"

    /** Async wrapper (`await` allowed in the body). */
    fun callAsync(body: String, args: JSONObject = JSONObject()): String =
        "(async function(){ try { var __a = ${args};" +
            " var __r = await (async function(__a){ $body })(__a);" +
            " return JSON.stringify(__r === undefined ? null : __r); }" +
            " catch (e) { return JSON.stringify({__error: String((e && e.message) || e)}); } })()"
}
