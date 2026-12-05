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
        private var shortLabel: CharSequence? = null
        private var longLabel: CharSequence? = null
        private var icon: IconCompat? = null
        private var intent: Intent? = null

        fun setShortLabel(shortLabel: CharSequence?): Builder = apply { this.shortLabel = shortLabel }
        fun setLongLabel(longLabel: CharSequence?): Builder = apply { this.longLabel = longLabel }
        fun setIcon(icon: IconCompat?): Builder = apply { this.icon = icon }
        fun setIntent(intent: Intent?): Builder = apply { this.intent = intent }

        fun build(): ShortcutInfoCompat =
            ShortcutInfoCompat(id, shortLabel, longLabel, icon, intent)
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
