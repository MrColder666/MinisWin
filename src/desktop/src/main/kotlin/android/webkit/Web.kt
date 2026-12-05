package android.webkit

import android.content.Context
import android.view.MotionEvent
import android.view.ViewGroup

/**
 * `android.webkit.*` on the desktop.
 *
 * Windows has WebView2, not Android's WebView; the port renders HTML either in the
 * app's own Compose preview or in the user's browser, so this class keeps the *configured*
 * state (user agent, zoom, JS enabled) and never navigates. Ported code that only sets up
 * a WebView and loads a URL therefore compiles and runs; anything that reads pixels back
 * (`PixelCopy`, `evaluateJavascript` callbacks) gets the empty answer.
 */
open class WebView(context: Context) : ViewGroup(context) {

    /** The page currently loaded; upstream reads it for auth-request logging. */
    var url: String? = null

    /** Nothing rasterises the desktop WebView into a bitmap yet. */
    fun draw(canvas: android.graphics.Canvas) {}

    val settings: WebSettings = WebSettings()

    var webViewClient: WebViewClient = WebViewClient()
    var webChromeClient: WebChromeClient = WebChromeClient()

    private var currentUrl: String? = null
    private var initialScale: Int = 0

    open fun loadUrl(url: String) { currentUrl = url }

    open fun loadUrl(url: String, additionalHttpHeaders: Map<String, String>?) { currentUrl = url }

    open fun loadData(data: String?, mimeType: String?, encoding: String?) {}

    open fun loadDataWithBaseURL(baseUrl: String?, data: String?, mimeType: String?, encoding: String?, historyUrl: String?) {
        currentUrl = baseUrl
    }

    open fun postUrl(url: String, postData: ByteArray?) { currentUrl = url }

    open fun reload() {}
    open fun stopLoading() {}
    open fun destroy() { removeAllViews() }
    open fun canGoBack(): Boolean = false
    open fun canGoForward(): Boolean = false
    open fun goBack(): Boolean = false
    open fun goForward(): Boolean = false
    open fun goBackOrForward(steps: Int) {}
    open fun clearCache(includeDiskFiles: Boolean) {}
    open fun clearHistory() {}
    open fun clearFormData() {}
    open fun clearSslPreferences() {}
    open fun freeMemory() {}
    open fun pauseTimers() {}
    open fun resumeTimers() {}
    open fun onPause() {}
    open fun onResume() {}
    open fun onResume_() {}

    open fun setInitialScale(scaleInPercent: Int) { initialScale = scaleInPercent }

    open fun getUrl(): String? = currentUrl
    open fun getTitle(): String? = null
    open fun getProgress(): Int = 100
    open fun getOriginalUrl(): String? = currentUrl

    open fun evaluateJavascript(script: String?, resultCallback: ValueCallback<String>?) {
        resultCallback?.onReceiveValue("null")
    }

    open fun addJavascriptInterface(obj: Any?, name: String) {}
    open fun removeJavascriptInterface(name: String) {}
    open fun saveState(outState: android.os.Bundle?): WebBackForwardList? = null
    open fun restoreState(inState: android.os.Bundle?): WebBackForwardList? = null
    open fun zoomBy(zoomFactor: Float) {}
    open fun zoomIn(): Boolean = false
    open fun zoomOut(): Boolean = false
    override fun setBackgroundColor(color: Int) = super.setBackgroundColor(color)
    override fun dispatchTouchEvent(event: MotionEvent): Boolean = super.dispatchTouchEvent(event)

    open fun stopLoading_() {}

    companion object {
        const val RENDERER_PRIORITY_BOUND = 1
        const val RENDERER_PRIORITY_WAIVED = 0
        const val RENDERER_PRIORITY_IMPORTANT = 2

        @JvmStatic
        fun setWebContentsDebuggingEnabled(enabled: Boolean) {}

        @JvmStatic
        fun getCurrentWebViewPackage(): Any? = null
    }
}

/** `ValueCallback`. */
fun interface ValueCallback<T> {
    fun onReceiveValue(value: T?)
}

