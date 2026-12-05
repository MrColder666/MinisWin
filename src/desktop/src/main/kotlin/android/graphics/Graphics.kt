package android.graphics

import java.awt.image.BufferedImage

/**
 * `android.graphics` primitives on the desktop.
 *
 * Colour maths, rectangles and paths are integer/float arithmetic, so they are real
 * implementations. Drawing does not exist outside the Compose canvas: [Canvas] and
 * [Paint] carry the state ported code sets (colour, stroke width, text size, typeface)
 * and record nothing. `Color.parseColor` accepts the same #RGB/#ARGB forms Android does,
 * which is how the ported theme code delivers its colours.
 */
object Color {
    const val BLACK = 0xFF000000.toInt()
    const val DKGRAY = 0xFF444444.toInt()
    const val GRAY = 0xFF888888.toInt()
    const val LTGRAY = 0xFFCCCCCC.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()
    const val RED = 0xFFFF0000.toInt()
    const val GREEN = 0xFF00FF00.toInt()
    const val BLUE = 0xFF0000FF.toInt()
    const val YELLOW = 0xFFFFFF00.toInt()
    const val CYAN = 0xFF00FFFF.toInt()
    const val MAGENTA = 0xFFFF00FF.toInt()
    const val TRANSPARENT = 0

    @JvmStatic
    fun alpha(color: Int): Int = (color ushr 24) and 0xFF

    @JvmStatic
    fun red(color: Int): Int = (color shr 16) and 0xFF

    @JvmStatic
    fun green(color: Int): Int = (color shr 8) and 0xFF

    @JvmStatic
    fun blue(color: Int): Int = color and 0xFF

    @JvmStatic
    fun rgb(red: Int, green: Int, blue: Int): Int =
        (0xFF shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)

    @JvmStatic
    fun argb(alpha: Int, red: Int, green: Int, blue: Int): Int =
        ((alpha and 0xFF) shl 24) or ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)

    @JvmStatic
    fun parseColor(colorString: String): Int {
        val text = colorString.trim()
        require(text.startsWith("#")) { "Unknown color: $colorString" }
        val hex = text.substring(1)
        val argb = when (hex.length) {
            3 -> "#FF${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}"
            4 -> "#${hex[0]}${hex[0]}${hex[1]}${hex[1]}${hex[2]}${hex[2]}${hex[3]}${hex[3]}"
            6 -> "#FF$hex"
            8 -> "#$hex"
            else -> throw IllegalArgumentException("Unknown color: $colorString")
        }
        return argb.substring(1).toLong(16).toInt()
    }

    @JvmStatic
    fun HSVToColor(hsv: FloatArray): Int = HSVToColor(0xFF, hsv)

    @JvmStatic
    fun HSVToColor(alpha: Int, hsv: FloatArray): Int {
        val rgb = java.awt.Color.HSBtoRGB(hsv[0] / 360f, hsv[1], hsv[2])
        return argb(alpha, (rgb shr 16) and 0xFF, (rgb shr 8) and 0xFF, rgb and 0xFF)
    }

    @JvmStatic
    fun colorToHSV(color: Int, hsv: FloatArray) {
        val converted = java.awt.Color(red(color), green(color), blue(color))
        val values = FloatArray(3)
        java.awt.Color.RGBtoHSB(converted.red, converted.green, converted.blue, values)
        hsv[0] = values[0] * 360f
        hsv[1] = values[1]
        hsv[2] = values[2]
    }

    @JvmStatic
    fun luminance(color: Int): Float =
        (0.2126f * red(color) + 0.7152f * green(color) + 0.0722f * blue(color)) / 255f
}

/** `android.graphics.PixelFormat`. */
object PixelFormat {
    const val UNKNOWN = 0
    const val TRANSLUCENT = -3
    const val TRANSPARENT = -2
    const val OPAQUE = -1
    const val RGBA_8888 = 1
    const val RGBX_8888 = 2
    const val RGB_888 = 3
    const val RGB_565 = 4
    const val RGBA_F16 = 0x16
    const val RGBA_1010102 = 0x2B
}

