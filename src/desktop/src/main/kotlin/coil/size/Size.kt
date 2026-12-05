package coil.size

/**
 * Coil 2's `coil.size` package, on the desktop.
 *
 * Upstream names a decode size in exactly two shapes: a pixel box
 * (`size(4096, 4096)` in `ui/DisplayBitmapLimits.limitDisplaySize()`) and
 * [Size.ORIGINAL] (`ui/components/FullscreenImageViewer.loadBitmap`, so the
 * exported/copied bitmap is full resolution). Both are real here: the desktop
 * decoder reads them and never allocates the full-size bitmap when a smaller
 * one was asked for.
 */

/**
 * How strictly a [Size] is honoured when decoding.
 *
 * [AUTOMATIC] and [INEXACT] both mean "this is an upper bound"
 * (downsample to the nearest power-of-two step, then scale down to fit, never
 * up); [EXACT] means "produce exactly this bitmap", which is what a caller
 * asking for a decoded thumbnail wants.
 */
enum class Precision {
    AUTOMATIC,
    EXACT,
    INEXACT,
}

/** One axis of a [Size]. Mirrors Coil 2's `coil.size.Dimension`. */
sealed interface Dimension {

    /** No constraint. */
    data object Undefined : Dimension

    /** Use the source's own size on this axis. */
    data object Original : Dimension

    /** A pixel count. */
    class Pixels(val px: Int) : Dimension {
        override fun equals(other: Any?): Boolean = other is Pixels && other.px == px
        override fun hashCode(): Int = px
        override fun toString(): String = "${px}px"
    }

    /** A dp count; densified with the desktop's fixed density when used. */
    class Dp(val dp: Float) : Dimension {
        override fun equals(other: Any?): Boolean = other is Dp && other.dp == dp
        override fun hashCode(): Int = dp.hashCode()
        override fun toString(): String = "${dp}dp"
    }
}

/**
 * The requested decode size: one [Dimension] per axis.
 *
 * `Size()` is [ORIGINAL] — no downscaling — which is also Coil's default for a
 * request that names no size.
 */
class Size(
    val width: Dimension = Dimension.Original,
    val height: Dimension = Dimension.Original,
) {

    /** True when both axes are [Dimension.Original] (decode at source size). */
    val isOriginal: Boolean
        get() = width === Dimension.Original && height === Dimension.Original

    /** Requested width in pixels, or null when the axis is not a pixel count. */
    val widthPx: Int? get() = (width as? Dimension.Pixels)?.px

    /** Requested height in pixels, or null when the axis is not a pixel count. */
    val heightPx: Int? get() = (height as? Dimension.Pixels)?.px

    override fun equals(other: Any?): Boolean =
        other is Size && other.width == width && other.height == height

    override fun hashCode(): Int = 31 * width.hashCode() + height.hashCode()

    override fun toString(): String = "Size(width=$width, height=$height)"

    companion object {

        /** Decode at the source's own size. */
        @JvmField
        val ORIGINAL: Size = Size()

        /** Same [Dimension] on both axes. */
        @JvmStatic
        fun of(dimension: Dimension): Size = Size(dimension, dimension)

        /** Same pixel count on both axes. */
        @JvmStatic
        fun of(px: Int): Size = Size(Dimension.Pixels(px), Dimension.Pixels(px))
    }
}
