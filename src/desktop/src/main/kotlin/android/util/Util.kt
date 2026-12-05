package android.util

/**
 * `android.util.Patterns`: the framework's pre-compiled matchers. WEB_URL and
 * EMAIL_ADDRESS are the only two upstream uses, and both are the same regular
 * expressions the framework ships (Android's own definitions, trimmed of the
 * unicode-property classes the JVM regex engine spells differently).
 */
object Patterns {
    @JvmField
    val WEB_URL: java.util.regex.Pattern = java.util.regex.Pattern.compile(
        "((?:(http|https|Http|Https|rtsp|Rtsp)://(?:[a-zA-Z0-9\\$\\-\\_\\.\\+\\!\\*\\'\\(\\)\\,;\\?\\&\\=\\%\\[\\]\\{\\}\\|\\\\\\^\\~\\`\\<\\>\\#\\@\\&\\/]|\\%[a-fA-F0-9][a-fA-F0-9])+\\/?)|" +
            "(?:(?:(?:[a-zA-Z0-9\\$\\-\\_\\.\\+\\!\\*\\'\\(\\)\\,;\\?\\&\\=\\%\\[\\]\\{\\}\\|\\\\\\^\\~\\`\\<\\>\\#\\@\\&]|\\%[a-fA-F0-9][a-fA-F0-9])+\\.)+(?:[a-zA-Z]{2,}))" +
            ")(?:\\:(\\d{1,5}))?(?:\\/(?:[a-zA-Z0-9\\$\\-\\_\\.\\+\\!\\*\\'\\(\\)\\,;\\?\\&\\=\\%\\[\\]\\{\\}\\|\\\\\\^\\~\\`\\<\\>\\#\\@\\&\\/]|\\%[a-fA-F0-9][a-fA-F0-9])*)?",
        java.util.regex.Pattern.CASE_INSENSITIVE,
    )

    @JvmField
    val EMAIL_ADDRESS: java.util.regex.Pattern = java.util.regex.Pattern.compile(
        "[a-zA-Z0-9\\+\\.\\_\\%\\-]+@[a-zA-Z0-9\\-]+(\\.[a-zA-Z0-9\\-]+)+",
    )

    @JvmField
    val PHONE: java.util.regex.Pattern =
        java.util.regex.Pattern.compile("\\+?[0-9\\-\\(\\)\\ \\.]{3,}")
}

/**
 * `android.util.LruCache`, `TypedValue` and `AttributeSet`.
 *
 * [LruCache] is a real size-bounded LRU (it backs upstream's bitmap/HTML caches), built
 * on `LinkedHashMap` with access order — the same structure Android uses. The others are
 * values: `TypedValue` carries a dimension/colour with its unit, `AttributeSet` is the
 * opaque XML attribute bag a framework view constructor takes.
 */
open class LruCache<K, V>(maxSize: Int) {

    private val map = object : LinkedHashMap<K, V>(maxSize, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > maxSize
    }


    init {
        require(maxSize > 0) { "maxSize <= 0" }
    }

    @Synchronized
    open fun get(key: K): V? = map[key]

    @Synchronized
    open fun put(key: K, value: V): V? = map.put(key, value)

    @Synchronized
    open fun remove(key: K): V? = map.remove(key)

    @Synchronized
    open fun size(): Int = map.size

    @Synchronized
    open fun maxSize(): Int = map.size

    @Synchronized
    open fun snapshot(): Map<K, V> = LinkedHashMap(map)

    @Synchronized
    open fun evictAll() = map.clear()

    @Synchronized
    open fun entryRemoved(evicted: Boolean, key: K, oldValue: V, newValue: V?) {}

    @Synchronized
    open fun create(key: K): V? = null

    /** `LruCache.sizeOf(key, value)` — subclasses override it to weigh entries. */
    open fun sizeOf(key: K, value: V): Int = 1

    @Synchronized
    fun hitCount(): Int = 0

    @Synchronized
    fun missCount(): Int = 0
}

/** `TypedValue`: a resolved resource value plus its unit. */
class TypedValue {
    var type: Int = 0
    var data: Int = 0
    var string: CharSequence? = null
    var assetCookie: Int = 0
    var resourceId: Int = 0

    fun getFloat(): Float = java.lang.Float.intBitsToFloat(data)
    fun coerceToString(): CharSequence? = string ?: data.toString()

    companion object {
        const val COMPLEX_UNIT_PX = 0
        const val COMPLEX_UNIT_DIP = 1
        const val COMPLEX_UNIT_SP = 2
        const val COMPLEX_UNIT_PT = 3
        const val COMPLEX_UNIT_IN = 4
        const val COMPLEX_UNIT_MM = 5
        const val TYPE_NULL = 0x00
        const val TYPE_REFERENCE = 0x01
        const val TYPE_ATTRIBUTE = 0x02
        const val TYPE_STRING = 0x03
        const val TYPE_FLOAT = 0x04
        const val TYPE_DIMENSION = 0x05
        const val TYPE_FRACTION = 0x06
        const val TYPE_INT_DEC = 0x10
        const val TYPE_INT_HEX = 0x11
        const val TYPE_INT_BOOLEAN = 0x12
        const val TYPE_FIRST_COLOR_INT = 0x1c
        const val TYPE_LAST_COLOR_INT = 0x1f

        @JvmStatic
        fun applyDimension(unit: Int, value: Float, metrics: android.content.res.DisplayMetrics?): Float {
            val density = metrics?.density ?: 1f
            return when (unit) {
                COMPLEX_UNIT_PX -> value
                COMPLEX_UNIT_DIP -> value * density
                COMPLEX_UNIT_SP -> value * (metrics?.scaledDensity ?: density)
                COMPLEX_UNIT_PT -> value * density * (1f / 72f) * 160f
                COMPLEX_UNIT_IN -> value * density * 160f
                COMPLEX_UNIT_MM -> value * density * (1f / 25.4f) * 160f
                else -> value
            }
        }
    }
}

/** `AttributeSet`: XML attributes attached to an inflated view. */
interface AttributeSet {
    fun getAttributeCount(): Int
    fun getAttributeName(index: Int): String?
    fun getAttributeValue(index: Int): String?
    fun getAttributeValue(namespace: String?, name: String?): String?
    fun getAttributeIntValue(namespace: String?, attribute: String?, defaultValue: Int): Int
    fun getAttributeBooleanValue(namespace: String?, attribute: String?, defaultValue: Boolean): Boolean
    fun getAttributeFloatValue(namespace: String?, attribute: String?, defaultValue: Float): Float
    fun getAttributeResourceValue(namespace: String?, attribute: String?, defaultValue: Int): Int
    fun getIdAttribute(): String?
    fun getPositionDescription(): String?
}
