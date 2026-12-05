package androidx.core.content.pm

import android.content.Context
import android.content.Intent
import androidx.core.graphics.drawable.IconCompat

/**
 * `androidx.core.content.pm.ShortcutInfoCompat` / `ShortcutManagerCompat` on the
 * desktop.
 *
 * "Pin to home screen" has no Windows counterpart: [ShortcutManagerCompat.isRequestPinShortcutSupported]
 * answers false so the UI takes its "unsupported" branch instead of promising
 * something it cannot do, and [ShortcutManagerCompat.requestPinShortcut] is a
 * no-op.
 */
class ShortcutInfoCompat private constructor(
    val id: String,
    val shortLabel: CharSequence?,
    val longLabel: CharSequence?,
    val icon: IconCompat?,
    val intent: Intent?,
) {
    class Builder(private val context: Context?, private val id: String) {
        private var shortLabelValue: CharSequence? = null
        private var longLabelValue: CharSequence? = null
        private var iconValue: IconCompat? = null
        private var intentValue: Intent? = null

        fun setShortLabel(shortLabel: CharSequence?): Builder = apply { shortLabelValue = shortLabel }
        fun setLongLabel(longLabel: CharSequence?): Builder = apply { longLabelValue = longLabel }
        fun setIcon(icon: IconCompat?): Builder = apply { iconValue = icon }
        fun setIntent(intent: Intent?): Builder = apply { intentValue = intent }

        fun build(): ShortcutInfoCompat =
            ShortcutInfoCompat(id, shortLabelValue, longLabelValue, iconValue, intentValue)
    }
}

object ShortcutManagerCompat {

    @JvmStatic
    fun isRequestPinShortcutSupported(context: Context): Boolean = false

    @JvmStatic
    fun requestPinShortcut(
        context: Context,
        shortcutInfo: ShortcutInfoCompat,
        resultCallback: Any?,
    ): Boolean = false

    @JvmStatic
    fun getMaxShortcutCountPerActivity(context: Context): Int = 0

    @JvmStatic
    fun removeAllDynamicShortcuts(context: Context) {
        // Nothing was registered.
    }
}
