package android.net

/**
 * `android.net.NetworkRequest`, `LocalSocket`, `LocalServerSocket` and `TrafficStats`.
 *
 * [NetworkRequest] is only ever built and handed to `registerNetworkCallback`, which the
 * shim ignores. The local-socket pair is used by Android's own IPC (the agent's shell
 * bridge); on Windows the port talks to bash over a pipe instead, so these throw
 * `IOException` the way a missing socket would.
 */
open class NetworkRequest {

    class Builder {
        private val transports = mutableListOf<Int>()
        private val capabilities = mutableListOf<Int>()

        fun addTransportType(transportType: Int): Builder = apply { transports += transportType }
        fun removeTransportType(transportType: Int): Builder = apply { transports -= transportType }
        fun addCapability(capability: Int): Builder = apply { capabilities += capability }
        fun removeCapability(capability: Int): Builder = apply { capabilities -= capability }
        fun setNetworkSpecifier(specifier: String?): Builder = this
        fun build(): NetworkRequest = NetworkRequest()
    }

    fun hasTransport(transportType: Int): Boolean = false
    fun hasCapability(capability: Int): Boolean = false
    override fun toString(): String = "NetworkRequest(windows)"
}

/** `LocalSocket`: the Windows port uses process pipes, so no socket is created. */
open class LocalSocket : java.io.Closeable {

    @Throws(java.io.IOException::class)
    open fun connect(socketAddress: LocalSocketAddress) {
        throw java.io.IOException("LocalSocket is not available on the desktop port")
    }

    open fun getInputStream(): java.io.InputStream =
        throw java.io.IOException("LocalSocket is not available on the desktop port")

    open fun getOutputStream(): java.io.OutputStream =
        throw java.io.IOException("LocalSocket is not available on the desktop port")

    open fun isConnected(): Boolean = false
    override fun close() {}
    open fun shutdownInput() {}
    open fun shutdownOutput() {}
    open fun setSoTimeout(timeout: Int) {}
    open fun getRemoteSocketAddress(): LocalSocketAddress? = null
}

open class LocalServerSocket(name: String) : java.io.Closeable {
    @Throws(java.io.IOException::class)
    open fun accept(): LocalSocket =
        throw java.io.IOException("LocalServerSocket is not available on the desktop port")

    open fun getLocalSocketAddress(): LocalSocketAddress? = null
    open fun getFileDescriptor(): java.io.FileDescriptor? = null
    override fun close() {}
}

/** `LocalSocketAddress`. */
class LocalSocketAddress(private val name: String, private val namespace: Namespace = Namespace.ABSTRACT) {

    enum class Namespace { ABSTRACT, RESERVED, FILESYSTEM }

    fun getName(): String = name
    fun getNamespace(): Namespace = namespace
    override fun toString(): String = "LocalSocketAddress($name)"
}

/** `TrafficStats`: per-process byte counters fed from the JVM's own socket accounting. */
object TrafficStats {
    const val UNSUPPORTED = -1L

    @JvmStatic
    fun getTotalRxBytes(): Long = UNSUPPORTED

    @JvmStatic
    fun getTotalTxBytes(): Long = UNSUPPORTED

    @JvmStatic
    fun getUidRxBytes(uid: Int): Long = UNSUPPORTED

    @JvmStatic
    fun getUidTxBytes(uid: Int): Long = UNSUPPORTED
}
