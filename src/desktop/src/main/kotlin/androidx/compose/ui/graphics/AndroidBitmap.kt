package androidx.compose.ui.graphics

import android.graphics.Bitmap
import java.awt.image.BufferedImage

/**
 * `ImageBitmap.asAndroidBitmap()`: Android's Compose ships this in the AAR for
 * sharing bitmaps with the View/Bitmap world. On the desktop the ported screens
 * only use it to hand a decoded image to `android.graphics.Bitmap` consumers
 * (down-scaling before upload, thumbnails), so a straight pixel copy is enough.
 */
/**
 * `android.graphics.Bitmap.asImageBitmap()`: the Android artifact ships this
 * next to `ImageBitmap.asAndroidBitmap()`; the desktop one only has the Compose
 * `Bitmap` overload, so upstream's android-bitmap conversions need this one.
 */
fun Bitmap.asImageBitmap(): ImageBitmap {
    val out = java.io.ByteArrayOutputStream()
    javax.imageio.ImageIO.write(image, "png", out)
    return org.jetbrains.skia.Image.makeFromEncoded(out.toByteArray()).toComposeImageBitmap()
}

fun ImageBitmap.asAndroidBitmap(): Bitmap {
    val w = width
    val h = height
    val img = BufferedImage(w.coerceAtLeast(1), h.coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB)
    val pixels = toPixelMap()
    for (y in 0 until h) {
        for (x in 0 until w) {
            img.setRGB(x, y, pixels[x, y].toArgb())
        }
    }
    return Bitmap.wrap(img)
}
