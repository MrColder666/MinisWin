package coil

import android.content.Context
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.memory.MemoryBitmapCache
import coil.memory.MemoryCachePolicy
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.internal.RequestEngine

/**
 * Coil 2's `coil.ImageLoader`, implemented on the JVM without Coil 3.
 *
 * Why not delegate to Coil 3 (which *is* on the desktop classpath)? Because the
 * one thing upstream actually needs from Coil is its own extension points —
 * `Fetcher`, `Fetcher.Factory`, `Keyer`, `components { add(…) }` — and those are
 * Coil 2 shapes (`coil.*`, `Options`, `SourceResult(ImageSource)`, `Keyer<T>`).
 * Bridging them onto `io.coil-kt.coil3` would mean re-implementing the same
 * adapter layer *plus* keeping two image pipelines alive. The pipeline here is
 * ~300 lines and does the four things upstream asks for:
 *
 *  1. remote URLs over http(s) — through the request's `callFactory` when the app
 *     installed one (so `NetworkHttp`'s routing applies), else `HttpURLConnection`;
 *  2. local files (plain paths, `file://`, `minis://`) and in-memory models
 *     (`ByteArray`, `android.graphics.Bitmap`);
 *  3. size/precision-aware decoding, so `limitDisplaySize()` really caps the
 *     bitmap that gets allocated;
 *  4. a memory cache keyed by the registered [Keyer]s.
 *
 * Loading runs on `Dispatchers.IO`; [execute] suspends, and the Compose layer
 * calls it from `LaunchedEffect`.
 */
class ImageLoader private constructor(internal val config: Config) {

    /**
     * A loader for [context].
     *
     * On Android this builds a fresh, default-only loader. Here it is the
     * context's *shared* loader (the same one `context.imageLoader` returns), so
     * the extensions the app registered — upstream's `minis://` fetcher and its
     * mtime keyers — are in force in the code paths that build their own loader,
     * e.g. `ui/components/FullscreenImageViewer.loadBitmap` re-decoding the
     * original for copy/share/save. Without that, that path would resolve
     * `minis://…` with no fetcher and hand upstream a null bitmap.
     */
    constructor(context: Context) : this(SingletonImageLoader.get(context).config)

    /** The context this loader was created with. */
    val context: Context get() = config.context

    /** Registered fetcher/keyer factories. */
    val components: ComponentRegistry get() = config.components

    internal val memoryCache: MemoryBitmapCache get() = config.memoryCache

    internal val memoryCachePolicy: MemoryCachePolicy get() = config.memoryCachePolicy

    internal val callFactoryProvider: (() -> okhttp3.Call.Factory)? get() = config.callFactoryProvider

    /** A builder pre-filled with this loader's configuration. */
    fun newBuilder(): Builder = Builder(context).also { builder ->
        builder.fetcherFactories += config.components.fetcherFactories
        builder.keyerFactories += config.components.keyerFactories
        builder.memoryCachePolicy = config.memoryCachePolicy
        builder.allowHardware = config.allowHardware
        builder.crossfade = config.crossfade
        builder.respectCacheHeaders = config.respectCacheHeaders
        builder.callFactoryProvider = config.callFactoryProvider
        builder.memoryCache = config.memoryCache
    }

    /** Load [request], returning a [coil.request.SuccessResult] or a [coil.request.ErrorResult]. */
    suspend fun execute(request: ImageRequest): ImageResult = RequestEngine.load(this, request)

    /** Drop every cached bitmap. */
    fun clearMemoryCache() = memoryCache.clear()

    /**
     * The configuration behind an [ImageLoader]. Internal: callers build loaders
     * through [ImageLoader.Builder], as they do on Android.
     */
    internal class Config internal constructor(
        val context: Context,
        val components: ComponentRegistry,
        val memoryCachePolicy: MemoryCachePolicy,
        val memoryCache: MemoryBitmapCache,
        val allowHardware: Boolean,
        val crossfade: Boolean,
        val respectCacheHeaders: Boolean,
        val callFactoryProvider: (() -> okhttp3.Call.Factory)?,
    )

