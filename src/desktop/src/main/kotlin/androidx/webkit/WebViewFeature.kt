package androidx.webkit

/**
 * `androidx.webkit.*` on the desktop.
 *
 * There is no Android WebView here — the in-app browser is a Compose/Swing
 * surface — so every feature probe answers false and the proxy override the
 * Android build installs on WebView is never applied. Upstream guards all of
 * this on [WebViewFeature.isFeatureSupported], so the desktop simply takes the
 * "not available" branch.
 */
object WebViewFeature {

    const val PROXY_OVERRIDE = "PROXY_OVERRIDE"
    const val PROXY_OVERRIDE_REVERSE_BYPASS = "PROXY_OVERRIDE_REVERSE_BYPASS"
    const val MULTI_PROCESS = "MULTI_PROCESS"
    const val DOCUMENT_START_SCRIPT = "DOCUMENT_START_SCRIPT"
    const val FORCE_DARK = "FORCE_DARK"
    const val ALGORITHMIC_DARKENING = "ALGORITHMIC_DARKENING"
    const val POST_MESSAGE = "POST_MESSAGE"
    const val WEB_MESSAGE_LISTENER = "WEB_MESSAGE_LISTENER"
    const val WEB_MESSAGE_CHANNELS = "WEB_MESSAGE_CHANNELS"
    const val SAFE_BROWSING_ENABLE = "SAFE_BROWSING_ENABLE"
    const val VISUAL_STATE_CALLBACK = "VISUAL_STATE_CALLBACK"
    const val START_SAFE_BROWSING = "START_SAFE_BROWSING"
    const val WEB_RESOURCE_ERROR_GET_CODE = "WEB_RESOURCE_ERROR_GET_CODE"

    @JvmStatic
    fun isFeatureSupported(feature: String): Boolean = false

    @JvmStatic
    fun isStartupFeatureSupported(feature: String): Boolean = false
}
