package com.openminis.desktop.web

import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.util.Base64
import javax.imageio.ImageIO

/**
 * KaTeX, rendered by the embedded Chromium.
 *
 * Upstream renders a formula in a pool of hidden `WebView`s and snapshots them.
 * The port has exactly one renderer for the whole app: a single hidden,
 * windowed `CefBrowser` parked on `minis://app/katex/minis-katex.html` — a page
 * that loads the same local KaTeX bundle the Android build ships (copied into
 * `resources/katex` at build time, see `copyKatexAssets` in build.gradle.kts).
 *
 * One formula, start to finish:
 *
 *  1. `Runtime.evaluate("window.minisKatex.render(tex, display, fontPx, dark)")`
 *     with `awaitPromise` — the page typesets with `katex.render`, waits for
 *     fonts plus two animation frames, and resolves the *measured* box
 *     (`getBoundingClientRect`, CSS px).
 *  2. `Page.captureScreenshot` with a `clip` of exactly that box, `scale = 2`
 *     (so the bitmap is device-sharp) and `captureBeyondViewport` (a wide
 *     matrix is wider than the page viewport).
 *  3. The captured PNG's background is knocked out to transparency, so the
 *     formula sits on a chat bubble of any colour instead of on a white box.
 *
 * Results are cached by `(tex, displayMode, isDark, fontSize)` — the same key
 * ingredients as `KaTeXRendererCache` on Android, `isDark` included because the
 * ink colour is baked into the bitmap. Streaming output re-renders the same
 * formula on every frame, so the cache is what keeps that free.
 *
 * Everything returns null on failure (no Chromium, JS error, screenshot
 * timeout, cache miss with a dead renderer) and the composable
 * (`com.openminis.app.ui.markdown.KaTeXRenderView`) falls back to the monospace
 * LaTeX it showed before M5.
 */
object KatexRenderService {

    private const val TAG = "KatexRender"

    /** Served by [MinisScheme] out of the app's own resources. */
    private const val PAGE_URL = "minis://app/katex/minis-katex.html"

    /** Viewport the page is laid out in, wide enough for one display formula. */
    private const val LAYOUT_WIDTH = 2048
    private const val LAYOUT_HEIGHT = 512

    /** Bitmap scale: a 16 CSS px formula comes back as 32 px tall. */
    private const val CAPTURE_SCALE = 2

    /** Sanity ceilings so one pathological formula cannot allocate forever. */
    private const val MAX_CSS_WIDTH = 4000
    private const val MAX_CSS_HEIGHT = 1200

    /** Cache budget, in PNG bytes (the bitmaps are small; the PNGs smaller). */
    private const val CACHE_BYTES = 24 * 1024 * 1024
    private const val CACHE_ENTRIES = 400

    /** One rendered formula. */
    class KatexImage(
        /** PNG bytes, 2× the CSS size, background knocked out to transparent. */
        val png: ByteArray,
        /** Pixel width of [png] (CSS width × [CAPTURE_SCALE]). */
        val widthPx: Int,
        /** Pixel height of [png] (CSS height × [CAPTURE_SCALE]). */
        val heightPx: Int,
        /** KaTeX's measured width in CSS px — what the composable lays out. */
        val cssWidth: Int,
        /** KaTeX's measured height in CSS px. */
        val cssHeight: Int,
    )

    private val mutex = Mutex()

    @Volatile
    private var page: CefDetachedBrowser? = null

    private val cache = object : LinkedHashMap<String, KatexImage>(64, 0.75f, true) {
        private var bytes = 0

        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, KatexImage>?): Boolean {
            if (eldest != null) bytes -= eldest.value.png.size
            val overCount = size > CACHE_ENTRIES
            val overBytes = bytes > CACHE_BYTES
            return overCount || overBytes
        }

        override fun put(key: String, value: KatexImage): KatexImage? {
            bytes += value.png.size
            val previous = super.put(key, value)
            if (previous != null) bytes -= previous.png.size
            return previous
        }