/** `android.graphics.Rect`. */
class Rect(var left: Int = 0, var top: Int = 0, var right: Int = 0, var bottom: Int = 0) {

    constructor(other: Rect) : this(other.left, other.top, other.right, other.bottom)

    fun width(): Int = right - left
    fun height(): Int = bottom - top
    fun isEmpty(): Boolean = left >= right || top >= bottom

    fun set(left: Int, top: Int, right: Int, bottom: Int) {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
    }

    fun set(other: Rect) = set(other.left, other.top, other.right, other.bottom)

    fun setEmpty() = set(0, 0, 0, 0)

    fun offset(dx: Int, dy: Int) {
        left += dx
        right += dx
        top += dy
        bottom += dy
    }

    fun inset(dx: Int, dy: Int) {
        left += dx
        top += dy
        right -= dx
        bottom -= dy
    }

    fun contains(x: Int, y: Int): Boolean = x >= left && x < right && y >= top && y < bottom

    fun contains(r: Rect): Boolean =
        r.left >= left && r.right <= right && r.top >= top && r.bottom <= bottom

    fun intersect(r: Rect): Boolean {
        if (left < r.right && r.left < right && top < r.bottom && r.top < bottom) {
            left = maxOf(left, r.left)
            top = maxOf(top, r.top)
            right = minOf(right, r.right)
            bottom = minOf(bottom, r.bottom)
            return true
        }
        return false
    }

    fun union(r: Rect) {
        left = minOf(left, r.left)
        top = minOf(top, r.top)
        right = maxOf(right, r.right)
        bottom = maxOf(bottom, r.bottom)
    }

    fun centerX(): Int = (left + right) shr 1
    fun centerY(): Int = (top + bottom) shr 1

    fun toShortString(): String = "[$left,$top][$right,$bottom]"

    override fun toString(): String = "Rect($left, $top, $right, $bottom)"
    override fun equals(other: Any?): Boolean =
        other is Rect && other.left == left && other.top == top && other.right == right && other.bottom == bottom

    override fun hashCode(): Int = ((left * 31 + top) * 31 + right) * 31 + bottom

    companion object {
        @JvmField
        val EMPTY = Rect()

        @JvmStatic
        fun intersects(a: Rect, b: Rect): Boolean =
            a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom
    }
}

/** `android.graphics.RectF`. */
class RectF(
    var left: Float = 0f,
    var top: Float = 0f,
    var right: Float = 0f,
    var bottom: Float = 0f,
) {

    constructor(other: RectF) : this(other.left, other.top, other.right, other.bottom)

    fun width(): Float = right - left
    fun height(): Float = bottom - top
    fun isEmpty(): Boolean = left >= right || top >= bottom

    fun set(left: Float, top: Float, right: Float, bottom: Float) {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
    }

    fun set(other: RectF) = set(other.left, other.top, other.right, other.bottom)

    fun setEmpty() = set(0f, 0f, 0f, 0f)

    fun offset(dx: Float, dy: Float) {
        left += dx
        right += dx
        top += dy
        bottom += dy
    }

    fun inset(dx: Float, dy: Float) {
        left += dx
        top += dy
        right -= dx
        bottom -= dy
    }

    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom

    fun intersect(r: RectF): Boolean {
        if (left < r.right && r.left < right && top < r.bottom && r.top < bottom) {
            left = maxOf(left, r.left)
            top = maxOf(top, r.top)
            right = minOf(right, r.right)
            bottom = minOf(bottom, r.bottom)
            return true
        }
        return false
    }

    fun union(r: RectF) {
        left = minOf(left, r.left)
        top = minOf(top, r.top)
        right = maxOf(right, r.right)
        bottom = maxOf(bottom, r.bottom)
    }

    fun centerX(): Float = (left + right) * 0.5f
    fun centerY(): Float = (top + bottom) * 0.5f

    fun round(out: Rect) {
        out.set(
            Math.round(left), Math.round(top), Math.round(right), Math.round(bottom),
        )
    }

    override fun toString(): String = "RectF($left, $top, $right, $bottom)"
    override fun equals(other: Any?): Boolean =
        other is RectF && other.left == left && other.top == top && other.right == right && other.bottom == bottom

    override fun hashCode(): Int =
        java.util.Arrays.hashCode(floatArrayOf(left, top, right, bottom))
}

