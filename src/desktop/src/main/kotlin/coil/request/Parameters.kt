package coil.request

/**
 * Per-request parameters — Coil 2's `coil.request.Parameters`.
 *
 * Upstream stores data here and reads it back from inside a custom [Fetcher] or
 * [coil.key.Keyer]: `ui/MinisImageFetcher` writes/reads the owning chat session
 * under `MinisImageFetcher.SESSION_PARAM`, and
 * `ui/markdown/MarkdownText` sets it with `ImageRequest.Builder.setParameter`.
 *
 * `value<T>(...)` is a *member* (not an extension) on purpose: upstream calls
 * `options.parameters.value<String>(SESSION_PARAM)` without importing anything
 * from `coil.request`, which only resolves if the function lives on the class.
 */
class Parameters(
    private val entriesMap: Map<String, Any?> = emptyMap(),
) : Map<String, Any?> by entriesMap {

    /** The value stored under [key] cast to `T`, or [default] when absent/mismatched. */
    inline fun <reified T : Any> value(key: String, default: T? = null): T? =
        (this[key] as? T) ?: default

    /** [value] as a string, for use in a cache key. */
    inline fun <reified T : Any> cacheKey(key: String): String? {
        val value = value<T>(key) ?: return null
        return value.toString()
    }

    override fun toString(): String = "Parameters($entriesMap)"

    companion object {
        /** No parameters. */
        @JvmField
        val EMPTY: Parameters = Parameters()
    }
}

/** Copy these parameters with [key] set to [value]. */
fun Parameters.withParameter(key: String, value: Any?, cacheKey: String? = null): Parameters {
    val copy = LinkedHashMap<String, Any?>(this)
    copy[key] = value
    return Parameters(copy)
}
