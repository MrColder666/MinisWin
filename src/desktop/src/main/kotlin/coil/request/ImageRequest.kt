package coil.request

import android.content.Context
import coil.size.Dimension
import coil.size.Precision
import coil.size.Size

/**
 * Coil 2's `coil.request.ImageRequest`, desktop edition.
 *
 * Upstream only ever builds one, with a handful of builder calls
 * (`ui/markdown/MarkdownText`, `ui/chat/StreamingMarkdownText`,
 * `ui/components/FullscreenImageViewer`):
 *
 *   ImageRequest.Builder(context).data(model).setParameter(k, v).build()
 *   ImageRequest.Builder(context).data(model).size(Size.ORIGINAL).allowHardware(false).build()
 *
 * plus the `limitDisplaySize()` extension in `ui/DisplayBitmapLimits`, which
 * calls `size(w, h)` + `precision(Precision.INEXACT)`. Everything those touch is
 * honoured by [coil.ImageLoader]: the size and precision drive the decoder (so
 * an oversized bitmap is never allocated), [parameters] reach custom
 * [coil.fetch.Fetcher]s and [coil.key.Keyer]s, and [memoryCacheKey] overrides the
 * computed cache key.
 *
 * [allowHardware] exists because upstream sets it, but a bitmap is already
 * software memory on the JVM — it is recorded and never changes behaviour.
 */
class ImageRequest private constructor(
    val context: Context,
    val data: Any?,
    val size: Size,
    val precision: Precision,
    val parameters: Parameters,
    val allowHardware: Boolean,
    val memoryCacheKey: String?,
) {

    /** A builder seeded with this request's values. */
    fun newBuilder(): Builder = Builder(context).also { builder ->
        builder.data(data)
        builder.size(size)
        builder.precision(precision)
        builder.parameters(parameters)
        builder.allowHardware(allowHardware)
        builder.memoryCacheKey(memoryCacheKey)
    }

    override fun toString(): String =
        "ImageRequest(data=$data, size=$size, precision=$precision, parameters=$parameters)"

    /** Mutable builder for an [ImageRequest]. */
    class Builder(val context: Context) {

        private var data: Any? = null
        private var size: Size = Size.ORIGINAL
        private var precision: Precision = Precision.AUTOMATIC
        private val parameterMap: MutableMap<String, Any?> = LinkedHashMap(0)
        private var allowHardware: Boolean = true
        private var memoryCacheKey: String? = null

        fun data(data: Any?): Builder = apply { this.data = data }

        fun size(size: Size): Builder = apply { this.size = size }

        fun size(width: Int, height: Int): Builder =
            apply { this.size = Size(Dimension.Pixels(width), Dimension.Pixels(height)) }

        fun size(width: Int, height: Dimension): Builder =
            apply { this.size = Size(Dimension.Pixels(width), height) }

        fun size(width: Dimension, height: Int): Builder =
            apply { this.size = Size(width, Dimension.Pixels(height)) }

        fun size(dimension: Dimension): Builder = apply { this.size = Size(dimension, dimension) }

        fun precision(precision: Precision): Builder = apply { this.precision = precision }

        /**
         * Store [value] under [key], readable from a [coil.fetch.Fetcher] or a
         * [coil.key.Keyer] through `options.parameters.value(key)`.
         *
         * [cacheKey] is accepted for Coil 2 signature compatibility; the desktop
         * keyer path derives cache keys from the values the keyers read.
         */
        fun setParameter(key: String, value: Any?, cacheKey: String? = null): Builder = apply {
            parameterMap[key] = value
        }

        /** Replace the whole parameter map. */
        fun parameters(parameters: Parameters): Builder = apply {
            parameterMap.clear()
            parameterMap.putAll(parameters)
        }

        fun allowHardware(enable: Boolean): Builder = apply { this.allowHardware = enable }

        fun memoryCacheKey(key: String?): Builder = apply { this.memoryCacheKey = key }

        fun build(): ImageRequest = ImageRequest(
            context = context,
            data = data,
            size = size,
            precision = precision,
            parameters = if (parameterMap.isEmpty()) Parameters() else Parameters(LinkedHashMap(parameterMap)),
            allowHardware = allowHardware,
            memoryCacheKey = memoryCacheKey,
        )
    }
}