/** `android.graphics.Point` / `PointF`. */
class Point(var x: Int = 0, var y: Int = 0) {
    fun set(x: Int, y: Int) {
        this.x = x
        this.y = y
    }

    fun offset(dx: Int, dy: Int) {
        x += dx
        y += dy
    }

    override fun equals(other: Any?): Boolean = other is Point && other.x == x && other.y == y
    override fun hashCode(): Int = x * 31 + y
    override fun toString(): String = "Point($x, $y)"
}

class PointF(var x: Float = 0f, var y: Float = 0f) {
    fun set(x: Float, y: Float) {
        this.x = x
        this.y = y
    }

    fun offset(dx: Float, dy: Float) {
        x += dx
        y += dy
    }

    override fun toString(): String = "PointF($x, $y)"
}

/** `android.graphics.Matrix` — 3×3 affine transform, real maths over `java.awt.geom`. */
class Matrix {
    private var affine = java.awt.geom.AffineTransform()

    fun reset() {
        affine = java.awt.geom.AffineTransform()
    }

    fun set(other: Matrix) {
        affine = java.awt.geom.AffineTransform(other.affine)
    }

    fun postTranslate(dx: Float, dy: Float) { affine.translate(dx.toDouble(), dy.toDouble()) }
    fun preTranslate(dx: Float, dy: Float) { affine.preConcatenate(java.awt.geom.AffineTransform.getTranslateInstance(dx.toDouble(), dy.toDouble())) }
    fun postScale(sx: Float, sy: Float) { affine.scale(sx.toDouble(), sy.toDouble()) }
    fun preScale(sx: Float, sy: Float) { affine.preConcatenate(java.awt.geom.AffineTransform.getScaleInstance(sx.toDouble(), sy.toDouble())) }
    fun postRotate(degrees: Float) { affine.rotate(Math.toRadians(degrees.toDouble())) }

    /** `Matrix.setRotate(degrees, px, py)` — rotate about a pivot. */
    fun setRotate(degrees: Float, px: Float, py: Float) {
        affine = java.awt.geom.AffineTransform.getRotateInstance(
            Math.toRadians(degrees.toDouble()), px.toDouble(), py.toDouble(),
        )
    }

    fun setRotate(degrees: Float) {
        affine = java.awt.geom.AffineTransform.getRotateInstance(Math.toRadians(degrees.toDouble()))
    }
    fun preRotate(degrees: Float) { affine.preConcatenate(java.awt.geom.AffineTransform.getRotateInstance(Math.toRadians(degrees.toDouble()))) }

    fun mapRect(rect: RectF) {
        val bounds = affine.createTransformedShape(
            java.awt.geom.Rectangle2D.Float(rect.left, rect.top, rect.width(), rect.height()),
        ).bounds2D
        rect.set(bounds.x.toFloat(), bounds.y.toFloat(), (bounds.x + bounds.width).toFloat(), (bounds.y + bounds.height).toFloat())
    }

    fun mapPoints(pts: FloatArray) {
        affine.transform(pts, 0, pts, 0, pts.size / 2)
    }

    fun getValues(values: FloatArray) {
        val m = DoubleArray(6)
        affine.getMatrix(m)
        for (i in 0 until 6) values[i] = m[i].toFloat()
    }

    fun setValues(values: FloatArray) {
        affine = java.awt.geom.AffineTransform(
            values[0].toDouble(), values[1].toDouble(), values[2].toDouble(),
            values[3].toDouble(), values[4].toDouble(), values[5].toDouble(),
        )
    }

    companion object {
        const val MPERSP_0 = 6
        const val MPERSP_1 = 7
        const val MPERSP_2 = 8
        const val MSCALE_X = 0
        const val MSKEW_X = 1
        const val MTRANS_X = 2
        const val MSKEW_Y = 3
        const val MSCALE_Y = 4
        const val MTRANS_Y = 5
    }
}