/** `WebBackForwardList` / `WebHistoryItem`. */
class WebBackForwardList {
    fun getSize(): Int = 0
    fun getCurrentIndex(): Int = -1
    fun getCurrentItem(): WebHistoryItem? = null
    fun getItemAtIndex(index: Int): WebHistoryItem? = null
}

class WebHistoryItem {
    fun getUrl(): String? = null
    fun getTitle(): String? = null
    fun getFavicon(): android.graphics.Bitmap? = null
}

/** `WebSettings`: the values a ported renderer configures, kept so reads match writes. */
open class WebSettings {

    @get:JvmName("jvmJavaScriptEnabled")
    @set:JvmName("jvmSetJavaScriptEnabled")
    var javaScriptEnabled: Boolean = true
    @get:JvmName("jvmDomStorageEnabled")
    @set:JvmName("jvmSetDomStorageEnabled")
    var domStorageEnabled: Boolean = true
    @get:JvmName("jvmDatabaseEnabled")
    @set:JvmName("jvmSetDatabaseEnabled")
    var databaseEnabled: Boolean = true
    @get:JvmName("jvmAllowFileAccess")
    @set:JvmName("jvmSetAllowFileAccess")
    var allowFileAccess: Boolean = true
    @get:JvmName("jvmAllowContentAccess")
    @set:JvmName("jvmSetAllowContentAccess")
    var allowContentAccess: Boolean = true
    @get:JvmName("jvmAllowFileAccessFromFileURLs")
    @set:JvmName("jvmSetAllowFileAccessFromFileURLs")
    var allowFileAccessFromFileURLs: Boolean = false
    @get:JvmName("jvmAllowUniversalAccessFromFileURLs")
    @set:JvmName("jvmSetAllowUniversalAccessFromFileURLs")
    var allowUniversalAccessFromFileURLs: Boolean = false
    @get:JvmName("jvmLoadWithOverviewMode")
    @set:JvmName("jvmSetLoadWithOverviewMode")
    var loadWithOverviewMode: Boolean = false
    @get:JvmName("jvmUseWideViewPort")
    @set:JvmName("jvmSetUseWideViewPort")
    var useWideViewPort: Boolean = false
    @get:JvmName("jvmBuiltInZoomControls")
    @set:JvmName("jvmSetBuiltInZoomControls")
    var builtInZoomControls: Boolean = false
    @get:JvmName("jvmDisplayZoomControls")
    @set:JvmName("jvmSetDisplayZoomControls")
    var displayZoomControls: Boolean = false
    @get:JvmName("jvmMediaPlaybackRequiresUserGesture")
    @set:JvmName("jvmSetMediaPlaybackRequiresUserGesture")
    var mediaPlaybackRequiresUserGesture: Boolean = true
    @get:JvmName("jvmJavaScriptCanOpenWindowsAutomatically")
    @set:JvmName("jvmSetJavaScriptCanOpenWindowsAutomatically")
    var javaScriptCanOpenWindowsAutomatically: Boolean = false
    @get:JvmName("jvmSupportMultipleWindows")
    @set:JvmName("jvmSetSupportMultipleWindows")
    var supportMultipleWindows: Boolean = false
    @get:JvmName("jvmLoadsImagesAutomatically")
    @set:JvmName("jvmSetLoadsImagesAutomatically")
    var loadsImagesAutomatically: Boolean = true
    @get:JvmName("jvmBlockNetworkImage")
    @set:JvmName("jvmSetBlockNetworkImage")
    var blockNetworkImage: Boolean = false
    @get:JvmName("jvmBlockNetworkLoads")
    @set:JvmName("jvmSetBlockNetworkLoads")
    var blockNetworkLoads: Boolean = false
    @get:JvmName("jvmCacheMode")
    @set:JvmName("jvmSetCacheMode")
    var cacheMode: Int = LOAD_DEFAULT
    @get:JvmName("jvmMixedContentMode")
    @set:JvmName("jvmSetMixedContentMode")
    var mixedContentMode: Int = MIXED_CONTENT_NEVER_ALLOW
    @get:JvmName("jvmTextZoom")
    @set:JvmName("jvmSetTextZoom")
    var textZoom: Int = 100
    @get:JvmName("jvmDefaultFontSize")
    @set:JvmName("jvmSetDefaultFontSize")
    var defaultFontSize: Int = 16
    @get:JvmName("jvmDefaultFixedFontSize")
    @set:JvmName("jvmSetDefaultFixedFontSize")
    var defaultFixedFontSize: Int = 13
    @get:JvmName("jvmMinimumFontSize")
    @set:JvmName("jvmSetMinimumFontSize")
    var minimumFontSize: Int = 8
    @get:JvmName("jvmUserAgentString")
    @set:JvmName("jvmSetUserAgentString")
    var userAgentString: String? = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Minis/0.2"
    @get:JvmName("jvmOffscreenPreRaster")
    @set:JvmName("jvmSetOffscreenPreRaster")
    var offscreenPreRaster: Boolean = false
    @get:JvmName("jvmSafeBrowsingEnabled")
    @set:JvmName("jvmSetSafeBrowsingEnabled")
    var safeBrowsingEnabled: Boolean = true
    var algorithmAsciiOnly: Boolean = false
    var supportZoomEnabled: Boolean = true

