package androidx.core.app

import android.content.Intent

/**
 * `androidx.core.app.RemoteInput` on the desktop.
 *
 * The direct-reply text box lives on the notification, which does not exist
 * here. The builder is kept so `UserAskNotifier` can compose its actions
 * unchanged, and [getResultsFromIntent] always returns null — no reply can
 * arrive from a tray that is not there.
 */
class RemoteInput(
    val resultKey: CharSequence?,
    val label: CharSequence?,
) {
    var allowFreeFormInput: Boolean = true
    var choices: Array<CharSequence>? = null
    var extras: android.os.Bundle? = null

    class Builder(private val resultKey: CharSequence?) {
        private var label: CharSequence? = null
        private var allowFreeFormInput = true
        private var choices: Array<CharSequence>? = null
        private var extras: android.os.Bundle? = null

        fun setLabel(label: CharSequence?): Builder = apply { this.label = label }
        fun setAllowFreeFormInput(allow: Boolean): Builder =
            apply { allowFreeFormInput = allow }
        fun setChoices(choices: Array<CharSequence>?): Builder = apply { this.choices = choices }
        fun addExtras(extras: android.os.Bundle?): Builder = apply { this.extras = extras }

        fun build(): RemoteInput = RemoteInput(resultKey, label).also {
            it.allowFreeFormInput = allowFreeFormInput
            it.choices = choices
            it.extras = extras
        }
    }

    companion object {
        /**
         * Requires `android.os.Bundle.getCharSequence(key)` on the desktop
         * Bundle shim; kept as a real result type so the upstream
         * `?.getCharSequence(key)?.toString()` chain compiles.
         */
        @JvmStatic
        fun getResultsFromIntent(intent: Intent?): android.os.Bundle? = null
    }
}
