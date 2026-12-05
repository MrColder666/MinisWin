package coil.decode

/**
 * Coil 2's `coil.decode.DataSource` — where the pixels came from, for logging
 * and for cache bookkeeping.
 *
 * Upstream's `ui/MinisImageFetcher` returns [DISK] from its `SourceResult`, and
 * the desktop loader reports [NETWORK] for http(s) loads and [MEMORY_CACHE] on a
 * memory-cache hit.
 */
enum class DataSource {
    MEMORY_CACHE,
    MEMORY,
    DISK,
    NETWORK,
}
