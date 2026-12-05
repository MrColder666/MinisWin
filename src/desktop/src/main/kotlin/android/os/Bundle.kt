package android.os

/** `android.os.Bundle` on the desktop: a string-keyed map. */
class Bundle {
    private val map = HashMap<String, Any?>()

    fun putString(key: String, value: String?) = apply { map[key] = value }
    fun putInt(key: String, value: Int) = apply { map[key] = value }
    fun putLong(key: String, value: Long) = apply { map[key] = value }
    fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }
    fun putStringArrayList(key: String, value: ArrayList<String>?) = apply { map[key] = value }
    fun putParcelable(key: String, value: Any?) = apply { map[key] = value }
    fun putFloat(key: String, value: Float) = apply { map[key] = value }
    fun putDouble(key: String, value: Double) = apply { map[key] = value }
    fun putByte(key: String, value: Byte) = apply { map[key] = value }
    fun putShort(key: String, value: Short) = apply { map[key] = value }
    fun putChar(key: String, value: Char) = apply { map[key] = value }
    fun putCharSequence(key: String, value: CharSequence?) = apply { map[key] = value }
    fun putBundle(key: String, value: Bundle?) = apply { map[key] = value }
    fun putStringArray(key: String, value: Array<String>?) = apply { map[key] = value }
    fun putIntArray(key: String, value: IntArray?) = apply { map[key] = value }
    fun putBooleanArray(key: String, value: BooleanArray?) = apply { map[key] = value }
    fun putParcelableArrayList(key: String, value: ArrayList<Any?>?) = apply { map[key] = value }
    fun putAll(other: Map<String, Any?>) = apply { map.putAll(other) }
    fun putAny(key: String, value: Any?) = apply { map[key] = value }

    fun getString(key: String): String? = map[key] as? String
    fun getInt(key: String, defValue: Int = 0): Int = (map[key] as? Number)?.toInt() ?: defValue
    fun getLong(key: String, defValue: Long = 0L): Long = (map[key] as? Number)?.toLong() ?: defValue
    fun getBoolean(key: String, defValue: Boolean = false): Boolean = map[key] as? Boolean ?: defValue
    fun containsKey(key: String): Boolean = map.containsKey(key)
    fun getStringArrayList(key: String): ArrayList<String>? = map[key] as? ArrayList<String>
    fun getCharSequence(key: String): CharSequence? = map[key] as? CharSequence
    fun getSerializable(key: String): Any? = map[key]
    fun getParcelable(key: String): Any? = map[key]
    fun keySet(): Set<String> = map.keys
    fun remove(key: String) { map.remove(key) }
    fun isEmpty(): Boolean = map.isEmpty()
    fun all(): Map<String, Any?> = map
    fun size(): Int = map.size
    fun getFloat(key: String, defValue: Float = 0f): Float = (map[key] as? Number)?.toFloat() ?: defValue
    fun getDouble(key: String, defValue: Double = 0.0): Double = (map[key] as? Number)?.toDouble() ?: defValue
    fun getBundle(key: String): Bundle? = map[key] as? Bundle
}
