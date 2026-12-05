package android.content

import java.io.File

/**
 * `SharedPreferences` on the desktop: same API, JSON-ish key/value file under
 * %LOCALAPPDATA%\Minis\prefs, written on apply()/commit().
 */
interface SharedPreferences {
    fun getString(key: String, defValue: String?): String?
    fun getStringSet(key: String, defValues: Set<String>?): MutableSet<String>?
    fun getInt(key: String, defValue: Int): Int
    fun getLong(key: String, defValue: Long): Long
    fun getFloat(key: String, defValue: Float): Float
    fun getBoolean(key: String, defValue: Boolean): Boolean
    fun contains(key: String): Boolean
    /**
     * `SharedPreferences.getAll()`, as Android's Java accessor pair — which Kotlin
     * call sites read as the property [all]. Only one spelling can exist (both would
     * be `getAll()` on the JVM), and every caller in the compiled set uses `all`.
     */
    fun allEntries(): MutableMap<String, *>

    /** Android spells the whole map `all()` in the platform source; ported code reads it that way. */
    val all: Map<String, Any?>
        get() = allEntries() as Map<String, Any?>
    fun edit(): Editor
    fun registerOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener)
    fun unregisterOnSharedPreferenceChangeListener(listener: OnSharedPreferenceChangeListener)

    interface Editor {
        fun putString(key: String, value: String?): Editor
        fun putStringSet(key: String, values: Set<String>?): Editor
        fun putInt(key: String, value: Int): Editor
        fun putLong(key: String, value: Long): Editor
        fun putFloat(key: String, value: Float): Editor
        fun putBoolean(key: String, value: Boolean): Editor
        fun remove(key: String): Editor
        fun clear(): Editor
        fun commit(): Boolean
        fun apply()
    }

    fun interface OnSharedPreferenceChangeListener {
        fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences, key: String?)
    }
}

class FileSharedPreferences(private val file: File) : SharedPreferences {

    private val map: MutableMap<String, Any?> = LinkedHashMap()
    private val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    init { load() }

    @Synchronized
    private fun load() {
        if (!file.exists()) return
        runCatching {
            val text = file.readText()
            if (text.isBlank()) return
            org.json.JSONObject(text).keys().forEach { k -> map[k] = org.json.JSONObject(text).opt(k) }
        }
    }

    @Synchronized
    private fun save() {
        file.parentFile?.mkdirs()
        val json = org.json.JSONObject()
        map.forEach { (k, v) -> json.put(k, v ?: org.json.JSONObject.NULL) }
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.toString())
        if (!tmp.renameTo(file)) { file.writeText(json.toString()); tmp.delete() }
    }

    override fun getString(key: String, defValue: String?): String? = map[key] as? String ?: defValue
    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?): MutableSet<String>? =
        (map[key] as? Collection<*>)?.mapNotNull { it as? String }?.toMutableSet() ?: defValues?.toMutableSet()
    override fun getInt(key: String, defValue: Int): Int = (map[key] as? Number)?.toInt() ?: defValue
    override fun getLong(key: String, defValue: Long): Long = (map[key] as? Number)?.toLong() ?: defValue
    override fun getFloat(key: String, defValue: Float): Float = (map[key] as? Number)?.toFloat() ?: defValue
    override fun getBoolean(key: String, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
    override fun contains(key: String): Boolean = map.containsKey(key)
    override fun allEntries(): MutableMap<String, *> = LinkedHashMap(map)

    override fun edit(): SharedPreferences.Editor = EditorImpl()

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners += listener
    }

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        listeners -= listener
    }

    private inner class EditorImpl : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private val removed = HashSet<String>()
        private var clearAll = false

        override fun putString(key: String, value: String?) = apply { pending[key] = value; }
        override fun putStringSet(key: String, values: Set<String>?) = apply { pending[key] = values?.toList(); }
        override fun putInt(key: String, value: Int) = apply { pending[key] = value }
        override fun putLong(key: String, value: Long) = apply { pending[key] = value }
        override fun putFloat(key: String, value: Float) = apply { pending[key] = value }
        override fun putBoolean(key: String, value: Boolean) = apply { pending[key] = value }
        override fun remove(key: String) = apply { removed += key }
        override fun clear() = apply { clearAll = true }

        override fun commit(): Boolean {
            if (clearAll) map.clear()
            removed.forEach { map.remove(it) }
            pending.forEach { (k, v) -> map[k] = v }
            save()
            listeners.toList().forEach { l -> (pending.keys + removed).forEach { k -> l.onSharedPreferenceChanged(this@FileSharedPreferences, k) } }
            return true
        }

        override fun apply() { commit() }
    }
}