/** `android.graphics.Path` — a `java.awt.geom.Path2D` underneath, so bounds are real. */
class Path {

    private val path = java.awt.geom.Path2D.Float()

    fun reset() { path.reset() }
    fun rewind() { path.reset() }
    fun moveTo(x: Float, y: Float) { path.moveTo(x, y) }
    fun lineTo(x: Float, y: Float) { path.lineTo(x, y) }
    fun quadTo(x1: Float, y1: Float, x2: Float, y2: Float) { path.quadTo(x1, y1, x2, y2) }

    fun cubicTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) {
        path.curveTo(x1, y1, x2, y2, x3, y3)
    }

    fun close() { path.closePath() }

    fun addRect(left: Float, top: Float, right: Float, bottom: Float) {
        path.append(java.awt.geom.Rectangle2D.Float(left, top, right - left, bottom - top), false)
    }

    fun addRect(rect: RectF) = addRect(rect.left, rect.top, rect.right, rect.bottom)

    enum class Direction { CW, CCW }

    /** Android's 7-argument form; the winding direction is irrelevant for a round rect. */
    fun addRoundRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        rx: Float,
        ry: Float,
        @Suppress("UNUSED_PARAMETER") dir: Direction,
    ) = addRoundRect(left, top, right, bottom, rx, ry)

    fun addRoundRect(rect: RectF, rx: Float, ry: Float, dir: Direction) =
        addRoundRect(rect.left, rect.top, rect.right, rect.bottom, rx, ry, dir)

    fun addRoundRect(left: Float, top: Float, right: Float, bottom: Float, rx: Float, ry: Float) {
        lastRoundRect = floatArrayOf(left, top, right, bottom, rx)
        path.append(
            java.awt.geom.RoundRectangle2D.Float(left, top, right - left, bottom - top, rx * 2, ry * 2),
            false,
        )
    }

    fun addCircle(x: Float, y: Float, radius: Float) {
        path.append(java.awt.geom.Ellipse2D.Float(x - radius, y - radius, radius * 2, radius * 2), false)
    }

    fun addOval(rect: RectF) {
        path.append(java.awt.geom.Ellipse2D.Float(rect.left, rect.top, rect.width(), rect.height()), false)
    }

    fun arcTo(rect: RectF, startAngle: Float, sweepAngle: Float, forceMoveTo: Boolean) {
        path.append(
            java.awt.geom.Arc2D.Float(rect.left, rect.top, rect.width(), rect.height(), startAngle, sweepAngle, java.awt.geom.Arc2D.OPEN),
            forceMoveTo,
        )
    }

    fun addPath(src: Path, dx: Float, dy: Float) {
        path.append(src.path, false)
        if (dx != 0f || dy != 0f) path.transform(java.awt.geom.AffineTransform.getTranslateInstance(dx.toDouble(), dy.toDouble()))
    }

    fun transform(matrix: Matrix) {}

    fun offset(dx: Float, dy: Float) {
        path.transform(java.awt.geom.AffineTransform.getTranslateInstance(dx.toDouble(), dy.toDouble()))
    }

    /** The AWT geometry underneath. */
    internal fun toAwtPath(): java.awt.geom.Path2D = path

    /**
     * The last round rect added (`l, t, r, b, radius`), kept so the Skia bridge can
     * hand the canvas an exact `RRect` — Skia's own path API is not reachable from the
     * AWT geometry.
     */
    private var lastRoundRect: FloatArray? = null

    internal fun recordedRoundRect(): FloatArray? = lastRoundRect

    fun isEmpty(): Boolean = path.currentPoint == null && path.bounds2D.isEmpty

    fun computeBounds(bounds: RectF, exact: Boolean) {
        val b = path.bounds2D
        bounds.set(b.x.toFloat(), b.y.toFloat(), (b.x + b.width).toFloat(), (b.y + b.height).toFloat())
    }

    fun isConvex(): Boolean = true

    companion object {
        const val WINDING_EVEN_ODD = 0
        const val WINDING_NON_ZERO = 1
        const val DIRECTION_CW = 0
        const val DIRECTION_CCW = 1
    }
}

