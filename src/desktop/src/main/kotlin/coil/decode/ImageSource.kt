package coil.decode

import android.content.Context
import okio.BufferedSource

/**
 * Coil 2's `coil.decode.ImageSource` — an image's bytes plus the context needed
 * to decode them.
 *
 * Upstream's `ui/MinisImageFetcher` returns one of these from
 * `SourceResult(source = ImageSource(source = hostFile.source().buffer(), context = options.context), ...)`,
 * so those two constructor parameters (by name) are the contract. The desktop
 * loader opens the source, reads it once, decodes it with
 * [coil.internal.BitmapDecoder] and closes it, so a fetcher never has to know
 * how the bytes are consumed.
 */
class ImageSource @JvmOverloads constructor(
    private val source: BufferedSource,
    val context: Context? = null,
    val metadata: Metadata? = null,
) : java.io.Closeable {

    /** True once [close] has run. */
    var isClosed: Boolean = false
        private set

    /** The buffered source the fetcher produced. */
    fun source(): BufferedSource = source

    /** Extra information a decoder may use. Only [isSampled] is meaningful here. */
    class Metadata(val isSampled: Boolean = false)

    override fun close() {
        if (isClosed) return
        isClosed = true
        runCatching { source.close() }
    }

    override fun toString(): String = "ImageSource(metadata=$metadata, isClosed=$isClosed)"
}
