package coil.fetch

import coil.ImageLoader
import coil.request.Options

/**
 * Coil 2's `coil.fetch.Fetcher` — the extension point upstream uses for its own
 * URL scheme.
 *
 * `ui/MinisImageFetcher` implements this interface, and
 * `MinisApp.newImageLoader()` registers its [Factory] with
 * `ImageLoader.Builder().components { add(MinisImageFetcher.Factory()) }`. The
 * desktop loader runs registered factories (in registration order) before its
 * built-in http/file/byte-array handling, over the same candidate models Coil
 * would offer — so a `minis://…` string reaches the upstream fetcher first, and
 * whatever it returns for [fetchResult] is decoded here.
 *
 * `fetch()` returning null means "nothing for this data"; throwing means "this
 * data was mine and the load failed" — the same distinction Coil draws, which
 * is why `MinisImageFetcher` throws `FileNotFoundException` to make the markdown
 * renderer show its broken-image placeholder.
 */
interface Fetcher {

    /** Fetch the data, or null when the fetcher decides it cannot handle it. */
    suspend fun fetch(): FetchResult?

    /** Creates a [Fetcher] for one model value; registered in a component registry. */
    interface Factory<T : Any> {

        /**
         * Return a [Fetcher] for [data], or null to let the next factory try.
         *
         * The parameter is typed: a factory that only handles `String` (or only
         * `android.net.Uri`) is never handed the other type by this loader.
         */
        fun create(data: T, options: Options, imageLoader: ImageLoader): Fetcher?
    }
}