        override fun clear() {
            super.clear()
            bytes = 0
        }
    }

    /** True once a render has succeeded — diagnostics only. */
    @Volatile
    var lastError: String? = null
        private set

    /**
     * Typesets [tex] and returns the bitmap to display, or null when Chromium
     * cannot render it (caller falls back to text).
     *
     * Serialized on [mutex]: one shared browser, one page element, one formula
     * at a time. A formula takes tens of milliseconds once the page is warm.
     */
    suspend fun render(
        tex: String,
        displayMode: Boolean,
        isDark: Boolean = false,
        fontSizePx: Int = 16,
    ): KatexImage? {
        if (tex.isBlank()) return null
        val key = cacheKey(tex, displayMode, isDark, fontSizePx)
        synchronized(cache) { cache[key] }?.let { return it }
        if (!CefRuntime.isAvailable) {
            lastError = "Chromium is not available"
            return null
        }
        return mutex.withLock {
            synchronized(cache) { cache[key] }?.let { return@withLock it }
            val browser = ensurePage() ?: return@withLock null
            val measured = measure(browser, tex, displayMode, isDark, fontSizePx)
            if (measured == null) {
                lastError = "KaTeX could not typeset the formula"
                return@withLock null
            }
            val (cssWidth, cssHeight) = measured
            val png = capture(browser, cssWidth, cssHeight, isDark)
            if (png == null) {
                lastError = "screenshot failed"
                return@withLock null
            }
            val image = decode(png, cssWidth, cssHeight) ?: return@withLock null
            synchronized(cache) { cache[key] = image }
            lastError = null
            image
        }
    }

    /** Drops every cached formula (theme change, memory pressure). */
    fun evictAll() {
        synchronized(cache) { cache.clear() }
    }

    /** Frees the hidden browser; the next render rebuilds it. */
    fun release() {
        val current = page
        page = null
        runCatching { current?.close() }
    }

    // ------------------------------------------------------------------ page

    private suspend fun ensurePage(): CefDetachedBrowser? {
        page?.let { existing ->
            if (existing.isAlive && isReady(existing)) return existing
            runCatching { existing.close() }
            page = null
        }
        val created = CefDetachedBrowser("KatexBrowser")
        page = created
        val browser = created.open(PAGE_URL) ?: run {
            AppLogger.warning(TAG, "could not start the KaTeX page")
            page = null
            return null
        }
        // The page is a local file: "loaded" and "KaTeX parsed" are different
        // moments, and only the second one can typeset.
        if (!created.awaitTruthy("window.minisKatex && window.minisKatex.ready()", 10_000)) {
            AppLogger.warning(TAG, "KaTeX never became ready at $PAGE_URL")
            runCatching { created.close() }
            page = null
            return null
        }
        // Layout viewport, not window size: a hidden window has none.
        created.cdp(
            "Emulation.setDeviceMetricsOverride",
            JSONObject()
                .put("width", LAYOUT_WIDTH)
                .put("height", LAYOUT_HEIGHT)
                .put("deviceScaleFactor", 1)
                .put("mobile", false),
            8_000,
        )
        AppLogger.info(TAG, "KaTeX page ready (${runCatching { browser.url }.getOrNull()})")
        return created
    }

    private suspend fun isReady(browser: CefDetachedBrowser): Boolean =
        browser.evaluate("!!(window.minisKatex && window.minisKatex.ready())", timeoutMs = 4_000) == "true"

    /** Runs the typeset and returns the measured CSS box, or null. */
    private suspend fun measure(
        browser: CefDetachedBrowser,
        tex: String,
        displayMode: Boolean,
        isDark: Boolean,
        fontSizePx: Int,
    ): Pair<Int, Int>? {
        val literal = JSONObject.quote(tex)
        var width = 0
        var height = 0
        // A wide formula may not fit the layout viewport, in which case the
        // measurement comes back cramped: widen once and measure again.
        for (attempt in 0 until 2) {
            val raw = browser.evaluate(
                "window.minisKatex.render($literal, $displayMode, $fontSizePx, $isDark)",
                awaitPromise = true,
                timeoutMs = 12_000,
            ) ?: return null
            val parsed = runCatching { JSONObject(raw) }.getOrNull()
            if (parsed == null) {
                AppLogger.warning(TAG, "unparseable measurement: ${raw.take(200)}")
                return null
            }
            parsed.optString("error").takeIf { it.isNotBlank() }?.let {
                AppLogger.info(TAG, "KaTeX error: ${it.take(200)}")
                return null
            }
            width = parsed.optInt("width", 0)
            height = parsed.optInt("height", 0)
            if (width <= 0 || height <= 0) return null
            if (width < LAYOUT_WIDTH - 32 || attempt == 1) break
            browser.cdp(
                "Emulation.setDeviceMetricsOverride",
                JSONObject()
                    .put("width", MAX_CSS_WIDTH)
                    .put("height", LAYOUT_HEIGHT)
                    .put("deviceScaleFactor", 1)
                    .put("mobile", false),
                8_000,
            )
        }
        return width.coerceIn(1, MAX_CSS_WIDTH) to height.coerceIn(1, MAX_CSS_HEIGHT)
    }

    /** CDP screenshot of exactly [cssWidth] × [cssHeight] at [CAPTURE_SCALE]. */
    private suspend fun capture(
        browser: CefDetachedBrowser,
        cssWidth: Int,
        cssHeight: Int,
        isDark: Boolean,
    ): ByteArray? {
        val clip = JSONObject()
            .put("x", 0)
            .put("y", 0)
            .put("width", cssWidth)
            .put("height", cssHeight)
            .put("scale", CAPTURE_SCALE)
        val params = JSONObject()
            .put("format", "png")
            .put("fromSurface", true)
            .put("captureBeyondViewport", true)
            .put("clip", clip)
        // A retry covers the one case that a fresh page hits: the first
        // capture can land before the compositor has the new frame.
        repeat(2) { attempt ->
            val response = browser.cdp("Page.captureScreenshot", params, 15_000)
            val data = response?.optString("data").orEmpty()
            if (data.isNotBlank()) {
                val bytes = runCatching { Base64.getDecoder().decode(data) }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) return bytes
            }
            if (attempt == 0) delay(120)
        }
        AppLogger.warning(TAG, "captureScreenshot returned nothing for ${cssWidth}x$cssHeight")
        return null
    }

    /**
     * Decodes the capture and makes the background transparent.
     *
     * The page paints ink on an opaque surface, so the PNG arrives as black-on-
     * white (light) or white-on-black (dark). A formula image inside a chat
     * bubble must not carry a rectangle of the wrong colour, so each pixel's
     * alpha is derived from how far it is from the page background — that keeps
     * antialiased glyph edges smooth *and* keeps `\color{…}` intact, which a
     * binary threshold or a tint would both ruin.
     */
    private fun decode(png: ByteArray, cssWidth: Int, cssHeight: Int): KatexImage? = runCatching {
        val source = ImageIO.read(ByteArrayInputStream(png)) ?: return null
        val width = source.width
        val height = source.height
        if (width <= 0 || height <= 0) return null
        val backgroundIsDark = isBackgroundDark(source)
        val target = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val rgb = source.getRGB(x, y)
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                val alpha = if (backgroundIsDark) {
                    // dark page: ink is light, so brightness *is* coverage
                    maxOf(r, g, b)
                } else {
                    255 - minOf(r, g, b)
                }
                target.setRGB(x, y, (alpha shl 24) or (r shl 16) or (g shl 8) or b)
            }
        }
        KatexImage(
            png = encodePng(target),
            widthPx = width,
            heightPx = height,
            cssWidth = cssWidth,
            cssHeight = cssHeight,
        )
    }.onFailure { AppLogger.warning(TAG, "decode failed: ${it.message}") }.getOrNull()

    /** The page's own background for this capture (top-left pixel is never ink). */
    private fun isBackgroundDark(image: BufferedImage): Boolean {
        val corner = image.getRGB(0, 0)
        val r = (corner shr 16) and 0xFF
        val g = (corner shr 8) and 0xFF
        val b = corner and 0xFF
        return (r + g + b) / 3 < 128
    }

    private fun encodePng(image: BufferedImage): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        ImageIO.write(image, "png", out)
        return out.toByteArray()
    }

    private fun cacheKey(tex: String, displayMode: Boolean, isDark: Boolean, fontSizePx: Int): String =
        (if (displayMode) "D" else "I") + (if (isDark) "-dark" else "-light") + "-$fontSizePx-" + tex
}
