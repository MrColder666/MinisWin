package android.net

/**
 * Connectivity on the desktop. Windows always reports a network; upstream uses
 * these types to react to connectivity changes, so the stub stays "online".
 */
class Network(val name: String = "windows") {
    override fun toString(): String = name
}

class NetworkCapabilities {
    fun hasCapability(capability: Int): Boolean = true
    fun hasTransport(transport: Int): Boolean = true

    companion object {
        const val NET_CAPABILITY_INTERNET = 12
        const val NET_CAPABILITY_VALIDATED = 16
        const val TRANSPORT_WIFI = 1
        const val TRANSPORT_CELLULAR = 0
        const val TRANSPORT_ETHERNET = 3
        const val TRANSPORT_VPN = 4
    }
}

class LinkProperties {
    var interfaceName: String? = "Ethernet"
    val linkAddresses: List<String> get() = emptyList()
    val dnsServers: List<java.net.InetAddress> get() = emptyList()
}

open class ConnectivityManager {

    interface NetworkCallback {
        fun onAvailable(network: Network) {}
        fun onLost(network: Network) {}
        fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {}
    }

    open val activeNetwork: Network get() = Network()
    open fun getActiveNetworkInfo(): NetworkInfo = NetworkInfo()
    open fun getNetworkCapabilities(network: Network): NetworkCapabilities = NetworkCapabilities()
    open fun registerDefaultNetworkCallback(callback: NetworkCallback) {}
    open fun unregisterNetworkCallback(callback: NetworkCallback) {}
    open fun addDefaultNetworkActiveListener(listener: Runnable) {}
    open fun isDefaultNetworkActive(): Boolean = true
    open fun getLinkProperties(network: Network): LinkProperties = LinkProperties()
}

class NetworkInfo {
    fun isConnected(): Boolean = true
    fun isAvailable(): Boolean = true
    fun getTypeName(): String = "ETHERNET"
    fun getSubtypeName(): String = ""
    val type: Int get() = 9
}

/** Legacy `WifiManager` bits upstream touches for the local IP. */
open class WifiManager {
    data class WifiInfo(val ipAddress: Int = 0x7f000001, val macAddress: String = "00:00:00:00:00:00")
    open fun getConnectionInfo(): WifiInfo = WifiInfo()
    open fun isWifiEnabled(): Boolean = false
}
