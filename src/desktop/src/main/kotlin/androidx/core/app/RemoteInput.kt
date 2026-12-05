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
    var allowsFreeForm: Boolean = true
    var choiceList: Array<CharSequence>? = null
    var extrasBundle: android.os.Bundle? = null

    class Builder(private val resultKey: CharSequence?) {
        private var labelText: CharSequence? = null
        private var freeForm = true
        private var choiceValues: Array<CharSequence>? = null
        private var extrasBundle: android.os.Bundle? = null

        fun setLabel(label: CharSequence?): Builder = apply { labelText = label }
        fun setAllowFreeFormInput(allow: Boolean): Builder =
            apply { freeForm = allow }
        fun setChoices(choices: Array<CharSequence>?): Builder = apply { choiceValues = choices }
        fun addExtras(extras: android.os.Bundle?): Builder = apply { extrasBundle = extras }

        fun build(): RemoteInput = RemoteInput(resultKey, labelText).also {
            it.allowsFreeForm = freeForm
            it.choiceList = choiceValues
            it.extrasBundle = extrasBundle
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