    /**
     * Coil 2's `ImageLoader.Builder`, with the calls upstream makes
     * (`MinisApp.newImageLoader`, `ChatExportRenderer`,
     * `FullscreenImageViewer`) plus the settings that only make sense to record.
     */
    class Builder(val context: Context) {

        internal val fetcherFactories = mutableListOf<Fetcher.Factory<*>>()
        internal val keyerFactories = mutableListOf<Keyer.Factory<*>>()
        internal var memoryCachePolicy: MemoryCachePolicy = MemoryCachePolicy.ENABLED
        internal var allowHardware: Boolean = true
        internal var crossfade: Boolean = false
        internal var respectCacheHeaders: Boolean = true
        internal var callFactoryProvider: (() -> okhttp3.Call.Factory)? = null
        internal var memoryCache: MemoryBitmapCache? = null

        /** Add [fetcherFactory] to the component registry (appended, not replaced). */
        fun components(fetcherFactory: Fetcher.Factory<*>): Builder = apply {
            fetcherFactories += fetcherFactory
        }

        /** Add [keyer] to the component registry (appended, not replaced). */
        fun components(keyer: Keyer<*>): Builder = apply {
            keyerFactories += DirectKeyerFactory(keyer)
        }

        /** `components { add(…) }` — registrations appended to the current list. */
        fun components(block: ComponentRegistry.Builder.() -> Unit): Builder = apply {
            val registryBuilder = ComponentRegistry.Builder()
            fetcherFactories.forEach { registryBuilder.add(it) }
            keyerFactories.forEach { registryBuilder.add(it) }
            registryBuilder.block()
            val registry = registryBuilder.build()
            fetcherFactories.clear()
            fetcherFactories.addAll(registry.fetcherFactories)
            keyerFactories.clear()
            keyerFactories.addAll(registry.keyerFactories)
        }

        /** Replace the registry outright. */
        fun components(registry: ComponentRegistry): Builder = apply {
            fetcherFactories.clear()
            fetcherFactories.addAll(registry.fetcherFactories)
            keyerFactories.clear()
            keyerFactories.addAll(registry.keyerFactories)
        }

        fun memoryCachePolicy(policy: MemoryCachePolicy): Builder = apply {
            memoryCachePolicy = policy
        }

        fun memoryCachePolicy(enable: Boolean): Builder = apply {
            memoryCachePolicy = MemoryCachePolicy.fromEnabled(enable)
        }

        /** Recorded only: the desktop decodes straight to a bitmap, with no crossfade. */
        fun crossfade(enable: Boolean): Builder = apply { crossfade = enable }

        /**
         * Recorded only: the desktop network fetch does not consult the response's
         * cache headers (it keeps no disk cache), so there is nothing to respect.
         */
        fun respectCacheHeaders(enable: Boolean): Builder = apply { respectCacheHeaders = enable }

        /** Recorded only: a JVM bitmap is never hardware-backed. */
        fun allowHardware(enable: Boolean): Builder = apply { allowHardware = enable }

        /**
         * Route http(s) image loads through the factory [initializer] returns —
         * the call the app makes to send images down the same network path as
         * everything else (`NetworkHttp.client(...)`).
         *
         * Only the lazy form is declared: OkHttp's `Call.Factory` is a Java
         * interface, so keeping both this and a `callFactory(Call.Factory)`
         * overload would make `callFactory { … }` ambiguous.
         */
        fun callFactory(initializer: () -> okhttp3.Call.Factory): Builder = apply {
            callFactoryProvider = initializer
        }

        /** Convenience for `callFactory { client }`. */
        fun okHttpClient(client: okhttp3.OkHttpClient): Builder = apply {
            callFactoryProvider = { client }
        }

        fun build(): ImageLoader = ImageLoader(
            Config(
                context = context,
                components = ComponentRegistry(fetcherFactories.toList(), keyerFactories.toList()),
                memoryCachePolicy = memoryCachePolicy,
                memoryCache = memoryCache ?: MemoryBitmapCache(),
                allowHardware = allowHardware,
                crossfade = crossfade,
                respectCacheHeaders = respectCacheHeaders,
                callFactoryProvider = callFactoryProvider,
            ),
        )
    }
}
