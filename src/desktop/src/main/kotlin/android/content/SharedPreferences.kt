package android.content

import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * `SharedPreferences` on the desktop: same API, JSON key/value file under
 * `%LOCALAPPDATA%\Minis\prefs`, written on `apply()`/`commit()`.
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

/**
 * The JSON file behind [SharedPreferences].
 *
 * Two failure modes of the pre-0.8.4 version are fixed here, both of them silent
 * data loss:
 *
 *  - **A malformed file was swallowed.** `load()` wrapped the parse in `runCatching`,
 *    so a truncated/corrupt `prefs/<name>.json` (a torn write, a full disk, a hand edit)
 *    produced an empty map — and the next `apply()` then *overwrote* the file with
 *    that empty map, resetting every preference in it (appearance, language, agent
 *    settings, scheduled-task defaults) with nothing in the log. Now a parse failure
 *    renames the file to `<name>.corrupt-<ts>`, logs at ERROR, keeps serving
 *    defaults, and remembers that the file was corrupt so saving writes a **fresh**
 *    file instead of pretending to repair the one we could not read.
 *  - **Writes were not durable.** The temp file was renamed over the target without
 *    being flushed to the device, so a crash or power loss could leave a zero-length
 *    or partially written file — which is exactly how the corruption above happened.
 *    The temp file is now fsync'd before the atomic rename.
 *
 * `getStringSet` also now accepts the JSON array it actually writes (upstream values
 * come back as `JSONArray`, which is not a `Collection`, so every string-set
 * preference read back as its default and the writer's set silently disappeared).
 */
class FileSharedPreferences(private val file: File) : SharedPreferences {

    private val map: MutableMap<String, Any?> = LinkedHashMap()
    private val listeners = mutableListOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    /** Set when the file existed but could not be parsed; see the class comment. */
    @Volatile
    private var corruptFileEncountered = false

    init { load() }

    @Synchronized
    private fun load() {
        if (!file.exists()) return
        val text = runCatching { file.readText() }.getOrElse {
            android.util.Log.e(TAG, "cannot read ${file.path}: ${it.message}")
            return
        }
        if (text.isBlank()) return
        try {
            val json = JSONObject(text)
            json.keys().forEach { key -> map[key] = fromJson(json.opt(key)) }
        } catch (t: Throwable) {
            // Never lose the user's file, and never overwrite what we cannot read.
            corruptFileEncountered = true
            val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
                .format(java.util.Date())
            val backup = File(file.parentFile, "${file.name}.corrupt-$stamp")
            val moved = runCatching { Files.move(file.toPath(), backup.toPath()) }.isSuccess
            android.util.Log.e(
                TAG,
                "preferences file ${file.path} is not valid JSON (${t.message}); " +
                    if (moved) {
                        "moved to ${backup.name}, serving defaults (writes go to a fresh file)"
                    } else {
                        "could not be moved aside — serving defaults and leaving it untouched"
                    },
            )
        }
    }

    /** JSON numbers/arrays come back as JSON types; map them onto plain Kotlin values. */
    private fun fromJson(value: Any?): Any? = when (value) {
        null, JSONObject.NULL -> null
        is org.json.JSONArray -> (0 until value.length()).mapNotNull { fromJson(value.opt(it)) as? String }
        is Number, is Boolean, is String -> value
        else -> value.toString()
    }

    @Synchronized
    private fun save() {
        file.parentFile?.mkdirs()
        // The move-aside above can fail (a file lock, a read-only folder). Saving over
        // a file we could not parse would destroy whatever the user had in it.
        if (corruptFileEncountered && file.exists()) {
            val backup = File(file.parentFile, "${file.name}.corrupt-${System.currentTimeMillis()}")
            if (runCatching { Files.move(file.toPath(), backup.toPath()) }.isSuccess) {
                android.util.Log.e(TAG, "unreadable ${file.path} moved to ${backup.name} before rewriting")
            } else {
                android.util.Log.e(TAG, "unreadable ${file.path} could not be moved aside; writing a fresh file anyway")
            }
            corruptFileEncountered = false
        }
        val json = JSONObject()
        map.forEach { (k, v) ->
            when (v) {
                null -> json.put(k, JSONObject.NULL)
                is Set<*> -> json.put(k, org.json.JSONArray(v.toList()))
                is Collection<*> -> json.put(k, org.json.JSONArray(v.toList()))
                else -> json.put(k, v)
            }
        }
        val payload = json.toString()
        val tmp = File(file.parentFile, file.name + ".tmp")
        try {
            FileOutputStream(tmp).use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
                out.flush()
                // fsync: the rename below is atomic, but only for a fully written file.
                out.fd.sync()
            }
            Files.move(
                tmp.toPath(),
                file.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE,
            )
        } catch (t: Throwable) {
            android.util.Log.e(TAG, "cannot save ${file.path}: ${t.message}")
            // A possibly corrupt file must not survive a failed save either.
            runCatching { tmp.delete() }
        }
    }

    override fun getString(key: String, defValue: String?): String? = map[key] as? String ?: defValue

    @Suppress("UNCHECKED_CAST")
    override fun getStringSet(key: String, defValues: Set<String>?): MutableSet<String>? =
        (map[key] as? Collection<*>)?.mapNotNull { it as? String }?.toMutableSet()
            ?: defValues?.toMutableSet()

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
        override fun putStringSet(key: String, values: Set<String>?) = apply { pending[key] = values?.toList() }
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

    private companion object {
        const val TAG = "SharedPreferences"
    }
}