/** `android.graphics.Canvas` — records draw calls, draws nothing. */
open class Canvas(val bitmap: Bitmap? = null) {

    private val widthPx: Int = bitmap?.width ?: 0
    private val heightPx: Int = bitmap?.height ?: 0

    private var saveCount = 0

    open fun drawColor(color: Int) {}
    open fun drawARGB(a: Int, r: Int, g: Int, b: Int) {}
    open fun drawRGB(r: Int, g: Int, b: Int) {}
    open fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?) {}
    open fun drawRect(rect: RectF?, paint: Paint?) {}
    open fun drawRect(rect: Rect?, paint: Paint?) {}
    open fun drawRoundRect(rect: RectF, rx: Float, ry: Float, paint: Paint?) {}
    open fun drawCircle(cx: Float, cy: Float, radius: Float, paint: Paint?) {}
    open fun drawOval(rect: RectF, paint: Paint?) {}
    open fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint?) {}
    open fun drawPath(path: Path?, paint: Paint?) {}
    open fun drawBitmap(bitmap: Bitmap?, left: Float, top: Float, paint: Paint?) {}
    open fun drawBitmap(bitmap: Bitmap?, src: Rect?, dst: RectF?, paint: Paint?) {}
    open fun drawText(text: String?, x: Float, y: Float, paint: Paint?) {}

    open fun drawText(
        text: CharSequence?,
        start: Int,
        end: Int,
        x: Float,
        y: Float,
        paint: Paint?,
    ) {}

    open fun clipRect(rect: Rect): Boolean = true
    open fun clipRect(left: Float, top: Float, right: Float, bottom: Float): Boolean = true
    open fun clipPath(path: Path?): Boolean = true
    open fun save(): Int = saveCount++
    open fun restore() { if (saveCount > 0) saveCount-- }
    open fun restoreToCount(saveCount: Int) { this.saveCount = saveCount }
    open fun getSaveCount(): Int = saveCount
    open fun translate(dx: Float, dy: Float) {}
    open fun scale(sx: Float, sy: Float) {}
    open fun scale(sx: Float, sy: Float, px: Float, py: Float) {}
    open fun rotate(degrees: Float) {}
    open fun rotate(degrees: Float, px: Float, py: Float) {}
    open fun concat(matrix: Matrix?): Boolean = true
    open fun setMatrix(matrix: Matrix?) {}
    open fun getWidth(): Int = widthPx
    open fun getHeight(): Int = heightPx
    open fun isHardwareAccelerated(): Boolean = false
    open fun setBitmap(bitmap: Bitmap?) {}
}

/**
 * `android.graphics.MaskFilter` / `BlurMaskFilter`. The desktop canvas draws
 * through Skia (see `com.openminis.desktop.skiagraphics`), which knows how to
 * turn a blur radius into a real Skia mask filter; here it is just a carrier.
 */
/** `Paint.FontMetrics` — the vertical metrics of a paint's font, in pixels. */
class FontMetrics(
    val ascent: Float = 0f,
    val descent: Float = 0f,
    val leading: Float = 0f,
    val top: Float = 0f,
    val bottom: Float = 0f,
)

/**
 * `android.graphics.SweepGradient`.
 *
 * Compose Desktop's `Shader` is a final Skia-backed class, so an Android-style
 * gradient object cannot be one. The sweep the loading comet needs is a Compose
 * brush anyway (the draw calls take a `Brush`), so the construction returns one,
 * centred on the caller's pivot. `:syncUpstream` rewrites the one pair of lines
 * that also set a shader matrix (see the sweep-gradient rewrite).
 */
@Suppress("FunctionName")
fun SweepGradient(
    cx: Float,
    cy: Float,
    colors: IntArray,
    positions: FloatArray? = null,
): androidx.compose.ui.graphics.Brush {
    val last = (colors.size - 1).coerceAtLeast(1)
    val stops = colors.mapIndexed { index, color ->
        val stop = positions?.getOrNull(index) ?: (index.toFloat() / last)
        stop to androidx.compose.ui.graphics.Color(color)
    }
    return androidx.compose.ui.graphics.Brush.sweepGradient(
        *stops.toTypedArray(),
        center = androidx.compose.ui.geometry.Offset(cx, cy),
    )
}

