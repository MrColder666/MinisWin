package coil.key

import coil.ImageLoader
import coil.request.Options

/**
 * Coil 2's `coil.key.Keyer` — the memory-cache key extension point.
 *
 * Upstream registers two (`ui/MinisImageFetcher.MtimeKeyer` for `android.net.Uri`
 * and `StringMtimeKeyer` for `String`) so that rewriting
 * `minis://attachments/cat.jpg` in place busts the cache: they answer
 * `<uri>?mt=<lastModified>` and return null for anything that is not a
 * `minis://` model. The desktop loader asks every registered keyer, in
 * registration order, and falls back to the data's own string form when all of
 * them decline; the request's `memoryCacheKey` wins over both.
 */
interface Keyer<T : Any> {

    /** The cache key for [data], or null to let the next keyer try. */
    fun key(data: T, options: Options): String?

    /** Creates a [Keyer] for one model value; registered in a component registry. */
    interface Factory<T : Any> {

        fun create(data: T, options: Options, imageLoader: ImageLoader): Keyer<T>?
    }
}
