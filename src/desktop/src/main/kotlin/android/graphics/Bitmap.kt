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

    /** Android frees native pixels here; the JVM's BufferedImage is the GC's business. */
    fun recycle() {}

    fun isRecycled(): Boolean = false

    /** `Bitmap.getAllocationByteCount()` — 4 bytes per pixel for our ARGB backing. */
    @get:JvmName("allocationByteCountValue")
    val allocationByteCount: Int get() = width * height * 4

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

        /** `Bitmap.createBitmap(src, x, y, w, h)` — Android crops into a new bitmap. */
        fun createBitmap(src: Bitmap, x: Int, y: Int, width: Int, height: Int): Bitmap {
            val w = width.coerceAtLeast(1)
            val h = height.coerceAtLeast(1)
            val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            out.createGraphics().apply {
                drawImage(src.image, 0, 0, w, h, x, y, x + w, y + h, null)
                dispose()
            }
            return Bitmap(out)
        }

        fun createBitmap(src: Bitmap): Bitmap = createBitmap(src, 0, 0, src.width, src.height)

        fun createBitmap(src: Bitmap, config: Config?): Bitmap = createBitmap(src)

        fun createBitmap(width: Int, height: Int, config: Config, hasAlpha: Boolean): Bitmap =
            createBitmap(width, height, config)

        private fun deepCopy(src: BufferedImage): BufferedImage {
            val out = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_ARGB)
            out.createGraphics().apply { drawImage(src, 0, 0, null); dispose() }
            return out
        }
    }
}

object BitmapFactory {

    /**
     * `BitmapFactory.Options`: the in/out fields the ported image pipeline sets
     * (`inSampleSize`, `inJustDecodeBounds`, `inPreferredConfig`) and reads back.
     */
    class Options {
        var inSampleSize: Int = 1
        var inJustDecodeBounds: Boolean = false
        var inScaled: Boolean = true
        var inMutable: Boolean = false
        var inPremultiplied: Boolean = true
        var inPreferredConfig: Bitmap.Config = Bitmap.Config.ARGB_8888
        var outWidth: Int = -1
        var outHeight: Int = -1
        var outMimeType: String? = null
        var outConfig: Bitmap.Config? = null

        fun requestCancelDecode() {}
        fun inSampleSize(size: Int): Options = apply { inSampleSize = size }
    }

    fun decodeByteArray(data: ByteArray, offset: Int, length: Int): Bitmap? = runCatching {
        val img = ImageIO.read(data.inputStream()) ?: return null
        Bitmap.wrap(img)
    }.getOrNull()

    fun decodeByteArray(data: ByteArray, offset: Int, length: Int, opts: Options?): Bitmap? =
        decodeWithOptions(opts) { ImageIO.read(data.copyOfRange(offset, offset + length).inputStream()) }

    fun decodeFile(path: String): Bitmap? = runCatching {
        ImageIO.read(File(path))?.let { Bitmap.wrap(it) }
    }.getOrNull()

    fun decodeFile(path: String, opts: Options?): Bitmap? =
        decodeWithOptions(opts) { if (File(path).exists()) ImageIO.read(File(path)) else null }

    fun decodeFileDescriptor(fd: java.io.FileDescriptor): Bitmap? = null

    fun decodeStream(input: java.io.InputStream): Bitmap? =
        runCatching { ImageIO.read(input)?.let { Bitmap.wrap(it) } }.getOrNull()

    fun decodeStream(input: java.io.InputStream, outPadding: android.graphics.Rect?, opts: Options?): Bitmap? {
        val bytes = runCatching { input.readBytes() }.getOrNull() ?: return null
        return decodeWithOptions(opts) { ImageIO.read(bytes.inputStream()) }
    }

    fun decodeResource(res: android.content.res.Resources?, id: Int): Bitmap? = null

    private inline fun decodeWithOptions(opts: Options?, read: () -> BufferedImage?): Bitmap? {
        val image = runCatching { read() }.getOrNull() ?: return null
        val sample = opts?.inSampleSize?.coerceAtLeast(1) ?: 1
        val width = image.width / sample
        val height = image.height / sample
        if (opts != null) {
            opts.outWidth = width
            opts.outHeight = height
            opts.outMimeType = "image/*"
            opts.outConfig = Bitmap.Config.ARGB_8888
            if (opts.inJustDecodeBounds) return null
        }
        if (sample == 1) return Bitmap.wrap(image)
        val scaled = BufferedImage(width.coerceAtLeast(1), height.coerceAtLeast(1), BufferedImage.TYPE_INT_ARGB)
        scaled.createGraphics().apply {
            drawImage(image, 0, 0, scaled.width, scaled.height, null)
            dispose()
        }
        return Bitmap.wrap(scaled)
    }
}

fun ByteArray.toPng(): ByteArray = ByteArrayOutputStream().also { ImageIO.write(ImageIO.read(inputStream()), "png", it) }.toByteArray()