sealed class MaskFilter

class BlurMaskFilter(val radius: Float, val style: Blur) : MaskFilter() {
    enum class Blur { NORMAL, SOLID, OUTER, INNER }
}

/** `android.graphics.Paint` / `TextPaint`. */
open class Paint(flags: Int = 0) {

    enum class Style { FILL, STROKE, FILL_AND_STROKE }
    enum class Align { LEFT, CENTER, RIGHT }
    enum class Cap { BUTT, ROUND, SQUARE }
    enum class Join { MITER, ROUND, BEVEL }

    private var colorValue: Int = Color.BLACK
    private var strokeWidthValue: Float = 0f
    private var textSizeValue: Float = 12f
    private var styleValue: Style = Style.FILL
    private var alignValue: Align = Align.LEFT
    private var antiAlias: Boolean = flags and ANTI_ALIAS_FLAG != 0
    private var alphaValue: Int = 255
    private var typefaceValue: Typeface = Typeface.DEFAULT
    private var strokeCapValue: Cap = Cap.BUTT
    private var strokeJoinValue: Join = Join.MITER

    // Kotlin call sites read these as properties (`paint.color = argb`), exactly as
    // they do against Android's Java accessors — a Kotlin getColor()/setColor() pair
    // is not synthesised into one.
    open var color: Int
        get() = colorValue
        set(value) { colorValue = value }

    open var alpha: Int
        get() = alphaValue
        set(value) { alphaValue = value }

    open fun setARGB(a: Int, r: Int, g: Int, b: Int) { colorValue = Color.argb(a, r, g, b) }

    open var strokeWidth: Float
        get() = strokeWidthValue
        set(value) { strokeWidthValue = value }

    open var textSize: Float
        get() = textSizeValue
        set(value) { textSizeValue = value }

    open var style: Style
        get() = styleValue
        set(value) { styleValue = value }

    open var textAlign: Align
        get() = alignValue
        set(value) { alignValue = value }

    open var isAntiAlias: Boolean
        get() = antiAlias
        set(value) { antiAlias = value }

    open var typeface: Typeface
        get() = typefaceValue
        set(value) { typefaceValue = value }

    open var strokeCap: Cap
        get() = strokeCapValue
        set(value) { strokeCapValue = value }

    open var strokeJoin: Join
        get() = strokeJoinValue
        set(value) { strokeJoinValue = value }
    open fun setShadowLayer(radius: Float, dx: Float, dy: Float, shadowColor: Int) {}
    open fun setPathEffect(effect: Any?) {}

    /** `Paint.maskFilter` — a blur is the only mask filter upstream installs. */
    @get:JvmName("maskFilterValue")
    @set:JvmName("setMaskFilterValue")
    var maskFilter: MaskFilter? = null

    /** `Paint.pathEffect` — kept for the same reason. */
    @get:JvmName("pathEffectValue")
    @set:JvmName("setPathEffectValue")
    var pathEffect: Any? = null
    open fun setShader(shader: Any?) {}
    open fun setXfermode(mode: Any?) {}
    open fun setFilterBitmap(filter: Boolean) {}
    open fun setDither(dither: Boolean) {}
    open fun setSubpixelText(subpixel: Boolean) {}
    open fun setFakeBoldText(fakeBold: Boolean) {}
    open fun setUnderlineText(underline: Boolean) {}
    open fun setStrikeThruText(strikeThru: Boolean) {}
    open fun setLetterSpacing(spacing: Float) {}
    open fun setFlags(flags: Int) {}
    open fun getFlags(): Int = 0
    open fun reset() {}

    /** Real measurement: AWT font metrics for the resolved typeface and text size. */
    open fun measureText(text: String?, start: Int, end: Int): Float {
        val source = text ?: return 0f
        val length = source.length
        val slice = source.substring(start.coerceIn(0, length), end.coerceIn(0, length))
        val fm = awtFont().getStringBounds(slice, awtContext()).width
        return fm.toFloat()
    }

