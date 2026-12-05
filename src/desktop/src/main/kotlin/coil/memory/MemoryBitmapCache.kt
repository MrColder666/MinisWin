package coil.memory

import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable

/**
 * The desktop memory cache: an LRU of decoded drawables with a byte budget.
 *
 * Sizing is by pixel area (4 bytes per pixel) rather than by object count, so one
 * 4096x4096 decode is charged what it actually costs and evicts other entries
 * before the process is asked for more memory. Nothing here is Android-specific:
 * the budget is the whole heuristic. Default 64 MB, i.e. the largest bitmap
 * `ui/DisplayBitmapLimits.MAX_DISPLAY_EDGE_PX` allows, times four.
 */
internal class MemoryBitmapCache(
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
) {

    private val entries = object : LinkedHashMap<String, Entry>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Entry>?): Boolean = false
    }

    private var sizeBytes: Long = 0L

    private class Entry(val drawable: Drawable, val bytes: Long)

    @Synchronized
    fun get(key: String): Drawable? = entries[key]?.drawable

    @Synchronized
    fun put(key: String, drawable: Drawable) {
        val bytes = drawable.pixelBytes()
        if (bytes <= 0L || bytes > maxBytes) return
        entries.remove(key)?.let { sizeBytes -= it.bytes }
        entries[key] = Entry(drawable, bytes)
        sizeBytes += bytes
        evictIfNeeded()
    }

    @Synchronized
    fun remove(key: String) {
        entries.remove(key)?.let { sizeBytes -= it.bytes }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        sizeBytes = 0L
    }

    @get:Synchronized
    val currentSizeBytes: Long get() = sizeBytes

    private fun evictIfNeeded() {
        val iterator = entries.entries.iterator()
        while (sizeBytes > maxBytes && iterator.hasNext()) {
            val eldest = iterator.next()
            sizeBytes -= eldest.value.bytes
            iterator.remove()
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES: Long = 64L * 1024L * 1024L
    }
}

/** Pixel footprint of [this], or 0 when it does not hold a bitmap. */
internal fun Drawable.pixelBytes(): Long {
    val bitmap = when (this) {
        is BitmapDrawable -> getBitmap()
        else -> null
    } ?: return 0L
    return bitmap.width.toLong() * bitmap.height.toLong() * 4L
}
