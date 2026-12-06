package android.graphics.drawable

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect

/**
 * `android.graphics.drawable.*` on the desktop.
 *
 * Shapes and colours are real data — `GradientDrawable` keeps its fill colour and
 * corner radius so ported code that builds a placeholder tint can read it back —
 * but nothing is rasterised: Compose draws the UI, these objects are values passed
 * through it.
 */
open class Drawable {

    private var alphaValue: Int = 255
    private var visible: Boolean = true
    private var bounds: Rect = Rect()

    open fun draw(canvas: Canvas) {}
    open fun setAlpha(alpha: Int) { alphaValue = alpha }
    open fun getAlpha(): Int = alphaValue
    open fun setColorFilter(colorFilter: Any?) {}
    open fun setTint(color: Int) {}
    open fun setTintList(tint: Any?) {}
    open fun setTintMode(mode: Any?) {}
    open fun clearColorFilter() {}

    open fun setBounds(left: Int, top: Int, right: Int, bottom: Int) {
        bounds.set(left, top, right, bottom)
    }

    open fun setBounds(bounds: Rect) = setBounds(bounds.left, bounds.top, bounds.right, bounds.bottom)

    /**
     * The pixels behind this drawable, when it has any (a [BitmapDrawable] taken
     * from the resource table does; a shape/colour drawable does not).
     */
    open fun toImage(): java.awt.image.BufferedImage? = null

    /**
     * `Drawable.toBitmap(width, height)` (androidx.core): rasterise at the
     * requested size.
     *
     * audit C P2-20: this used to allocate a *blank* image of the requested size
     * regardless of what the drawable held, so even a real icon turned into a
     * transparent bitmap — which is exactly how Settings → Appearance showed
     * three empty app-icon tiles. A drawable that carries pixels is now scaled
     * into the requested box; one that does not still yields a correctly sized
     * (blank) bitmap, so callers that only need the dimensions keep working.
     */
    fun toBitmap(width: Int = getIntrinsicWidth(), height: Int = getIntrinsicHeight()): Bitmap {
        val w = width.coerceAtLeast(1)
        val h = height.coerceAtLeast(1)
        val source = toImage()
        val image = java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        if (source != null && source.width > 0 && source.height > 0) {
            val g = image.createGraphics()
            try {
                g.setRenderingHint(
                    java.awt.RenderingHints.KEY_INTERPOLATION,
                    java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR,
                )
                g.drawImage(source, 0, 0, w, h, null)
            } finally {
                g.dispose()
            }
        }
        return Bitmap.wrap(image)
    }
    open fun getBounds(): Rect = bounds

    open fun getIntrinsicWidth(): Int = -1
    open fun getIntrinsicHeight(): Int = -1

    open fun setVisible(visible: Boolean, restart: Boolean): Boolean {
        this.visible = visible
        return true
    }

    open fun isVisible(): Boolean = visible
    open fun getOpacity(): Int = -1
    open fun mutate(): Drawable = this
    open fun jumpToCurrentState() {}
    open fun getMinimumWidth(): Int = 0
    open fun getMinimumHeight(): Int = 0

    /** `Drawable.ConstantState` — only identity is meaningful here. */
    abstract class ConstantState {
        abstract fun newDrawable(): Drawable
        open fun getChangingConfigurations(): Int = 0
    }
}

/** `GradientDrawable`: shape + solid colour + corner radius, as values. */
open class GradientDrawable : Drawable() {

    enum class Orientation { TOP_BOTTOM, TR_BL, RIGHT_LEFT, BR_TL, BOTTOM_TOP, BL_TR, LEFT_RIGHT, TL_BR }

    private var shapeValue: Int = RECTANGLE
    private var fillColor: Int = Color.TRANSPARENT
    private var strokeWidth: Int = 0
    private var strokeColor: Int = Color.TRANSPARENT
    private var radiusValue: Float = 0f
    private var gradientColors: IntArray? = null
    private var gradientOrientation: Orientation = Orientation.TOP_BOTTOM
    private var gradientRadius: Float = 0f

    open var shape: Int
        get() = shapeValue
        set(value) { shapeValue = value }

    open fun setColor(color: Int) { fillColor = color }
    open fun setColor(color: android.content.res.ColorStateList?) { fillColor = color?.defaultColor ?: fillColor }

    open fun getColor(): Int = fillColor

    open fun setStroke(width: Int, color: Int) {
        strokeWidth = width
        strokeColor = color
    }

