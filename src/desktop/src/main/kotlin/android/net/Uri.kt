package android.net

/**
 * `android.net.Uri` on the desktop. Upstream treats it as an opaque value
 * (`parse`, `toString`, `lastPathSegment`, `scheme`) — mostly for file:// and
 * content:// links — so a thin wrapper over java.net.URI covers it.
 */
class Uri private constructor(private val raw: String) {

    val scheme: String? get() = runCatching { java.net.URI(raw).scheme }.getOrNull()
    val authority: String?
        get() = raw.substringAfter("://", "").substringBefore('/').substringBefore('?')
            .takeIf { it.isNotEmpty() }

    val host: String? get() = runCatching { java.net.URI(raw).host }.getOrNull()
    val port: Int get() = runCatching { java.net.URI(raw).port }.getOrDefault(-1)
    val path: String? get() = runCatching { java.net.URI(raw).path }.getOrNull() ?: raw.substringAfter("://", raw)

    /** Android declares this nullable; upstream dereferences it directly. */
    val lastPathSegment: String
        get() = (path?.trimEnd('/')?.substringAfterLast('/')?.takeIf { it.isNotEmpty() }).orEmpty()

    /** `getPathSegments()`: the decoded path split on '/', without empty segments. */
    val pathSegments: List<String>
        get() = (path ?: "").split('/').filter { it.isNotEmpty() }.map { decode(it) }

    val query: String? get() = runCatching { java.net.URI(raw).query }.getOrNull()
    val fragment: String? get() = runCatching { java.net.URI(raw).fragment }.getOrNull()

    fun getQueryParameter(key: String): String? =
        query?.split('&')?.mapNotNull { part ->
            val i = part.indexOf('='); if (i <= 0) null else part.substring(0, i) to part.substring(i + 1)
        }?.firstOrNull { it.first == key }?.second

    override fun toString(): String = raw
    override fun equals(other: Any?): Boolean = other is Uri && other.raw == raw
    override fun hashCode(): Int = raw.hashCode()

    /**
     * `Uri.Builder` — upstream chains `Uri.parse(x).buildUpon().appendPath(y).build()`.
     */
    class Builder {
        private var scheme: String? = null
        private var authority: String? = null
        private val segments = mutableListOf<String>()
        private val queryParams = mutableListOf<Pair<String, String?>>()
        private var fragment: String? = null

        fun scheme(scheme: String?): Builder = apply { this.scheme = scheme }
        fun authority(authority: String?): Builder = apply { this.authority = authority }
        fun path(path: String?): Builder = apply { if (!path.isNullOrEmpty()) segments += path.trim('/') }
        fun appendPath(path: String?): Builder = apply { if (!path.isNullOrEmpty()) segments += path }
        fun appendPath(segment: List<String>?): Builder = apply { segment?.forEach { segments += it } }
        fun appendQueryParameter(key: String?, value: String?): Builder =
            apply { if (key != null) queryParams += key to value }
        fun fragment(fragment: String?): Builder = apply { this.fragment = fragment }
        fun clearQuery(): Builder = apply { queryParams.clear() }
        fun encodedPath(path: String?): Builder = path(path)

        fun build(): Uri {
            val sb = StringBuilder()
            if (scheme != null) sb.append(scheme).append("://")
            if (authority != null) sb.append(authority)
            segments.forEach { sb.append('/').append(Uri.encode(it)) }
            if (queryParams.isNotEmpty()) {
                sb.append('?')
                sb.append(queryParams.joinToString("&") { (k, v) -> if (v == null) Uri.encode(k) else "${Uri.encode(k)}=${Uri.encode(v)}" })
            }
            if (fragment != null) sb.append('#').append(Uri.encode(fragment!!))
            return Uri(sb.toString())
        }

        override fun toString(): String = build().toString()
    }

    fun buildUpon(): Builder {
        val b = Builder()
        b.scheme(scheme)
        b.authority(host?.let { if (port >= 0) "$it:$port" else it })
        val segs = path?.trimStart('/')?.takeIf { it.isNotEmpty() }
        segs?.let { b.path(it) }
        query?.split('&')?.forEach { part ->
            if (part.isEmpty()) return@forEach
            val idx = part.indexOf('=')
            if (idx < 0) b.appendQueryParameter(Uri.decode(part), null)
            else b.appendQueryParameter(Uri.decode(part.substring(0, idx)), Uri.decode(part.substring(idx + 1)))
        }
        return b
    }

    companion object {
        /**
         * `Uri.parse` — with one desktop-specific rule (v0.8.6, audit C P1-9).
         *
         * A raw Windows path (`C:\Users\John Smith\中文 文件.png`) used to be
         * stored verbatim, so `scheme` read `"C"` (a drive letter looks like a URI
         * scheme) and every consumer that went through `java.net.URI` failed on
         * the space. `^[A-Za-z]:[\\/]` is wrapped as a `file:` URI instead —
         * percent-encoded and absolute, exactly what [fromFile] produces, so the
         * round-trip through [FileUriPaths.toFile] is byte-identical.
         */
        @JvmStatic fun parse(uriString: String): Uri =
            if (FileUriPaths.isWindowsPath(uriString)) fromFile(java.io.File(uriString.trim()))
            else Uri(uriString)
        @JvmStatic fun fromFile(file: java.io.File): Uri = Uri(file.toURI().toString())
        @JvmStatic fun fromParts(scheme: String?, ssp: String?, fragment: String?): Uri =
            Uri(listOfNotNull(scheme?.let { "$it:" }, ssp, fragment?.let { "#$it" }).joinToString(""))
        @JvmStatic fun withAppendedPath(baseUri: Uri, pathSegment: String): Uri =
            Uri(baseUri.raw.trimEnd('/') + "/" + Uri.encode(pathSegment))
        @JvmStatic fun appendId(baseUri: Uri, id: Long): Uri = withAppendedPath(baseUri, id.toString())
        @JvmStatic fun getEmptyUri(): Uri = Uri("")

        /** Percent-encode everything outside the RFC 3986 unreserved set. */
        @JvmStatic fun encode(s: String): String {
            val sb = StringBuilder()
            for (byte in s.toByteArray(Charsets.UTF_8)) {
                val c = byte.toInt() and 0xFF
                val ch = c.toChar()
                if (ch.isLetterOrDigit() && c < 128 || ch in "-_.~!*'();:@&=+$,/?#[]") sb.append(ch)
                else sb.append('%').append("%02X".format(c))
            }
            return sb.toString()
        }

        @JvmStatic fun decode(s: String): String =
            runCatching { java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

        @JvmStatic val EMPTY: Uri = Uri("")
    }
}
