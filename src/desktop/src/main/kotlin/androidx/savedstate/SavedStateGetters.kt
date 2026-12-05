package androidx.savedstate

/**
 * Navigation for Compose Multiplatform hands screens an `androidx.savedstate.SavedState`
 * where the Android artifact handed them an `android.os.Bundle`. The upstream screens read
 * their route arguments with Bundle's typed getters (`arguments?.getString("id")`), so the
 * same getters are provided here as extensions. Missing or mistyped keys yield the same
 * defaults a Bundle would (`null` / `0` / `false`), which keeps the upstream
 * `?: fallback` idioms working unchanged.
 */
fun SavedState.getString(key: String): String? {
    val value: Any? = savedValue(key)
    return value as? String
}

fun SavedState.getInt(key: String): Int = getInt(key, 0)

fun SavedState.getInt(key: String, defaultValue: Int): Int {
    val value: Any? = savedValue(key)
    return when (value) {
        is Int -> value
        is Number -> value.toInt()
        is String -> value.toIntOrNull() ?: defaultValue
        else -> defaultValue
    }
}

fun SavedState.getLong(key: String): Long = getLong(key, 0L)

fun SavedState.getLong(key: String, defaultValue: Long): Long {
    val value: Any? = savedValue(key)
    return when (value) {
        is Long -> value
        is Number -> value.toLong()
        is String -> value.toLongOrNull() ?: defaultValue
        else -> defaultValue
    }
}

fun SavedState.getBoolean(key: String): Boolean = getBoolean(key, false)

fun SavedState.getBoolean(key: String, defaultValue: Boolean): Boolean {
    val value: Any? = savedValue(key)
    return value as? Boolean ?: defaultValue
}

fun SavedState.getFloat(key: String, defaultValue: Float = 0f): Float {
    val value: Any? = savedValue(key)
    return when (value) {
        is Number -> value.toFloat()
        is String -> value.toFloatOrNull() ?: defaultValue
        else -> defaultValue
    }
}

@Suppress("UNCHECKED_CAST")
fun SavedState.getStringArrayList(key: String): ArrayList<String>? {
    val value: Any? = savedValue(key)
    return when (value) {
        is ArrayList<*> -> value as? ArrayList<String>
        is List<*> -> value as? ArrayList<String>
        is Array<*> -> value.filterIsInstance<String>().toCollection(ArrayList())
        else -> null
    }
}

fun SavedState.containsKey(key: String): Boolean = savedValue(key) != null

fun SavedState.getCharSequence(key: String): CharSequence? {
    val value: Any? = savedValue(key)
    return value as? CharSequence
}

/**
 * The raw value of [key]. `SavedState` is a `Map` on the JVM targets of Compose
 * Multiplatform; the reflective fallback keeps the getters working if the artifact
 * ever wraps the map in a class instead.
 */
private fun SavedState.savedValue(key: String): Any? {
    val any: Any = this
    (any as? Map<*, *>)?.let { return it[key] }
    return runCatching {
        any.javaClass.methods
            .firstOrNull { it.name == "get" && it.parameterCount == 1 && it.parameterTypes[0] == String::class.java }
            ?.invoke(any, key)
    }.getOrNull()
}
