package coil.internal

import android.graphics.Bitmap
import coil.size.Dimension
import coil.size.Precision
import coil.size.Size
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

/**
 * Size-aware image decoding for the desktop loader.
 *
 * The point of this file is that a requested size is honoured *before* pixels are
 * allocated, the way Android's `BitmapFactory.Options.inSampleSize` does it.
 * `ui/DisplayBitmapLimits.limitDisplaySize()` exists because a full-resolution
 * decode of a tall chart PNG (3000x17920 = 215 MB of ARGB) took the Android
 * process down when the canvas refused to draw it; here the same request becomes:
 *
 *  - read the dimensions only (`ImageReader.getWidth/getHeight`, no pixels),
 *  - compute the target box from [Size] + [Precision] (never upscaling),
 *  - pick a power-of-two subsample that stays *at or above* the target, so the
 *    decoder itself skips pixels (`ImageReadParam.setSourceSubsampling`),
 *  - scale the (already small) result to the target box.
 *
 * A 4096-capped decode of that PNG therefore peaks at 750x4480 (16 MB) instead of
 * 215 MB. Decoding goes through `javax.imageio`, i.e. the same PNG/JPEG/GIF/BMP
 * support the rest of the port has; a format ImageIO cannot read (WebP without a
 * plugin) reports a decode failure rather than an empty frame.
 */
internal object BitmapDecoder {

    /** Decode [bytes] for [size]/[precision], or null when the bytes are not a decodable image. */
    fun decode(bytes: ByteArray, size: Size, precision: Precision): Bitmap? {
        if (bytes.isEmpty()) return null
        val stream = ImageIO.createImageInputStream(ByteArrayInputStream(bytes)) ?: return null
        try {
            val readers = ImageIO.getImageReaders(stream)
            if (!readers.hasNext()) return null
            val reader = readers.next()
            try {
                reader.setInput(stream, true, true)
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                if (width <= 0 || height <= 0) return null
                val target = targetSize(width, height, size, precision)
                val sample = sampleSize(width, height, target.first, target.second)
                val param = reader.defaultReadParam
                if (sample > 1) param.setSourceSubsampling(sample, sample, 0, 0)
                val decoded = reader.read(0, param) ?: return null
                return Bitmap.wrap(scale(decoded, target.first, target.second))
            } finally {
                runCatching { reader.dispose() }
            }
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching { stream.close() }
        }
    }

    /** Dimensions of the encoded image without decoding its pixels. */
    fun boundsOf(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.isEmpty()) return null
        val stream = ImageIO.createImageInputStream(ByteArrayInputStream(bytes)) ?: return null
        try {
            val readers = ImageIO.getImageReaders(stream)
            if (!readers.hasNext()) return null
            val reader = readers.next()
            try {
                reader.setInput(stream, true, true)
                return reader.getWidth(0) to reader.getHeight(0)
            } finally {
                runCatching { reader.dispose() }
            }
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching { stream.close() }
        }
    }

    /**
     * The bitmap box [size]/[precision] asks for.
     *
     * `ORIGINAL` (and any non-pixel dimension) leaves the source size alone.
     * `EXACT` with both axes in pixels produces exactly that box. Everything else
     * fits inside the box and never upscales — which is what makes a ceiling like
     * `size(4096, 4096)` a ceiling and not a stretch.
     */
    private fun targetSize(
        width: Int,
        height: Int,
        size: Size,
        precision: Precision,
    ): Pair<Int, Int> {
        val boxWidth = (size.width as? Dimension.Pixels)?.px
        val boxHeight = (size.height as? Dimension.Pixels)?.px
        if (boxWidth == null && boxHeight == null) return width to height
        if (precision == Precision.EXACT && boxWidth != null && boxHeight != null) {
            return boxWidth.coerceAtLeast(1) to boxHeight.coerceAtLeast(1)
        }
        val scaleX = if (boxWidth != null) boxWidth.toDouble() / width else Double.MAX_VALUE
        val scaleY = if (boxHeight != null) boxHeight.toDouble() / height else Double.MAX_VALUE
        val scale = minOf(scaleX, scaleY)
        if (scale <= 0.0 || scale >= 1.0) return width to height
        return (width * scale).toInt().coerceAtLeast(1) to (height * scale).toInt().coerceAtLeast(1)
    }

    /**
     * Largest power-of-two subsample whose result is still at least as large as
     * the target — undersampling would throw away detail the caller asked to keep.
     */
    private fun sampleSize(width: Int, height: Int, targetWidth: Int, targetHeight: Int): Int {
        var sample = 1
        while (width / (sample * 2) >= targetWidth.coerceAtLeast(1) &&
            height / (sample * 2) >= targetHeight.coerceAtLeast(1)
        ) {
            sample *= 2
        }
        return sample
    }

    private fun scale(image: BufferedImage, width: Int, height: Int): BufferedImage {
        if (image.width == width && image.height == height) return image
        val out = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        val graphics = out.createGraphics()
        try {
            graphics.setRenderingHint(
                RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR,
            )
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            graphics.drawImage(image, 0, 0, width, height, null)
        } finally {
            graphics.dispose()
        }
        return out
    }
}
