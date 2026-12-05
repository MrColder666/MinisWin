package coil.memory

/**
 * Coil 2's `coil.memory.MemoryCachePolicy`, honoured by the desktop loader.
 *
 * The cache it controls is a byte-budgeted LRU of decoded drawables keyed by the
 * request's computed cache key (see [coil.key.Keyer]). It matters in this app
 * because a streaming markdown reply recomposes on every token: without it, each
 * frame would re-read and re-decode the same PNG.
 */
enum class MemoryCachePolicy {

    /** Read and write. */
    ENABLED,

    /** Read, but never store new entries. */
    READ_ONLY,

    /** Store new entries, but never serve from the cache. */
    WRITE_ONLY,

    /** Neither read nor write. */
    DISABLED;

    /** True when a cached value may be served. */
    val isReadEnabled: Boolean get() = this == ENABLED || this == READ_ONLY

    /** True when a decoded value may be stored. */
    val isWriteEnabled: Boolean get() = this == ENABLED || this == WRITE_ONLY

    companion object {
        /** [ENABLED] or [DISABLED]. */
        @JvmStatic
        fun fromEnabled(enable: Boolean): MemoryCachePolicy = if (enable) ENABLED else DISABLED
    }
}
