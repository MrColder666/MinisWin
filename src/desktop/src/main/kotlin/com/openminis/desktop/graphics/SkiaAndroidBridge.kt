package com.openminis.desktop.graphics

import android.graphics.BlurMaskFilter
import android.graphics.MaskFilter
import android.graphics.Paint
import android.graphics.Path
import org.jetbrains.skia.Canvas as SkiaCanvas
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Paint as SkiaPaint

/**
 * Bridge from the port's `android.graphics` values to the Skia canvas that
 * `DrawScope.canvas.nativeCanvas` exposes.
 *
 * Two upstream glow/shadow passes draw with `android.graphics.Path` and
 * `android.graphics.Paint` on the *native* canvas (`nativeCanvas.clipPath(outline)`,
 * `nativeCanvas.drawPath(outline, paint)`, `nativeCanvas.drawRoundRect(...)`). On
 * Android those types ARE Skia's; on Compose Desktop they are the port's AWT-backed
 * stand-ins, so the calls need translating. `:syncUpstream` injects the imports for
 * these functions into the copied files that combine a native canvas with android
 * graphics types — the same mechanism as the SavedState getter imports (an unused
 * import is only a warning).
 *
 * Both call sites build the path with `Path.addRoundRect(...)` (a composer glow and a
 * card halo), and `android.graphics.Path` records that shape, so the translation is
 * exact: the recorded round rect becomes a Skia `RRect`. A path without one draws as
 * its bounds. Paint translation is faithful for what the glow needs: colour, stroke
 * width, fill/stroke mode, anti-aliasing and a blur mask filter (Skia's blur takes a
 * sigma, Android's radius is twice it).
 */
fun SkiaCanvas.clipPath(path: Path) {
    clipRRect(path.toSkiaRRect(), true)
}

fun SkiaCanvas.drawPath(path: Path, paint: Paint) {
    drawRRect(path.toSkiaRRect(), paint.toSkiaPaint())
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
    drawRRect(RRect.makeLTRB(left, top, right, bottom, rx), paint.toSkiaPaint())
}

/** The round rect the path was built from, or its bounds when it has no radius. */
internal fun Path.toSkiaRRect(): RRect {
    val recorded = recordedRoundRect()
    if (recorded != null) {
        return RRect.makeLTRB(recorded[0], recorded[1], recorded[2], recorded[3], recorded[4])
    }
    val bounds = android.graphics.RectF()
    computeBounds(bounds, true)
    return RRect.makeLTRB(bounds.left, bounds.top, bounds.right, bounds.bottom, 0f)
}

/** `android.graphics.Paint` → `org.jetbrains.skia.Paint`. */
internal fun Paint.toSkiaPaint(): SkiaPaint {
    val out = SkiaPaint()
    out.color = color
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
