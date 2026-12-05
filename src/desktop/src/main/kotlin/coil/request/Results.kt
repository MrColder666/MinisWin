package coil.request

import android.graphics.drawable.Drawable
import coil.decode.DataSource

/**
 * Coil 2's `coil.request.ImageResult` and its two outcomes, on the desktop.
 *
 * Upstream uses one thing here: `ui/components/FullscreenImageViewer.loadBitmap`
 * runs `loader.execute(request)` and takes `(result as? SuccessResult)?.drawable`
 * to re-encode the original image for copy/share/save. [SuccessResult.drawable]
 * is therefore a real drawable wrapping a real decoded bitmap, not a token.
 */
sealed interface ImageResult {

    /** The request that produced this result. */
    val request: ImageRequest

    /** The decoded drawable, or null for [ErrorResult] without a fallback. */
    val drawable: Drawable?
}

/** A successful decode. */
class SuccessResult(
    override val drawable: Drawable,
    override val request: ImageRequest,
    val dataSource: DataSource,
    val memoryCacheKey: String? = null,
    val isSampled: Boolean = false,
) : ImageResult {

    override fun toString(): String =
        "SuccessResult(data=${request.data}, dataSource=$dataSource, isSampled=$isSampled)"
}

/** A failed load. [throwable] is the cause upstream would log or surface. */
class ErrorResult(
    override val request: ImageRequest,
    val throwable: Throwable,
    override val drawable: Drawable? = null,
) : ImageResult {

    override fun toString(): String = "ErrorResult(data=${request.data}, throwable=$throwable)"
}
