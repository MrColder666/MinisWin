package coil.request

import android.content.Context
import coil.size.Precision
import coil.size.Size

/**
 * Coil 2's `coil.request.Options` — the immutable snapshot of a request that a
 * [coil.fetch.Fetcher] or [coil.key.Keyer] sees.
 *
 * Upstream's fetcher (`ui/MinisImageFetcher`) reads exactly two things off it:
 * [context] (to resolve the host file) and [parameters] (to find the owning chat
 * session). Both are the real values from the request that started the load.
 */
class Options(
    val context: Context,
    val data: Any? = null,
    val size: Size = Size.ORIGINAL,
    val precision: Precision = Precision.AUTOMATIC,
    val parameters: Parameters = Parameters(),
) {

    /** A copy with individual values replaced. */
    fun copy(
        context: Context = this.context,
        data: Any? = this.data,
        size: Size = this.size,
        precision: Precision = this.precision,
        parameters: Parameters = this.parameters,
    ): Options = Options(context, data, size, precision, parameters)

    override fun toString(): String =
        "Options(data=$data, size=$size, precision=$precision, parameters=$parameters)"
}
