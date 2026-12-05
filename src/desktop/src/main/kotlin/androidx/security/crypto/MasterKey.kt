package androidx.security.crypto

import android.content.Context

/**
 * `androidx.security.crypto.MasterKey` on the desktop.
 *
 * A holder for the alias and the key scheme the caller asked for; nothing is
 * generated, because `EncryptedSharedPreferences.create` does not need a key
 * here (see that class for why). `MasterKey.DEFAULT_MASTER_KEY_ALIAS` has to
 * still be a stable string: `EncryptedPrefsFactory` uses it to probe/delete the
 * AndroidKeyStore entry and only reaches that code when `create` throws.
 */
class MasterKey private constructor(
    val keyAlias: String,
    val keyScheme: KeyScheme,
    val context: Context?,
) {

    class KeyScheme private constructor(val name: String) {
        companion object {
            val AES256_GCM = KeyScheme("AES256_GCM")
            val AES256_SIV = KeyScheme("AES256_SIV")
        }
    }

    class Builder(private val context: Context, private val keyAlias: String) {
        private var keyScheme: KeyScheme = KeyScheme.AES256_GCM

        fun setKeyScheme(keyScheme: KeyScheme): Builder = apply { this.keyScheme = keyScheme }
        fun setUserAuthenticationRequired(required: Boolean): Builder = this
        fun setKeySize(keySize: Int): Builder = this

        fun build(): MasterKey = MasterKey(keyAlias, keyScheme, context)
    }

    companion object {
        const val DEFAULT_MASTER_KEY_ALIAS = "_androidx_security_master_key_"
    }
}
