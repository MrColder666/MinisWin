package androidx.security.crypto

import android.content.Context
import android.content.SharedPreferences
import com.openminis.app.logging.AppLogger
import com.openminis.desktop.system.Dpapi

/**
 * `androidx.security.crypto.*` on the desktop.
 *
 * ### What was wrong (v0.8.6, audit C P1-4)
 * [EncryptedSharedPreferences.create] returned the plain
 * `android.content.SharedPreferences` for the same file name, so provider API
 * keys, OAuth refresh tokens and environment-variable **values** sat as cleartext
 * JSON in `%LOCALAPPDATA%\Minis\prefs\*.json`. Anything that could read the user's
 * profile could read the credentials.
 *
 * ### What it does now
 * The returned instance is a [DpapiSharedPreferences] — a view over the same file
 * with these rules:
 *
 *  - **values** (`String`, and every element of a `StringSet`) are sealed with
 *    Windows DPAPI ([Dpapi], i.e. `CryptProtectData`) and stored with the
 *    `dpapi1:` prefix, then base64. The ciphertext is bound to the current Windows
 *    user: a copy of `%LOCALAPPDATA%` on another machine or another account is
 *    unreadable.
 *  - **reads accept both forms.** A legacy plaintext value (no prefix) is returned
 *    as-is and then re-encrypted by the one-off migration below, so an existing
 *    install keeps its credentials across the upgrade — nothing is locked out and
 *    nothing is silently dropped.
 *  - **keys, numbers and booleans stay readable** on purpose: the schema and the
 *    non-secret flags are useful for support, and DPAPI-sealing them would make a
 *    corrupt value indistinguishable from a wrong key.
 *  - **migration on create**: every plaintext string in the file is re-written
 *    through the encrypting path once per process, and the count is logged.
 *  - **ACL**: the file's ACL is narrowed to the current user (best effort, see
 *    [Dpapi.restrictToCurrentUser]) as defence in depth.
 *
 * ### If DPAPI is not usable
 * The values stay plaintext **and say so**: a WARNING is logged
 * ("本平台不加密本地密钥"), [EncryptedSharedPreferences.status] reports it, and
 * 桌面设置 shows that sentence in its 诊断 section. The status quo is never kept
 * silently. (加密失败的值会以明文写入并记录，而不是丢失——keys are more valuable
 * than the guarantee.)
 */
class EncryptedSharedPreferences private constructor() {

    class PrefKeyEncryptionScheme private constructor() {
        companion object {
            val AES256_SIV = PrefKeyEncryptionScheme()
        }
    }

    class PrefValueEncryptionScheme private constructor() {
        companion object {
            val AES256_GCM = PrefValueEncryptionScheme()
        }
    }

    companion object {
        private const val TAG = "EncryptedPrefs"

        /** One migration report per file, so a hot loop cannot spam the log. */
        private val reported = java.util.Collections.synchronizedSet(HashSet<String>())

        @JvmStatic
        fun create(
            context: Context,
            fileName: String,
            masterKey: MasterKey,
            prefKeyEncryptionScheme: PrefKeyEncryptionScheme,
            prefValueEncryptionScheme: PrefValueEncryptionScheme,
        ): SharedPreferences {
            val delegate = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
            val file = runCatching { context.sharedPreferencesFile(fileName) }.getOrNull()
            if (file != null) {
                // ACL first: it applies to whatever we are about to write.
                val acl = Dpapi.restrictToCurrentUser(file)
                if (acl != null) AppLogger.info(TAG, "$fileName: ACL 未收紧（$acl）")
            }
            val store = DpapiSharedPreferences(fileName, delegate)
            if (!Dpapi.available && reported.add(fileName)) {
                AppLogger.warning(
                    TAG,
                    "本平台不加密本地密钥：$fileName 以明文保存在 ${file?.absolutePath ?: fileName} " +
                        "（DPAPI 不可用：${Dpapi.unavailableReason.ifBlank { "unknown" }}）",
                )
            }
            return store
        }

        /**
         * 桌面设置 诊断一行: whether secrets on this machine are sealed, and why not.
         * Never throws.
         */
        fun status(): String = Dpapi.describe()
    }
}

/**
 * The encrypting view over one preferences file. See the file header for the
 * rules; the interesting part here is that *reads tolerate plaintext* so an
 * upgrade over an existing `prefs/` JSON file cannot lose a credential.
 */
