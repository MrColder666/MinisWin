package androidx.core.graphics.drawable

import android.graphics.Bitmap

/**
 * `androidx.core.graphics.drawable.Drawable.toBitmap()` on the desktop.
 *
 * The receiver is `Any` on purpose: upstream calls this on a `Drawable`, on a
 * Coil `DrawableResult` and on `ApplicationInfo.icon`, and none of those are a
 * single class the desktop framework shim owns. Whatever it is called on, the
 * useful answers are:
 *
 *  - an `android.graphics.Bitmap` → returned as-is,
 *  - an AWT `BufferedImage` → wrapped,
 *  - anything with a reflective `getBitmap()` → used,
 *  - anything else → a transparent bitmap of the requested size, so painters
 *    and `asImageBitmap()` keep working instead of throwing.
 */
fun Any.toBitmap(width: Int = -1, height: Int = -1): Bitmap {
    val receiver = this
    if (receiver is Bitmap) return receiver
    (receiver as? java.awt.image.BufferedImage)?.let { return Bitmap.wrap(it) }
    runCatching {
        val m = receiver.javaClass.getMethod("getBitmap")
        (m.invoke(receiver) as? Bitmap)?.let { return it }
    }
    val bw = if (width > 0) width else 1
    val bh = if (height > 0) height else 1
    return Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
}