    open fun setSupportZoom(support: Boolean) { supportZoomEnabled = support }
    open fun supportZoom(): Boolean = supportZoomEnabled
    open fun setSupportMultipleWindows(support: Boolean) { supportMultipleWindows = support }
    open fun supportMultipleWindows(): Boolean = supportMultipleWindows
    open fun setJavaScriptEnabled(enable: Boolean) { javaScriptEnabled = enable }
    open fun getJavaScriptEnabled(): Boolean = javaScriptEnabled
    open fun setDomStorageEnabled(enable: Boolean) { domStorageEnabled = enable }
    open fun getDomStorageEnabled(): Boolean = domStorageEnabled
    open fun setDatabaseEnabled(enable: Boolean) { databaseEnabled = enable }
    open fun setAllowFileAccess(allow: Boolean) { allowFileAccess = allow }
    open fun getAllowFileAccess(): Boolean = allowFileAccess
    open fun setAllowContentAccess(allow: Boolean) { allowContentAccess = allow }
    open fun setLoadWithOverviewMode(overview: Boolean) { loadWithOverviewMode = overview }
    open fun setUseWideViewPort(use: Boolean) { useWideViewPort = use }
    open fun setBuiltInZoomControls(enabled: Boolean) { builtInZoomControls = enabled }
    open fun setDisplayZoomControls(enabled: Boolean) { displayZoomControls = enabled }
    open fun setMediaPlaybackRequiresUserGesture(require: Boolean) { mediaPlaybackRequiresUserGesture = require }
    open fun setCacheMode(mode: Int) { cacheMode = mode }
    open fun getCacheMode(): Int = cacheMode
    open fun setMixedContentMode(mode: Int) { mixedContentMode = mode }
    open fun setTextZoom(textZoom: Int) { this.textZoom = textZoom }
    open fun getTextZoom(): Int = textZoom
    open fun setDefaultFontSize(size: Int) { defaultFontSize = size }
    open fun setDefaultTextEncodingName(encoding: String?) {}
    open fun setUserAgentString(userAgent: String?) { userAgentString = userAgent }
    open fun getUserAgentString(): String? = userAgentString
    open fun setLayoutAlgorithm(algorithm: LayoutAlgorithm) {}
    open fun setLoadsImagesAutomatically(flag: Boolean) { loadsImagesAutomatically = flag }
    open fun setBlockNetworkImage(flag: Boolean) { blockNetworkImage = flag }
    open fun setBlockNetworkLoads(flag: Boolean) { blockNetworkLoads = flag }
    open fun setJavaScriptCanOpenWindowsAutomatically(flag: Boolean) {
        javaScriptCanOpenWindowsAutomatically = flag
    }

