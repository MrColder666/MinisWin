package coil

import android.content.Context

/**
 * Coil 2's `coil.SingletonImageLoader` and the `coil.imageLoader` accessor.
 *
 * `context.imageLoader` is what upstream's ported code calls
 * (`ui/chat/share/ChatExportRenderer`: `context.imageLoader.newBuilder()`), so it
 * is a package-level extension property on [Context] — not a member of some
 * desktop service — and it resolves through [ImageLoaderFactory] first, exactly
 * like Coil: an application object that implements the interface decides what the
 * process-wide loader is.
 *
 * There is no `Application` on Windows, so the fallback matters: a context with
 * no factory gets a default loader (http, file, bytes, `minis://` under the
 * Windows Minis root). The result is cached for the life of the process, which is
 * what makes the memory cache effective across screens.
 */
object SingletonImageLoader {

    @Volatile
    private var cached: ImageLoader? = null

    /** Guards against a factory that (transitively) asks for the loader again. */
    @Volatile
    private var creating: Boolean = false

    /** The loader for [context]: the application factory's, or a cached default. */
    @JvmStatic
    fun get(context: Context): ImageLoader {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val application = context.applicationContext
            val loader = if (application is ImageLoaderFactory && !creating) {
                creating = true
                try {
                    application.newImageLoader()
                } finally {
                    creating = false
                }
            } else {
                ImageLoader.Builder(context).build()
            }
            cached = loader
            return loader
        }
    }

    /** Install [loader] as the process-wide loader. */
    @JvmStatic
    fun set(loader: ImageLoader) {
        synchronized(this) { cached = loader }
    }

    /**
     * Install the loader [newFactory] builds, unless one is already installed —
     * Coil's "safe" form, for a class that cannot tell whether the application has
     * already provided a loader.
     */
    @JvmStatic
    fun setSafe(newFactory: ImageLoaderFactory) {
        synchronized(this) {
            if (cached == null) cached = newFactory.newImageLoader()
        }
    }

    /** Drop the cached loader (the next access rebuilds it). */
    @JvmStatic
    fun reset() {
        synchronized(this) { cached = null }
    }

    /** The cached loader, or null when none has been built yet. */
    @JvmStatic
    fun requireDefault(context: Context): ImageLoader? = cached
}

/**
 * `context.imageLoader` — Coil 2's accessor, kept as an extension property so the
 * ported call sites (`import coil.imageLoader`) compile unchanged.
 */
val Context.imageLoader: ImageLoader get() = SingletonImageLoader.get(this)