    open fun measureText(text: String?): Float =
        measureText(text, 0, text?.length ?: 0)

    open fun measureText(text: CharSequence?, start: Int, end: Int): Float =
        measureText(text?.toString(), start, end)

    open fun getTextBounds(text: String?, start: Int, end: Int, bounds: Rect) {
        val source = text ?: ""
        val length = source.length
        if (length == 0) {
            bounds.set(0, 0, 0, 0)
            return
        }
        val slice = source.substring(start.coerceIn(0, length), end.coerceIn(0, length))
        val metrics = awtFont().getStringBounds(slice, awtContext()).bounds2D
        bounds.set(
            metrics.x.toInt(),
            metrics.y.toInt(),
            (metrics.x + metrics.width).toInt(),
            (metrics.y + metrics.height).toInt(),
        )
    }

    open fun getFontMetrics(): FloatArray = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, textSizeValue)

    /**
     * `Paint.fontMetrics` — upstream (markdown inline-code bands) reads
     * `ascent`/`descent` to reproduce a text line's height. Derived from the same
     * AWT font the measuring code uses.
     */
    @get:JvmName("paintFontMetrics")
    val fontMetrics: FontMetrics
        get() {
            val frc = awtContext()
            val metrics = awtFont().getLineMetrics("Mg", frc)
            return FontMetrics(
                ascent = metrics.ascent,
                descent = metrics.descent,
                leading = metrics.leading,
                top = metrics.ascent + metrics.leading,
                bottom = metrics.descent + metrics.leading,
            )
        }

    private fun awtFont(): java.awt.Font =
        java.awt.Font(typefaceValue.familyName(), typefaceValue.awtStyle(), textSizeValue.toInt().coerceAtLeast(1))

    private fun awtContext(): java.awt.font.FontRenderContext =
        java.awt.font.FontRenderContext(null, antiAlias, true)

    companion object {
        const val ANTI_ALIAS_FLAG = 0x01
        const val FILTER_BITMAP_FLAG = 0x02
        const val DITHER_FLAG = 0x04
        const val UNDERLINE_TEXT_FLAG = 0x08
        const val STRIKE_THRU_TEXT_FLAG = 0x10
        const val FAKE_BOLD_TEXT_FLAG = 0x20
        const val LINEAR_TEXT_FLAG = 0x40
        const val SUBPIXEL_TEXT_FLAG = 0x80
    }
}

/** `android.graphics.Typeface`. */
class Typeface private constructor(
    private val family: String,
    private val style: Int,
) {

    fun getStyle(): Int = style
    fun isBold(): Boolean = style and BOLD != 0
    fun isItalic(): Boolean = style and ITALIC != 0

    internal fun familyName(): String = family

    internal fun awtStyle(): Int = when {
        isBold() && isItalic() -> java.awt.Font.BOLD or java.awt.Font.ITALIC
        isBold() -> java.awt.Font.BOLD
        isItalic() -> java.awt.Font.ITALIC
        else -> java.awt.Font.PLAIN
    }

    override fun toString(): String = "Typeface($family, $style)"

    override fun equals(other: Any?): Boolean =
        other is Typeface && other.family == family && other.style == style

    override fun hashCode(): Int = family.hashCode() * 31 + style

    companion object {
        const val NORMAL = 0
        const val BOLD = 1
        const val ITALIC = 2
        const val BOLD_ITALIC = 3

        @JvmField
        val DEFAULT: Typeface = Typeface("SansSerif", NORMAL)

        @JvmField
        val DEFAULT_BOLD: Typeface = Typeface("SansSerif", BOLD)

        @JvmField
        val SANS_SERIF: Typeface = Typeface("SansSerif", NORMAL)

        @JvmField
        val SERIF: Typeface = Typeface("Serif", NORMAL)

        @JvmField
        val MONOSPACE: Typeface = Typeface("Monospaced", NORMAL)

        @JvmStatic
        fun create(familyName: String?, style: Int): Typeface =
            Typeface(familyName ?: "SansSerif", style)

        @JvmStatic
        fun create(family: Typeface?, style: Int): Typeface =
            Typeface(family?.family ?: "SansSerif", style)

        @JvmStatic
        fun createFromFile(path: String?): Typeface? =
            if (path != null && java.io.File(path).exists()) Typeface("SansSerif", NORMAL) else null

        @JvmStatic
        fun defaultFromStyle(style: Int): Typeface = Typeface("SansSerif", style)
    }
}

