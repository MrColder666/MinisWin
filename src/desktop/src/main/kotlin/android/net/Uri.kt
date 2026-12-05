package android.net

/**
 * `android.net.Uri` on the desktop. Upstream treats it as an opaque value
 * (`parse`, `toString`, `lastPathSegment`, `scheme`) — mostly for file:// and
 * content:// links — so a thin wrapper over java.net.URI covers it.
 */
class Uri private constructor(private val raw: String) {

    val scheme: String? get() = runCatching { java.net.URI(raw).scheme }.getOrNull()
    val host: String? get() = runCatching { java.net.URI(raw).host }.getOrNull()
    val port: Int get() = runCatching { java.net.URI(raw).port }.getOrDefault(-1)
    val path: String? get() = runCatching { java.net.URI(raw).path }.getOrNull() ?: raw.substringAfter("://", raw)

    val lastPathSegment: String?
        get() = path?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }

    val query: String? get() = runCatching { java.net.URI(raw).query }.getOrNull()
    val fragment: String? get() = runCatching { java.net.URI(raw).fragment }.getOrNull()

    fun getQueryParameter(key: String): String? =
        query?.split('&')?.mapNotNull { part ->
            val i = part.indexOf('='); if (i <= 0) null else part.substring(0, i) to part.substring(i + 1)
        }?.firstOrNull { it.first == key }?.second

    override fun toString(): String = raw
    override fun equals(other: Any?): Boolean = other is Uri && other.raw == raw
    override fun hashCode(): Int = raw.hashCode()

    companion object {
        @JvmStatic fun parse(uriString: String): Uri = Uri(uriString)
        @JvmStatic fun fromFile(file: java.io.File): Uri = Uri(file.toURI().toString())
    }
}
