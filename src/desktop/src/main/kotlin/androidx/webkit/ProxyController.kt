package androidx.webkit

/**
 * `androidx.webkit.ProxyConfig` / `ProxyController` on the desktop.
 *
 * Proxy overrides are a WebView feature. Since [WebViewFeature.isFeatureSupported]
 * is false, [WebViewProxy] is never reached by upstream; the objects exist so
 * `WebViewNetworkProxy` compiles and so its callbacks still fire (it uses the
 * callback to advance its applied-state bookkeeping).
 */
class ProxyConfig private constructor(val proxyRules: List<String>, val bypassRules: List<String>) {

    class Builder {
        private val proxyRules = mutableListOf<String>()
        private val bypassRules = mutableListOf<String>()

        fun addProxyRule(proxyRule: String): Builder = apply { proxyRules += proxyRule }
        fun addProxyRule(proxyRule: String, schemeFilter: Int): Builder =
            apply { proxyRules += proxyRule }
        fun addDirect(): Builder = apply { proxyRules += "direct://" }
        fun addBypassRule(bypassRule: String): Builder = apply { bypassRules += bypassRule }
        fun bypassSimpleHostnames(): Builder = this
        fun removeImplicitRules(): Builder = this
        fun setReverseBypassEnabled(enabled: Boolean): Builder = this

        fun build(): ProxyConfig = ProxyConfig(proxyRules.toList(), bypassRules.toList())
    }

    companion object {
        const val MATCH_HTTP = 1
        const val MATCH_HTTPS = 2
        const val MATCH_ALL_SCHEMES = 3
    }
}

class ProxyController private constructor() {

    fun setProxyOverride(
        proxyConfig: ProxyConfig,
        executor: Any?,
        listener: Runnable?,
    ) {
        listener?.run()
    }

    fun clearProxyOverride(executor: Any?, listener: Runnable?) {
        listener?.run()
    }

    companion object {
        @JvmStatic
        fun getInstance(): ProxyController = HOLDER
    }
}

private val HOLDER = ProxyController()
