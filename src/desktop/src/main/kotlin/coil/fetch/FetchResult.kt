package coil.fetch

import android.graphics.drawable.Drawable
import coil.decode.DataSource
import coil.decode.ImageSource

/**
 * Coil 2's `coil.fetch` result model.
 *
 * Upstream's fetcher returns exactly one shape — an [ImageSource] plus a mime
 * type plus [DataSource.DISK]:
 *
 *   SourceResult(
 *       source = ImageSource(source = hostFile.source().buffer(), context = options.context),
 *       mimeType = guessMimeType(hostFile),
 *       dataSource = DataSource.DISK,
 *   )
 *
 * so the constructor parameter names (`source`, `mimeType`, `dataSource`) matter;
 * both are reproduced here. A fetcher that already has pixels can return a
 * [DrawableResult] instead and skip the decoder entirely.
 */
sealed interface FetchResult {

    /** Where the data came from. */
    val dataSource: DataSource

    /** Mime type, when the fetcher knows it. Advisory: decoding sniffs the bytes. */
    val mimeType: String?
}

/** Encoded image bytes to be decoded at the request's size and precision. */
class SourceResult(
    val source: ImageSource,
    override val mimeType: String?,
    override val dataSource: DataSource,
) : FetchResult {

    override fun toString(): String = "SourceResult(mimeType=$mimeType, dataSource=$dataSource)"
}

/** Already-decoded pixels. */
class DrawableResult(
    val drawable: Drawable,
    val isSampled: Boolean = false,
    override val dataSource: DataSource = DataSource.MEMORY,
) : FetchResult {

    override val mimeType: String? get() = null

    override fun toString(): String = "DrawableResult(dataSource=$dataSource, isSampled=$isSampled)"
}