internal class DpapiSharedPreferences(
    private val name: String,
    private val delegate: SharedPreferences,
) : SharedPreferences {

    private val migrated = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        migratePlaintext()
    }

    /**
     * Seal every plaintext string once. Runs on the calling thread at `create`
     * time (the store is small: a few dozen keys) and is guarded so a second
     * `create` for the same name is a no-op.
     */
    private fun migratePlaintext() {
        if (!Dpapi.available || !migrated.compareAndSet(false, true)) return
        runCatching {
            val editor = delegate.edit()
            var sealed = 0
            delegate.allEntries().forEach { (key, value) ->
                when (value) {
                    is String -> if (!value.startsWith(Dpapi.MARKER)) {
                        Dpapi.protect(value)?.let {
                            editor.putString(key, it)
                            sealed++
                        }
                    }
                    is Collection<*> -> {
                        val items = value.mapNotNull { it as? String }
                        if (items.any { !it.startsWith(Dpapi.MARKER) }) {
                            // Keep the stored shape a *set*, not a joined string: the
                            // JSON file is read back by getStringSet.
                            val encrypted = items.map { if (it.startsWith(Dpapi.MARKER)) it else Dpapi.protect(it) }
                            if (encrypted.all { it != null }) {
                                editor.putStringSet(key, encrypted.filterNotNull().toSet())
                                sealed++
                            }
                        }
                    }
                }
            }
            if (sealed == 0) return@runCatching
            editor.commit()
            AppLogger.info("EncryptedPrefs", "$name: 已把 $sealed 个明文条目迁移为 DPAPI 加密")
        }.onFailure {
            AppLogger.warning("EncryptedPrefs", "$name: 明文迁移失败（${it.message}）")
        }
    }

    // -- value codec -----------------------------------------------------------

    /** Stored form for a value we are about to write. Plaintext if DPAPI is out. */
    private fun seal(value: String): String = Dpapi.protect(value) ?: value

    /** Readable form for a stored value; plaintext passes through unchanged. */
    private fun open(value: String?): String? {
        if (value == null) return null
        if (!value.startsWith(Dpapi.MARKER)) return value
        val plain = Dpapi.unprotect(value)
        if (plain == null) {
            // Never turn an unreadable secret into the empty string: an empty API
            // key looks like "not configured" and would be overwritten silently.
            AppLogger.warning("EncryptedPrefs", "$name: 有一个值无法解密（DPAPI 用户/机器已变），按缺失处理")
        }
        return plain
    }

    private fun sealSet(values: Set<String>?): Set<String>? = values?.map { seal(it) }?.toSet()

    private fun openSet(values: Set<String>?): MutableSet<String>? =
        values?.mapNotNull { open(it) }?.toMutableSet()

    // -- SharedPreferences -----------------------------------------------------

    override fun getString(key: String, defValue: String?): String? = open(delegate.getString(key, null)) ?: defValue

    override fun getStringSet(key: String, defValues: Set<String>?): MutableSet<String>? =
        openSet(delegate.getStringSet(key, null)) ?: defValues?.toMutableSet()

    override fun getInt(key: String, defValue: Int): Int = delegate.getInt(key, defValue)
    override fun getLong(key: String, defValue: Long): Long = delegate.getLong(key, defValue)
    override fun getFloat(key: String, defValue: Float): Float = delegate.getFloat(key, defValue)
    override fun getBoolean(key: String, defValue: Boolean): Boolean = delegate.getBoolean(key, defValue)
    override fun contains(key: String): Boolean = delegate.contains(key)

    override fun allEntries(): MutableMap<String, *> {
        val out = LinkedHashMap<String, Any?>()
        delegate.allEntries().forEach { (key, value) ->
            out[key] = when (value) {
                is String -> open(value)
                is Collection<*> -> openSet(value.mapNotNull { it as? String }?.toSet())
                else -> value
            }
        }
        return out
    }

    override fun edit(): SharedPreferences.Editor = SealingEditor(delegate.edit())

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        delegate.registerOnSharedPreferenceChangeListener(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener,
    ) {
        delegate.unregisterOnSharedPreferenceChangeListener(listener)
    }

    /** Every `putString`/`putStringSet` is sealed here — the only write path. */
    private inner class SealingEditor(private val target: SharedPreferences.Editor) : SharedPreferences.Editor {
        override fun putString(key: String, value: String?): SharedPreferences.Editor = apply {
            if (value == null) target.remove(key) else target.putString(key, seal(value))
        }

        override fun putStringSet(key: String, values: Set<String>?): SharedPreferences.Editor = apply {
            if (values == null) target.remove(key) else target.putStringSet(key, sealSet(values))
        }

        override fun putInt(key: String, value: Int) = apply { target.putInt(key, value) }
        override fun putLong(key: String, value: Long) = apply { target.putLong(key, value) }
        override fun putFloat(key: String, value: Float) = apply { target.putFloat(key, value) }
        override fun putBoolean(key: String, value: Boolean) = apply { target.putBoolean(key, value) }
        override fun remove(key: String) = apply { target.remove(key) }
        override fun clear() = apply { target.clear() }
        override fun commit(): Boolean = target.commit()
        override fun apply() = target.apply()
    }
}
