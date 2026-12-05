package com.openminis.desktop.graphics

import android.graphics.BlurMaskFilter
import android.graphics.MaskFilter
import android.graphics.Paint
import android.graphics.Path
import org.jetbrains.skia.Canvas as SkiaCanvas
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Paint as SkiaPaint
import org.jetbrains.skia.Path as SkiaPath

/**
 * Bridge from the port's `android.graphics` values to the Skia canvas that
 * `DrawScope.canvas.nativeCanvas` exposes.
 *
 * Two upstream glow/shadow passes draw with `android.graphics.Path` and
 * `android.graphics.Paint` on the *native* canvas (`nativeCanvas.clipPath(outline)`,
 * `nativeCanvas.drawPath(outline, paint)`, `nativeCanvas.drawRoundRect(...)`). On
 * Android those types ARE Skia's; on Compose Desktop they are the port's AWT-backed
 * stand-ins, so the calls need translating. `:syncUpstream` injects the imports for
 * these three functions into the files that hit the native canvas with android
 * types — the same mechanism as the SavedState getter imports (an unused import is
 * only a warning).
 *
 * The translation is faithful for what the glow needs: geometry, colour, stroke
 * width, fill/stroke mode, anti-aliasing, and a blur mask filter (Skia's blur takes
 * a sigma, Android's radius is twice it).
 */
fun SkiaCanvas.clipPath(path: Path): Boolean {
    val skia = path.toSkiaPath()
    return clipPath(skia)
}

fun SkiaCanvas.drawPath(path: Path, paint: Paint) {
    drawPath(path.toSkiaPath(), paint.toSkiaPaint())
}

fun SkiaCanvas.drawRoundRect(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    rx: Float,
    ry: Float,
    paint: Paint,
) {
    val path = Path().apply { addRoundRect(left, top, right, bottom, rx, ry) }
    drawPath(path.toSkiaPath(), paint.toSkiaPaint())
}

/** `android.graphics.Path` → `org.jetbrains.skia.Path` via the AWT geometry underneath. */
internal fun Path.toSkiaPath(): SkiaPath {
    val out = SkiaPath()
    val iterator = toAwtPath().getPathIterator(null)
    val coords = FloatArray(6)
    while (!iterator.isDone) {
        when (iterator.currentSegment(coords)) {
            java.awt.geom.PathIterator.SEG_MOVETO -> out.moveTo(coords[0], coords[1])
            java.awt.geom.PathIterator.SEG_LINETO -> out.lineTo(coords[0], coords[1])
            java.awt.geom.PathIterator.SEG_QUADTO -> out.quadTo(coords[0], coords[1], coords[2], coords[3])
            java.awt.geom.PathIterator.SEG_CUBICTO ->
                out.cubicTo(coords[0], coords[1], coords[2], coords[3], coords[4], coords[5])
            java.awt.geom.PathIterator.SEG_CLOSE -> out.closePath()
        }
        iterator.next()
    }
    return out
}

/** `android.graphics.Paint` → `org.jetbrains.skia.Paint`. */
internal fun Paint.toSkiaPaint(): SkiaPaint {
    val out = SkiaPaint()
    out.color = this.color
    out.strokeWidth = strokeWidth
    out.isAntiAlias = isAntiAlias
    out.mode = when (style) {
        Paint.Style.STROKE, Paint.Style.FILL_AND_STROKE -> PaintMode.STROKE
        else -> PaintMode.FILL
    }
    val filter: MaskFilter? = maskFilter
    if (filter is BlurMaskFilter) {
        out.maskFilter = org.jetbrains.skia.MaskFilter.makeBlur(
            when (filter.style) {
                BlurMaskFilter.Blur.NORMAL -> FilterBlurMode.NORMAL
                BlurMaskFilter.Blur.SOLID -> FilterBlurMode.SOLID
                BlurMaskFilter.Blur.OUTER -> FilterBlurMode.OUTER
                BlurMaskFilter.Blur.INNER -> FilterBlurMode.INNER
            },
            (filter.radius / 2f).coerceAtLeast(0.01f),
        )
    }
    return out
}