    open fun setGeolocationEnabled(flag: Boolean) {}
    open fun setSaveFormData(save: Boolean) {}
    open fun setSavePassword(save: Boolean) {}
    open fun setDatabasePath(databasePath: String?) {}
    open fun setAppCacheEnabled(flag: Boolean) {}
    open fun setAppCachePath(appCachePath: String?) {}
    open fun setNeedInitialFocus(flag: Boolean) {}
    open fun setOffscreenPreRaster(enabled: Boolean) { offscreenPreRaster = enabled }
    open fun setSafeBrowsingEnabled(enabled: Boolean) { safeBrowsingEnabled = enabled }
    open fun setAllowFileAccessFromFileURLs(flag: Boolean) { allowFileAccessFromFileURLs = flag }
    open fun setAllowUniversalAccessFromFileURLs(flag: Boolean) { allowUniversalAccessFromFileURLs = flag }
    open fun setForceDark(flag: Int) {}
    open fun setAlgorithmicDarkeningAllowed(allow: Boolean) {}
    open fun setMinimumFontSize(size: Int) { minimumFontSize = size }
    open fun setDefaultFixedFontSize(size: Int) { defaultFixedFontSize = size }

    enum class LayoutAlgorithm { NORMAL, SINGLE_COLUMN, NARROW_COLUMNS, TEXT_AUTOSIZING }

    companion object {
        const val LOAD_DEFAULT = -1
        const val LOAD_CACHE_ONLY = 3
        const val LOAD_NO_CACHE = 2
        const val LOAD_CACHE_ELSE_NETWORK = 1
        const val MIXED_CONTENT_ALWAYS_ALLOW = 0
        const val MIXED_CONTENT_NEVER_ALLOW = 1
        const val MIXED_CONTENT_COMPATIBILITY_MODE = 2
        const val FORCE_DARK_OFF = 0
        const val FORCE_DARK_ON = 1
        const val FORCE_DARK_AUTO = 2
    }
}

/** `WebViewClient`: every hook returns "let the host handle it". */
open class WebViewClient {

    open fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = false
    open fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = false
    open fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {}
    open fun onPageFinished(view: WebView?, url: String?) {}
    open fun onLoadResource(view: WebView?, url: String?) {}
    open fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {}
    open fun onReceivedError(view: WebView?, errorCode: Int, description: String?, failingUrl: String?) {}
    open fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {}
    open fun onReceivedHttpAuthRequest(view: WebView?, handler: HttpAuthHandler?, host: String?, realm: String?) {}
    open fun onReceivedSslError(view: WebView?, handler: Any?, error: Any?) {}
    open fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {}
    open fun onFormResubmission(view: WebView?, dontResend: Any?, resend: Any?) {}
    open fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? = null
    open fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean = false
}

open class WebChromeClient {

    open fun onProgressChanged(view: WebView?, newProgress: Int) {}
    open fun onReceivedTitle(view: WebView?, title: String?) {}
    open fun onReceivedIcon(view: WebView?, icon: android.graphics.Bitmap?) {}
    open fun onConsoleMessage(consoleMessage: String?, lineNumber: Int, sourceID: String?): Boolean = true
    open fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Any?): Boolean = false
    open fun onJsAlert(view: WebView?, url: String?, message: String?, result: Any?): Boolean = false
    open fun onJsConfirm(view: WebView?, url: String?, message: String?, result: Any?): Boolean = false
    open fun onJsPrompt(view: WebView?, url: String?, message: String?, defaultValue: String?, result: Any?): Boolean = false
    open fun onPermissionRequest(request: Any?) {}
    open fun onShowFileChooser(view: WebView?, filePathCallback: Any?, fileChooserParams: Any?): Boolean = false
}

/** `WebResourceRequest` / `WebResourceError` / `WebResourceResponse`. */
interface WebResourceRequest {
    fun getUrl(): android.net.Uri?
    fun isForMainFrame(): Boolean
    fun isRedirect(): Boolean
    fun hasGesture(): Boolean
    fun getMethod(): String?
    fun getRequestHeaders(): Map<String, String>
}

class WebResourceError {
    fun getErrorCode(): Int = 0
    fun getDescription(): CharSequence? = null
}

