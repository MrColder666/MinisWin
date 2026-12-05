package android.graphics

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * `android.graphics.Bitmap` on the desktop, backed by BufferedImage.
 * Upstream uses Bitmap for image down-scaling before upload (ImageBudget) and
 * for occasional thumbnails; this keeps those code paths compiling and working.
 */
class Bitmap private constructor(val image: BufferedImage) {

    val width: Int get() = image.width
    val height: Int get() = image.height

    fun getWidth(): Int = width
    fun getHeight(): Int = height
    fun getPixel(x: Int, y: Int): Int = image.getRGB(x, y)
    fun setPixel(x: Int, y: Int, color: Int) = image.setRGB(x, y, color)

    fun compress(format: CompressFormat, quality: Int, out: java.io.OutputStream): Boolean = runCatching {
        val fmt = if (format == CompressFormat.PNG) "png" else "jpg"
        val rgb = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        rgb.createGraphics().apply { drawImage(image, 0, 0, null); dispose() }
        ImageIO.write(rgb, fmt, out)
    }.isSuccess

    fun copy(config: Config?, isMutable: Boolean): Bitmap = Bitmap(deepCopy(image))

    enum class CompressFormat { JPEG, PNG, WEBP }
    enum class Config { ARGB_8888, RGB_565 }

    companion object {
        fun createBitmap(width: Int, height: Int, config: Config): Bitmap =
            Bitmap(BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB))

        fun createScaledBitmap(src: Bitmap, dstWidth: Int, dstHeight: Int, filter: Boolean): Bitmap {
            val out = BufferedImage(dstWidth, dstHeight, BufferedImage.TYPE_INT_ARGB)
            out.createGraphics().apply {
                setRenderingHint(
                    java.awt.RenderingHints.KEY_INTERPOLATION,
                    if (filter) java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR
                    else java.awt.RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR,
                )
                drawImage(src.image, 0, 0, dstWidth, dstHeight, null)
                dispose()
            }
            return Bitmap(out)
        }

        fun wrap(image: BufferedImage): Bitmap = Bitmap(image)

        private fun deepCopy(src: BufferedImage): BufferedImage {
            val out = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB)
            out.createGraphics().apply { drawImage(src, 0, 0, null); dispose() }
            return out
        }
    }
}

object BitmapFactory {
    fun decodeByteArray(data: ByteArray, offset: Int, length: Int): Bitmap? = runCatching {
        val img = ImageIO.read(data.inputStream()) ?: return null
        Bitmap.wrap(img)
    }.getOrNull()

    fun decodeFile(path: String): Bitmap? = runCatching {
        ImageIO.read(File(path))?.let { Bitmap.wrap(it) }
    }.getOrNull()

    fun decodeStream(input: java.io.InputStream): Bitmap? =
        runCatching { ImageIO.read(input)?.let { Bitmap.wrap(it) } }.getOrNull()
}

fun ByteArray.toPng(): ByteArray = ByteArrayOutputStream().also { ImageIO.write(ImageIO.read(inputStream()), "png", it) }.toByteArray()