/** `android.graphics.Outline` — clip shapes are applied by Compose, not here. */
class Outline {
    private var radius: Float = 0f
    private var empty: Boolean = true

    fun setEmpty() {
        empty = true
        radius = 0f
    }

    fun isEmpty(): Boolean = empty

    fun setRoundRect(left: Int, top: Int, right: Int, bottom: Int, radius: Float) {
        this.radius = radius
        empty = false
    }

    fun setRoundRect(rect: Rect, radius: Float) = setRoundRect(rect.left, rect.top, rect.right, rect.bottom, radius)

    fun setOval(left: Int, top: Int, right: Int, bottom: Int) { empty = false }
    fun setOval(rect: Rect) = setOval(rect.left, rect.top, rect.right, rect.bottom)
    fun setRect(left: Int, top: Int, right: Int, bottom: Int) { empty = false }
    fun setRect(rect: Rect) = setRect(rect.left, rect.top, rect.right, rect.bottom)
    fun setConvexPath(path: Path) { empty = false }
    fun setAlpha(alpha: Float) {}
    fun getRadius(): Float = radius
    fun canClip(): Boolean = !empty
}

/** `android.graphics.ColorSpace` — only sRGB modelling exists on the desktop. */
class ColorSpace private constructor(private val name: String) {

    fun getName(): String = name

    fun getId(): Int = -1

    fun isSrgb(): Boolean = name == "sRGB"

    companion object {
        @JvmField
        val SRGB: ColorSpace = ColorSpace("sRGB")

        @JvmField
        val LINEAR_SRGB: ColorSpace = ColorSpace("Linear sRGB")

        @JvmStatic
        fun get(named: Int): ColorSpace = SRGB
    }
}

/** `android.graphics.BitmapRegionDecoder`: decodes a sub-rectangle with ImageIO. */
class BitmapRegionDecoder private constructor(private val image: BufferedImage, private val source: ByteArray) {

    fun getWidth(): Int = image.width
    fun getHeight(): Int = image.height
    fun isRecycled(): Boolean = false
    fun recycle() {}

    fun decodeRegion(rect: Rect, options: android.graphics.BitmapFactory.Options?): Bitmap? {
        val clipped = Rect(rect).apply {
            left = left.coerceIn(0, image.width)
            right = right.coerceIn(0, image.width)
            top = top.coerceIn(0, image.height)
            bottom = bottom.coerceIn(0, image.height)
        }
        if (clipped.width() <= 0 || clipped.height() <= 0) return null
        val sub = image.getSubimage(clipped.left, clipped.top, clipped.width(), clipped.height())
        return Bitmap.wrap(sub)
    }

    companion object {
        @JvmStatic
        fun newInstance(data: ByteArray, offset: Int, length: Int, isShareable: Boolean): BitmapRegionDecoder? =
            runCatching {
                val bytes = data.copyOfRange(offset, offset + length)
                val image = javax.imageio.ImageIO.read(bytes.inputStream()) ?: return null
                BitmapRegionDecoder(image, bytes)
            }.getOrNull()

        @JvmStatic
        fun newInstance(path: String, isShareable: Boolean): BitmapRegionDecoder? =
            runCatching {
                val file = java.io.File(path)
                val image = javax.imageio.ImageIO.read(file) ?: return null
                BitmapRegionDecoder(image, file.readBytes())
            }.getOrNull()

        @JvmStatic
        fun newInstance(stream: java.io.InputStream, isShareable: Boolean): BitmapRegionDecoder? =
            runCatching {
                val bytes = stream.readBytes()
                val image = javax.imageio.ImageIO.read(bytes.inputStream()) ?: return null
                BitmapRegionDecoder(image, bytes)
            }.getOrNull()
    }
}
