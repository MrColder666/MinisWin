package com.openminis.desktop.web

import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import org.cef.CefApp
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.callback.CefCallback
import org.cef.callback.CefResourceReadCallback
import org.cef.callback.CefResourceSkipCallback
import org.cef.callback.CefSchemeHandlerFactory
import org.cef.callback.CefSchemeRegistrar
import org.cef.handler.CefResourceHandler
import org.cef.misc.BoolRef
import org.cef.misc.IntRef
import org.cef.misc.LongRef
import org.cef.misc.StringRef
import org.cef.network.CefRequest
import org.cef.network.CefResponse
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The `minis://` scheme, served out of the app's own directories.
 *
 * On iOS/Android a `minis://workspace/foo.png` URL is answered by the platform
 * (`WKURLSchemeHandler` / `WebViewAssetLoader`); the port needs the same thing
 * or every markdown image, attachment link and "open this file in the browser"
 * affordance in the app is a dead link. This registers a CEF scheme handler
 * that maps
 *
 *     minis://workspace/…    → %LOCALAPPDATA%\Minis\workspace
 *     minis://attachments/…  → %LOCALAPPDATA%\Minis\attachments
 *     minis://shared/…       → %LOCALAPPDATA%\Minis\shared
 *     minis://offloads/…     → %LOCALAPPDATA%\Minis\offloads
 *     minis://browser/…      → %LOCALAPPDATA%\Minis\browser
 *     minis://skills/…       → %LOCALAPPDATA%\Minis\skills
 *     minis://memory/…       → %LOCALAPPDATA%\Minis\memory
 *     minis://docs/…         → %LOCALAPPDATA%\Minis\docs
 *     minis://downloads/…    → %LOCALAPPDATA%\Minis\downloads
 *     minis://app/…          → classpath resources (/katex, /webview, …)
 *
 * and answers with real bytes, a real `Content-Type` and a real status code.
 * Directory URLs resolve to `index.html` when it exists and to a plain listing
 * otherwise. Anything that would leave its root (percent-decoded `..`, absolute
 * paths, Windows drive letters, UNC paths) is refused with 403.
 *
 * ## Registration
 *
 * CEF will not route an unknown scheme at all: it has to be declared from
 * `CefAppHandler.onRegisterCustomSchemes`, which runs *before* the context
 * exists (see [registerCustomScheme], called from [CefRuntime]'s app handler),
 * and the factory is then installed on the live `CefApp` ([install]). JCEF
 * needs no `CefSettings` entry for this — a standard, secure, CORS-enabled
 * scheme is fully described by the registrar flags below.
 */
object MinisScheme {

    private const val TAG = "MinisScheme"

    /** The scheme name, without `://`. */
    const val SCHEME = "minis"

    /** Root served from the classpath instead of a directory (the KaTeX bundle). */
    private const val RESOURCE_HOST = "app"

    private const val MAX_FILE_BYTES = 96L * 1024 * 1024

    /**
     * Declares `minis` in `CefAppHandler.onRegisterCustomSchemes`.
     *
     * Flags: standard (so `minis://host/path` parses with a host and relative
     * URLs resolve), not local, not display-isolated, **secure** (a page served
     * from here is a trustworthy origin — otherwise `crypto.subtle` and
     * `localStorage` are unavailable), **CORS enabled** (a markdown image on an
     * `https://` page loading `minis://workspace/x.png` is a cross-origin
     * request), not CSP-bypassing, **fetch enabled** (`fetch()` on a minis URL
     * must work, the preview and the KaTeX page both use it).
     */
    fun registerCustomScheme(registrar: CefSchemeRegistrar?) {
        val added = runCatching {
            registrar?.addCustomScheme(
                SCHEME,
                /* isStandard = */ true,
                /* isLocal = */ false,
                /* isDisplayIsolated = */ false,
                /* isSecure = */ true,
                /* isCorsEnabled = */ true,
                /* isCspBypassing = */ false,
                /* isFetchEnabled = */ true,
            )
        }.onFailure {
            AppLogger.warning(TAG, "could not declare the $SCHEME scheme: ${it.message}")
        }.getOrNull()
        AppLogger.info(TAG, "custom scheme $SCHEME registered: $added")
    }

    /**
     * Installs the handler factory on a live `CefApp`. Must run before the first
     * browser navigates to a `minis://` URL; [CefRuntime] calls it right after
     * the app is built.
     */
    fun install(app: CefApp): Boolean {
        var ok = false
        val register = Runnable {
            ok = runCatching {
                app.registerSchemeHandlerFactory(SCHEME, "", Factory)
            }.onFailure {
                AppLogger.error(TAG, "registerSchemeHandlerFactory failed: ${it::class.simpleName}: ${it.message}")
            }.getOrDefault(false)
        }
        // CEF wants this on the browser-process UI thread; JCEF's UI thread is
        // the AWT event thread, and CefRuntime starts Chromium on its own.
        if (javax.swing.SwingUtilities.isEventDispatchThread()) {
            register.run()
        } else {
            runCatching { javax.swing.SwingUtilities.invokeAndWait(register) }.onFailure {
                AppLogger.warning(TAG, "could not reach the AWT thread to install the handler: ${it.message}")
            }
        }
        if (ok) AppLogger.info(TAG, "$SCHEME:// handler installed") else
            AppLogger.error(TAG, "$SCHEME:// handler rejected by CEF")
        return ok
    }

    /** Directory roots, by URL host. */
    private val roots: Map<String, Path> = mapOf(
        "workspace" to AppPaths.workspace,
        "attachments" to AppPaths.attachments,
        "shared" to AppPaths.shared,
        "offloads" to AppPaths.offloads,
        "browser" to AppPaths.browser,
        "skills" to AppPaths.skills,
        "memory" to AppPaths.memory,
        "docs" to AppPaths.docs,
        "downloads" to AppPaths.downloads,
        "config" to AppPaths.config,
        "logs" to AppPaths.logs,
    )

    /** Host names the scheme answers for (used by diagnostics and docs). */
    val hosts: List<String> get() = (roots.keys + RESOURCE_HOST).sorted()

    private object Factory : CefSchemeHandlerFactory {
        override fun create(
            browser: CefBrowser?,
            frame: CefFrame?,
            schemeName: String?,
            request: CefRequest?,
        ): CefResourceHandler = MinisResourceHandler(request?.url ?: "")
    }

    // --------------------------------------------------------------- resolving

    /** One resolved response: bytes, MIME type and status. */
    internal class Payload(val bytes: ByteArray, val mimeType: String, val status: Int)

    /**
     * Turns a `minis://` URL into the bytes to serve.
     *
     * Visible to the tests and to `MinisScheme.selfCheck()` — the two things a
     * reviewer would otherwise have to trust.
     */
    internal fun resolve(url: String): Payload {
        val uri = runCatching { URI(url) }.getOrNull()
            ?: return notFound("bad URL", url)
        val host = (uri.host ?: "").lowercase()
        val rawPath = uri.path ?: ""

        if (host.isEmpty()) return notFound("no root in the URL", url)

        if (host == RESOURCE_HOST) {
            return resolveResource(rawPath, url)
        }

        val root = roots[host] ?: return notFound("unknown minis:// root '$host'", url)
        val target = resolveUnder(root, rawPath) ?: return forbidden(rawPath, root)
        return servePath(target, url)
    }

    /**
     * Maps a URL path onto [root], refusing anything that escapes it.
     *
     * `Path.normalize()` alone is not enough on Windows (`C:\…`, `\\server\…`),
     * so a path that is absolute after decoding, or that resolves outside the
     * root, is rejected. `..` segments are also refused outright: a legitimate
     * minis URL never needs one.
     */
    private fun resolveUnder(root: Path, urlPath: String): Path? {
        val decoded = runCatching { java.net.URLDecoder.decode(urlPath, "UTF-8") }
            .getOrElse { urlPath }
        val relative = decoded.trimStart('/', '\\')
        if (relative.isEmpty()) return root
        if (relative.contains("..")) return null
        if (relative.contains(':')) return null // C:\… or a stream name
        if (relative.startsWith("\\\\") || relative.startsWith("//")) return null
        val candidate = runCatching { root.resolve(relative).normalize() }.getOrNull() ?: return null
        return if (candidate.startsWith(root.normalize())) candidate else null
    }

    private fun servePath(target: Path, url: String): Payload {
        if (!Files.exists(target)) return notFound("no such file", url)
        if (Files.isDirectory(target)) {
            val index = target.resolve("index.html")
            if (Files.isRegularFile(index)) return serveFile(index)
            return Payload(listing(target), "text/html; charset=utf-8", 200)
        }
        return serveFile(target)
    }

    private fun serveFile(file: Path): Payload {
        val size = runCatching { Files.size(file) }.getOrDefault(0L)
        if (size > MAX_FILE_BYTES) {
            return Payload(
                "<html><body><h1>File too large</h1><p>${size / (1024 * 1024)} MB</p></body></html>".toByteArray(),
                "text/html; charset=utf-8",
                200,
            )
        }
        val bytes = runCatching { Files.readAllBytes(file) }.getOrElse {
            AppLogger.warning(TAG, "read failed for $file: ${it.message}")
            return notFound("could not read the file", file.toString())
        }
        return Payload(bytes, mimeTypeFor(file.fileName.toString()), 200)
    }

    /** `minis://app/…` — the app's bundled web resources (KaTeX, injected scripts). */
    private fun resolveResource(urlPath: String, url: String): Payload {
        val decoded = runCatching { java.net.URLDecoder.decode(urlPath, "UTF-8") }.getOrElse { urlPath }
        val name = decoded.trimStart('/', '\\')
        if (name.isEmpty() || name.contains("..")) return notFound("bad resource path", url)
        val stream = MinisScheme::class.java.getResourceAsStream("/$name")
            ?: return notFound("no such bundled resource", url)
        val bytes = runCatching { stream.use { it.readBytes() } }.getOrElse {
            return notFound("could not read the bundled resource", url)
        }
        return Payload(bytes, mimeTypeFor(name), 200)
    }

    // ------------------------------------------------------------------ naming

    private val mimeTypes: Map<String, String> = mapOf(
        "html" to "text/html; charset=utf-8",
        "htm" to "text/html; charset=utf-8",
        "css" to "text/css; charset=utf-8",
        "js" to "text/javascript; charset=utf-8",
        "mjs" to "text/javascript; charset=utf-8",
        "json" to "application/json; charset=utf-8",
        "txt" to "text/plain; charset=utf-8",
        "md" to "text/markdown; charset=utf-8",
        "xml" to "application/xml; charset=utf-8",
        "svg" to "image/svg+xml",
        "png" to "image/png",
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "gif" to "image/gif",
        "webp" to "image/webp",
        "avif" to "image/avif",
        "bmp" to "image/bmp",
        "ico" to "image/x-icon",
        "woff" to "font/woff",
        "woff2" to "font/woff2",
        "ttf" to "font/ttf",
        "otf" to "font/otf",
        "pdf" to "application/pdf",
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "webm" to "video/webm",
        "mov" to "video/quicktime",
        "mp3" to "audio/mpeg",
        "m4a" to "audio/mp4",
        "wav" to "audio/wav",
        "ogg" to "audio/ogg",
        "zip" to "application/zip",
        "wasm" to "application/wasm",
    )

    internal fun mimeTypeFor(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return mimeTypes[ext] ?: "application/octet-stream"
    }

    // ------------------------------------------------------------------ bodies

    private fun notFound(reason: String, url: String): Payload {
        AppLogger.info(TAG, "404 $url ($reason)")
        return page("Not found", reason, url, 404)
    }

    private fun forbidden(path: String, root: Path): Payload {
        AppLogger.warning(TAG, "403 refused a path outside $root: $path")
        return page("Refused", "That path leaves the minis:// root.", path, 403)
    }

    private fun page(title: String, detail: String, subject: String, status: Int): Payload =
        Payload(
            """
            <!doctype html><html><head><meta charset="utf-8"><title>$title</title>
            <style>
              body { font: 14px/1.5 system-ui, sans-serif; margin: 32px; color: #444; }
              code { background: #f2f2f2; padding: 2px 5px; border-radius: 4px; word-break: break-all; }
            </style></head><body>
            <h2>$title</h2>
            <p>$detail</p>
            <p><code>${escape(subject)}</code></p>
            </body></html>
            """.trimIndent().toByteArray(),
            "text/html; charset=utf-8",
            status,
        )

    /** Directory listing — what a folder URL shows when it has no index.html. */
    private fun listing(dir: Path): ByteArray {
        val entries: List<Path> = (runCatching { dir.toFile().listFiles()?.toList() }.getOrNull() ?: emptyList())
            .map { it.toPath() }
            .sortedWith(compareBy({ !Files.isDirectory(it) }, { it.fileName.toString().lowercase() }))
        val host = roots.entries.firstOrNull { dir.startsWith(it.value.normalize()) }?.key
        val prefix = if (host != null) "minis://$host/" else ""
        val relative = host?.let { h ->
            runCatching { roots.getValue(h).normalize().relativize(dir.normalize()).toString().replace('\\', '/') }
                .getOrElse { "" }
        } ?: ""
        val body = buildString {
            append("<!doctype html><html><head><meta charset=\"utf-8\">")
            append("<title>${escape(dir.fileName?.toString() ?: "Minis")}</title>")
            append("<style>body{font:14px/1.6 system-ui,sans-serif;margin:24px;color:#333}")
            append("a{color:#1558d6;text-decoration:none}a:hover{text-decoration:underline}")
            append("li{margin:2px 0}code{color:#888}</style></head><body>")
            append("<h3>${escape(prefix + relative)}</h3><ul>")
            if (relative.isNotEmpty()) {
                val parent = relative.trimEnd('/').substringBeforeLast('/', "")
                val parentHref = if (parent.isEmpty()) prefix else "$prefix$parent/"
                append("<li><a href=\"${escape(parentHref)}\">..</a></li>")
            }
            for (entry in entries) {
                val name = entry.fileName?.toString() ?: continue
                val isDir = Files.isDirectory(entry)
                val href = "$prefix$relative$name" + if (isDir) "/" else ""
                val size = if (isDir) "" else runCatching { Files.size(entry) }.getOrElse { 0L }.humanSize()
                append("<li><a href=\"${escape(href)}\">${escape(name)}${if (isDir) "/" else ""}</a>")
                if (size.isNotEmpty()) append(" <code>$size</code>")
                append("</li>")
            }
            append("</ul></body></html>")
        }
        return body.toByteArray()
    }

    private fun Long.humanSize(): String = when {
        this < 1024 -> "$this B"
        this < 1024 * 1024 -> "${this / 1024} KB"
        else -> "${this / (1024 * 1024)} MB"
    }

    private fun escape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    /**
     * Answers one request.
     *
     * Both the legacy (`processRequest`/`readResponse`) and the CEF-100+
     * (`open`/`read`/`skip`) shapes are implemented: JCEF picks whichever one
     * its native layer calls, and an unimplemented half would silently serve an
     * empty body.
     */
    private class MinisResourceHandler(private val url: String) : CefResourceHandler {

        private var payload: Payload? = null
        private var offset = 0

        private fun ensureLoaded() {
            if (payload == null) payload = resolve(url)
        }

        override fun processRequest(request: CefRequest?, callback: CefCallback?): Boolean {
            ensureLoaded()
            callback?.Continue()
            return true
        }

        override fun open(request: CefRequest?, handleRequest: BoolRef?, callback: CefCallback?): Boolean {
            ensureLoaded()
            handleRequest?.set(true)
            callback?.Continue()
            return true
        }

        override fun getResponseHeaders(response: CefResponse?, responseLength: IntRef?, redirectUrl: StringRef?) {
            ensureLoaded()
            val body = payload ?: return
            response?.status = body.status
            response?.statusText = if (body.status == 200) "OK" else "Error"
            response?.mimeType = body.mimeType
            // A page on another origin (an https article with a minis:// image)
            // is a CORS request: without this the image is blocked.
            response?.setHeaderByName("Access-Control-Allow-Origin", "*", true)
            response?.setHeaderByName("Cache-Control", "no-cache", true)
            responseLength?.set(body.bytes.size)
        }

        /** Legacy read path (CEF < 100): `true` while there is more to read. */
        override fun readResponse(
            dataOut: ByteArray?,
            bytesToRead: Int,
            bytesReadOut: IntRef?,
            callback: CefCallback?,
        ): Boolean = copyInto(dataOut, bytesToRead, bytesReadOut)

        /**
         * Current read path. JCEF hands the buffer either as [dataOut] or
         * through `CefResourceReadCallback.getBuffer()`, and the continuation
         * carries the byte count, so both are used before answering.
         */
        override fun read(
            dataOut: ByteArray?,
            bytesToRead: Int,
            bytesReadOut: IntRef?,
            callback: CefResourceReadCallback?,
        ): Boolean {
            val buffer = dataOut ?: runCatching { callback?.buffer }.getOrNull()
            val copied = copyInto(buffer, bytesToRead, bytesReadOut)
            if (copied) {
                val written = bytesReadOut?.get() ?: 0
                runCatching { callback?.Continue(written) }
            }
            return copied
        }

        override fun skip(
            bytesToSkip: Long,
            bytesSkippedOut: LongRef?,
            callback: CefResourceSkipCallback?,
        ): Boolean {
            ensureLoaded()
            val body = payload ?: return false
            val start = offset.coerceAtMost(body.bytes.size)
            val step = bytesToSkip.coerceAtMost((body.bytes.size - start).toLong()).coerceAtLeast(0L)
            offset = start + step.toInt()
            bytesSkippedOut?.set(step)
            runCatching { callback?.Continue(step) }
            return offset < body.bytes.size
        }

        private fun copyInto(buffer: ByteArray?, bytesToRead: Int, bytesReadOut: IntRef?): Boolean {
            ensureLoaded()
            val body = payload ?: return false
            val bytes = body.bytes
            if (offset >= bytes.size) {
                bytesReadOut?.set(0)
                return false
            }
            val count = minOf(bytesToRead.coerceAtLeast(0), bytes.size - offset)
            if (buffer == null || count <= 0) {
                bytesReadOut?.set(0)
                return false
            }
            System.arraycopy(bytes, offset, buffer, 0, count)
            offset += count
            bytesReadOut?.set(count)
            return true
        }

        override fun cancel() {
            payload = null
        }
    }

    /**
     * Resolves the URL a viewer might hand us: `%LOCALAPPDATA%\Minis\workspace\x.png`
     * becomes `minis://workspace/x.png` so the built-in browser can open a path
     * the rest of the app only knows as a file.
     */
    fun urlFor(path: Path): String? {
        val normalised = runCatching { path.toAbsolutePath().normalize() }.getOrNull() ?: return null
        val match = roots.entries
            .filter { normalised.startsWith(it.value.toAbsolutePath().normalize()) }
            .maxByOrNull { it.value.toString().length } ?: return null
        val relative = runCatching {
            match.value.toAbsolutePath().normalize().relativize(normalised).toString().replace('\\', '/')
        }.getOrNull() ?: return null
        return "$SCHEME://${match.key}/" + relative.split('/').joinToString("/") {
            java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")
        }
    }

    /** For tests: the roots this scheme answers for. */
    internal fun rootFor(host: String): Path? = roots[host]

    /** True when the path is inside one of the served roots (used by the preview). */
    fun isServable(path: String): Boolean = runCatching { roots.values.any { Paths.get(path).startsWith(it) } }
        .getOrDefault(false)
}