    open fun setStroke(width: Int, color: android.content.res.ColorStateList?) {
        setStroke(width, color?.defaultColor ?: Color.TRANSPARENT)
    }

    open fun setCornerRadii(radii: FloatArray?) { radiusValue = radii?.maxOrNull() ?: 0f }
    open var cornerRadius: Float
        get() = radiusValue
        set(value) { radiusValue = value }

    open fun setGradientType(gradientType: Int) {}

    open fun setGradientRadius(radius: Float) { gradientRadius = radius }

    open fun setOrientation(orientation: Orientation) { gradientOrientation = orientation }

    open fun setGradientCenter(x: Float, y: Float) {}

    open fun setColors(colors: IntArray?) { gradientColors = colors }
    open fun setUseLevel(useLevel: Boolean) {}

    companion object {
        const val RECTANGLE = 0
        const val OVAL = 1
        const val LINE = 2
        const val RING = 3
        const val LINEAR_GRADIENT = 0
        const val RADIAL_GRADIENT = 1
        const val SWEEP_GRADIENT = 2
    }
}

/** `ColorDrawable`. */
open class ColorDrawable(color: Int = 0) : Drawable() {
    private var colorValue: Int = color

    open fun setColor(color: Int) { colorValue = color }
    open fun getColor(): Int = colorValue
}

/**
 * `BitmapDrawable`.
 *
 * audit C P2-20: this is also the object the desktop resource table hands out for
 * a drawable id (see `DesktopResourceValues`). [toImage] exposes its pixels, which
 * is what makes `getDrawable(...).toBitmap(…)` — the path Settings → Appearance
 * uses for its app-icon tiles — produce the artwork instead of an empty square.
 */
open class BitmapDrawable(private var bitmap: Bitmap? = null) : Drawable() {
    open fun getBitmap(): Bitmap? = bitmap
    open fun setBitmap(bitmap: Bitmap?) { this.bitmap = bitmap }
    open fun setGravity(gravity: Int) {}
    open fun setTileModeX(mode: Int) {}

    /** The pixels, for `Drawable.toBitmap` (see its contract). */
    override fun toImage(): java.awt.image.BufferedImage? = bitmap?.image

    override fun getIntrinsicWidth(): Int = bitmap?.width ?: -1
    override fun getIntrinsicHeight(): Int = bitmap?.height ?: -1
}

/** `AdaptiveIconDrawable` — foreground/background layers, never drawn. */
open class AdaptiveIconDrawable(
    private val background: Drawable? = null,
    private val foreground: Drawable? = null,
) : Drawable() {
    fun getBackground(): Drawable? = background
    fun getForeground(): Drawable? = foreground
    fun getLayerCount(): Int = 2
    fun getLayer(index: Int): Drawable? = when (index) {
        0 -> background
        1 -> foreground
        else -> null
    }
}

/** `android.graphics.drawable.Icon` — a notification icon, as a value. */
class Icon private constructor(
    private val type: Int,
    private val bitmap: Bitmap?,
    private val uri: String?,
    private val resId: Int,
    private val bytes: ByteArray?,
) {

    fun getType(): Int = type
    fun getBitmap(): Bitmap? = bitmap
    fun getUriString(): String? = uri
    fun getResId(): Int = resId
    fun getResPackage(): String? = null
    fun hasTint(): Boolean = false
    fun setTint(color: Int): Icon = this
    fun setTintMode(mode: Int): Icon = this
    fun loadDrawable(context: android.content.Context?): Drawable = ColorDrawable(0)

    companion object {
        const val TYPE_BITMAP = 1
        const val TYPE_RESOURCE = 2
        const val TYPE_DATA = 3
        const val TYPE_URI = 4
        const val TYPE_URI_ADAPTIVE_BITMAP = 5

        @JvmStatic
        fun createWithBitmap(bitmap: Bitmap): Icon = Icon(TYPE_BITMAP, bitmap, null, 0, null)

        @JvmStatic
        fun createWithResource(context: android.content.Context?, resId: Int): Icon =
            Icon(TYPE_RESOURCE, null, null, resId, null)

        @JvmStatic
        fun createWithData(data: ByteArray, offset: Int, length: Int): Icon =
            Icon(TYPE_DATA, null, null, 0, data.copyOfRange(offset, offset + length))

        @JvmStatic
        fun createWithContentUri(uri: String?): Icon = Icon(TYPE_URI, null, uri, 0, null)

        @JvmStatic
        fun createWithFilePath(path: String?): Icon =
            Icon(TYPE_URI, null, path?.let { java.io.File(it).toURI().toString() }, 0, null)
    }
}