class WebResourceResponse(
    private val mimeType: String? = null,
    private val encoding: String? = null,
    private val data: java.io.InputStream? = null,
) {
    fun getMimeType(): String? = mimeType
    fun getEncoding(): String? = encoding
    fun getData(): java.io.InputStream? = data
    fun getStatusCode(): Int = 200
    fun getReasonPhrase(): String = "OK"
    fun setStatusCode(code: Int) {}
    fun setStatusAndReason(code: Int, reason: String?) {}
    fun setResponseHeaders(headers: Map<String, String>?) {}
}

class HttpAuthHandler {
    fun proceed(username: String?, password: String?) {}
    fun cancel() {}
    fun useHttpAuthUsernamePassword(): Boolean = false
}

class RenderProcessGoneDetail {
    fun didCrash(): Boolean = false
    fun rendererPriorityAtExit(): Int = 0
}

/** `CookieManager`: Windows cookies live in the browser the port hands off to. */
object CookieManager {

    private val cookies = HashMap<String, MutableMap<String, String>>()
    private var accept = true

    @JvmStatic
    fun getInstance(): CookieManager = this

    @JvmStatic
    fun getCookie(url: String?): String? =
        url?.let { cookies[hostOf(it)] }?.entries?.joinToString("; ") { "${it.key}=${it.value}" }

    @JvmStatic
    fun setCookie(url: String?, value: String?) {
        if (url == null || value == null) return
        val pair = value.substringBefore(';')
        val name = pair.substringBefore('=')
        val cookieValue = pair.substringAfter('=', "")
        cookies.getOrPut(hostOf(url)) { LinkedHashMap() }[name] = cookieValue
    }

    @JvmStatic
    fun removeAllCookies(callback: ValueCallback<Boolean>?) { cookies.clear() }

    @JvmStatic
    fun removeSessionCookies(callback: ValueCallback<Boolean>?) { cookies.clear() }

    @JvmStatic
    fun setAcceptCookie(accept: Boolean) { CookieManager.accept = accept }

    @JvmStatic
    fun acceptCookie(): Boolean = accept

    @JvmStatic
    fun setAcceptThirdPartyCookies(webview: WebView?, accept: Boolean) {}

    @JvmStatic
    fun flush() {}

    private fun hostOf(url: String): String = runCatching { java.net.URI(url).host ?: url }.getOrDefault(url)
}

/** `MimeTypeMap`. */
object MimeTypeMap {

    private val overrides = mapOf(
        "md" to "text/markdown",
        "kt" to "text/x-kotlin",
        "json" to "application/json",
        "js" to "application/javascript",
    )

    @JvmStatic
    fun getSingleton(): MimeTypeMap = this

    @JvmStatic
    fun getMimeTypeFromExtension(extension: String?): String? {
        val ext = extension?.lowercase() ?: return null
        overrides[ext]?.let { return it }
        return java.net.URLConnection.guessContentTypeFromName("file.\$ext")
    }

    @JvmStatic
    fun getExtensionFromMimeType(mimeType: String?): String? =
        mimeType?.substringAfter('/')?.substringBefore(';')?.trim()

    @JvmStatic
    fun hasExtension(extension: String?): Boolean = getMimeTypeFromExtension(extension) != null
}

/** `@JavascriptInterface` is a marker; the desktop bridge registers nothing. */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class JavascriptInterface

/** `WebStorage`: per-origin storage, kept in memory only. */
open class WebStorage {

    interface QuotaUpdater {
        fun updateQuota(newQuota: Long)
    }

    private val origins = HashMap<String, Long>()

    open fun getOriginQuota(origin: String?): Long = origins[origin] ?: 0L
    open fun getOriginUsage(origin: String?): Long = 0L
    open fun getOrigins(callback: ValueCallback<Set<String>>?) { callback?.onReceiveValue(origins.keys) }
    open fun deleteOrigin(origin: String?) { origins.remove(origin) }
    open fun deleteAllData() { origins.clear() }
    open fun setQuotaForOrigin(origin: String?, quota: Long) { origins[origin ?: ""] = quota }

    companion object {
        @JvmStatic
        fun getInstance(): WebStorage = WebStorage()
    }
}
