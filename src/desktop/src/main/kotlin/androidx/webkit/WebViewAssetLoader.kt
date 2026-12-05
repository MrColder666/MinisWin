package androidx.webkit

import android.content.Context
import android.net.Uri
import java.io.File

/**
 * `androidx.webkit.WebViewAssetLoader` on the desktop.
 *
 * The Android build serves a mini-app's files to the WebView under
 * `https://appassets.androidplatform.net/`. There is no WebView here and
 * [WebViewFeature.isFeatureSupported] is false, so the loader is built (the
 * caller chains `.addPathHandler(...).build()` unconditionally) and
 * [shouldInterceptRequest] always answers null.
 */
class WebViewAssetLoader private constructor() {

    fun interface PathHandler {
        fun handle(path: String): Any?
    }

    class AssetsPathHandler(context: Context?) : PathHandler {
        override fun handle(path: String): Any? = null
    }

    class ResourcesPathHandler(context: Context?) : PathHandler {
        override fun handle(path: String): Any? = null
    }

    class InternalStoragePathHandler(context: Context?, directory: File?) : PathHandler {
        override fun handle(path: String): Any? = null
    }

    fun shouldInterceptRequest(url: Uri?): Any? = null

    class Builder {
        private var domain: String = DEFAULT_DOMAIN
        private var httpAllowed: Boolean = false
        private val pathHandlers = mutableListOf<Pair<String, PathHandler>>()

        fun setDomain(domain: String): Builder = apply { this.domain = domain }
        fun setHttpAllowed(httpAllowed: Boolean): Builder = apply { this.httpAllowed = httpAllowed }
        fun addPathHandler(path: String, handler: PathHandler): Builder = apply {
            pathHandlers += path to handler
        }

        fun build(): WebViewAssetLoader = WebViewAssetLoader()
    }

    companion object {
        const val DEFAULT_DOMAIN = "appassets.androidplatform.net"
    }
}
