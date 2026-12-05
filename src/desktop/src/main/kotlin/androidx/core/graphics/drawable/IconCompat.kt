package androidx.core.graphics.drawable

import android.content.Context
import android.graphics.Bitmap

/**
 * `androidx.core.graphics.drawable.IconCompat` on the desktop.
 *
 * An icon pinning a shortcut has no meaning here (see
 * `ShortcutManagerCompat`), so the object just carries the bitmap/resource id
 * it was created from.
 */
class IconCompat private constructor(
    val type: Int,
    val bitmap: Bitmap?,
    val resId: Int,
) {
    fun getBitmap(): Bitmap? = bitmap
    fun getResId(): Int = resId

    companion object {
        const val TYPE_BITMAP = 1
        const val TYPE_RESOURCE = 2
        const val TYPE_ADAPTIVE_BITMAP = 5

        @JvmStatic
        fun createWithBitmap(bitmap: Bitmap): IconCompat = IconCompat(TYPE_BITMAP, bitmap, 0)

        @JvmStatic
        fun createWithAdaptiveBitmap(bitmap: Bitmap): IconCompat =
            IconCompat(TYPE_ADAPTIVE_BITMAP, bitmap, 0)

        @JvmStatic
        fun createWithResource(context: Context?, resId: Int): IconCompat =
            IconCompat(TYPE_RESOURCE, null, resId)

        @JvmStatic
        fun createWithResource(packageName: String?, resId: Int): IconCompat =
            IconCompat(TYPE_RESOURCE, null, resId)
    }
}
