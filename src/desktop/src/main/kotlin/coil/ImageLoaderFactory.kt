package coil

/**
 * Coil 2's `coil.ImageLoaderFactory` — implemented by the application object to
 * install the process-wide loader.
 *
 * The ported `MinisApp` does
 *
 *   class MinisApp : Application(), ImageLoaderFactory {
 *       override fun newImageLoader(): ImageLoader =
 *           ImageLoader.Builder(this).components {
 *               add(MinisImageFetcher.Factory())
 *               add(MinisImageFetcher.UriFactory())
 *               add(MinisImageFetcher.MtimeKeyer())
 *               add(MinisImageFetcher.StringMtimeKeyer())
 *           }.build()
 *   }
 *
 * and the desktop honours it exactly as Coil does: the first time an
 * `ImageLoader` is needed for a context whose `applicationContext` implements
 * this interface, [newImageLoader] is called once and the result is cached.
 */
interface ImageLoaderFactory {

    /** Return a new [ImageLoader]. Called once per process. */
    fun newImageLoader(): ImageLoader
}
