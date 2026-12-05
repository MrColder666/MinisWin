package androidx.security.crypto

import android.content.Context
import android.content.SharedPreferences

/**
 * `androidx.security.crypto.*` on the desktop.
 *
 * Android keeps the keyset in the AndroidKeyStore and encrypts the prefs file
 * with Tink. Windows has neither, and wrapping the file would need a key store
 * of our own — a job for the desktop platform layer, not a shim. So
 * [EncryptedSharedPreferences.create] returns the ordinary
 * `android.content.SharedPreferences` for the same file name.
 *
 * Consequence to be aware of: on the desktop these files are plain text under
 * `%LOCALAPPDATA%\Minis\prefs`. The upstream keyset-recovery machinery in
 * `EncryptedPrefsFactory` never triggers, because `create` cannot throw.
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
        @JvmStatic
        fun create(
            context: Context,
            fileName: String,
            masterKey: MasterKey,
            prefKeyEncryptionScheme: PrefKeyEncryptionScheme,
            prefValueEncryptionScheme: PrefValueEncryptionScheme,
        ): SharedPreferences = context.getSharedPreferences(fileName, Context.MODE_PRIVATE)
    }
}
