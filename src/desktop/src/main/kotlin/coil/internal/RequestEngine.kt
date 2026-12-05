package coil.internal

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.key.Keyer
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.Options
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64
import java.util.concurrent.CancellationException

/**
 * The desktop image pipeline: model → fetcher → bytes → bitmap → [ImageResult].
 *
 * The order of business is Coil 2's, which is what makes the upstream extension
 * points behave the way their authors expect:
 *
 *  1. **Candidate models.** A `String` model is offered as
 *     `android.net.Uri` first and as `String` second — Coil's `StringMapper`
 *     turns a model string into a `Uri` before fetchers run, which is why
 *     `MinisImageFetcher.UriFactory` is the factory that actually fires for
 *     markdown images and why `MinisImageFetcher.Factory` (the `String` one) is
 *     only a safety net. Offering both keeps either registration working.
 *  2. **Registered factories**, in registration order, over every candidate. A
 *     factory typed for a model type it is handed gets a `ClassCastException`
 *     from its own bridge method; that is treated as "not mine" and the next
 *     factory is asked. A factory that *does* match and throws means the load
 *     failed — that is how `MinisImageFetcher` signals a missing file, so the
 *     exception is propagated to the [ErrorResult] instead of falling through.
 *  3. **Built-in handling** for http(s), `file:`, `minis://`, `data:`, plain
 *     paths, `ByteArray` and `Bitmap`.
 *  4. Memory cache, keyed by the registered [Keyer]s (or the request's
 *     `memoryCacheKey`), so a streaming markdown reply re-renders from cache
 *     instead of re-decoding the same PNG on every token.
 */
internal object RequestEngine {

    /** Same key `MinisImageFetcher.SESSION_PARAM` publishes; read by the built-in `minis://` resolver. */
    private const val SESSION_PARAM = "minis.sessionId"

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000

    /** Load [request] on the IO dispatcher. */
    suspend fun load(loader: ImageLoader, request: ImageRequest): ImageResult =
        withContext(Dispatchers.IO) { loadBlocking(loader, request) }

    private suspend fun loadBlocking(loader: ImageLoader, request: ImageRequest): ImageResult {
        val data = request.data
            ?: return ErrorResult(request, IllegalArgumentException("ImageRequest.data == null"))

        val options = Options(
            context = request.context,
            data = data,
            size = request.size,
            precision = request.precision,
            parameters = request.parameters,
        )
        val candidates = candidatesOf(data)
        val policy = loader.memoryCachePolicy
        val cacheKey = runCatching { cacheKey(loader, request, candidates, options) }.getOrNull()

        if (cacheKey != null && policy.isReadEnabled) {
            loader.memoryCache.get(cacheKey)?.let { cached ->
                return SuccessResult(cached, request, DataSource.MEMORY_CACHE, cacheKey)
            }
        }

        return try {
            val fetched = fetch(loader, candidates, options)
                ?: throw IOException("No fetcher for ${data.javaClass.simpleName}: ${describe(data)}")
            val result = when (fetched) {
                is Fetched.Drawable -> SuccessResult(
                    drawable = fetched.drawable,
                    request = request,
                    dataSource = fetched.dataSource,
                    memoryCacheKey = cacheKey,
                )
                is Fetched.Bytes -> {
                    val bitmap = BitmapDecoder.decode(fetched.bytes, request.size, request.precision)
                        ?: throw IOException(
                            "Not a decodable image (${fetched.bytes.size} bytes): ${describe(data)}",
                        )
                    SuccessResult(
                        drawable = BitmapDrawable(bitmap),
                        request = request,
                        dataSource = fetched.dataSource,
                        memoryCacheKey = cacheKey,
                        isSampled = fetched.isSampled,
                    )
                }
            }
            if (cacheKey != null && policy.isWriteEnabled) loader.memoryCache.put(cacheKey, result.drawable)
            result
        } catch (throwable: Throwable) {
            if (throwable is CancellationException) throw throwable
            ErrorResult(request, throwable)
        }
    }

    /**
     * The models to offer the factories for [data].
     *
     * A `String` is offered as `android.net.Uri` first: Coil's `StringMapper`
     * turns a model string into a `Uri` before fetchers run, which is why
     * `MinisImageFetcher.UriFactory` is the factory that actually fires for
     * markdown images. The raw string follows so a `Fetcher.Factory<String>` still
     * has its turn.
     */
    private fun candidatesOf(data: Any): List<Any> = when (data) {
        is String -> {
            val uri = runCatching { Uri.parse(data) }.getOrNull()
            if (uri != null) listOf(uri, data) else listOf(data)
        }
        is Uri -> listOf(data, data.toString())
        else -> listOf(data)
    }

    // ── fetching ────────────────────────────────────────────────────────────────

    /** What a fetch produced, before decoding. */
    private sealed interface Fetched {
        val dataSource: DataSource

        class Bytes(
            val bytes: ByteArray,
            override val dataSource: DataSource,
            val isSampled: Boolean = false,
        ) : Fetched

        class Drawable(
            val drawable: android.graphics.drawable.Drawable,
            override val dataSource: DataSource,
        ) : Fetched
    }

    private suspend fun fetch(
        loader: ImageLoader,
        candidates: List<Any>,
        options: Options,
    ): Fetched? {
        for (candidate in candidates) {
            for (factory in loader.components.fetcherFactories) {
                val fetcher = createFetcher(factory, candidate, options, loader) ?: continue
                val result = fetcher.fetch() ?: continue
                return result.toFetched()
            }
        }
        for (candidate in candidates) {
            fetchBuiltIn(loader, candidate, options)?.let { return it }
        }
        return null
    }

    /** A factory typed for another model type throws `ClassCastException`; that is "not mine". */
    private fun createFetcher(
        factory: Fetcher.Factory<*>,
        data: Any,
        options: Options,
        loader: ImageLoader,
    ): Fetcher? = try {
        @Suppress("UNCHECKED_CAST")
        val typed = factory as Fetcher.Factory<Any>
        typed.create(data, options, loader)
    } catch (_: ClassCastException) {
        null
    }

    private fun FetchResult.toFetched(): Fetched = when (this) {
        is SourceResult -> Fetched.Bytes(readBytes(source), dataSource, source.metadata?.isSampled ?: false)
        is DrawableResult -> Fetched.Drawable(drawable, dataSource)
    }

    private fun readBytes(source: ImageSource): ByteArray = source.use { imageSource ->
        imageSource.source().inputStream().use { it.readBytes() }
    }

    private suspend fun fetchBuiltIn(loader: ImageLoader, data: Any, options: Options): Fetched? =
        when (data) {
            is Bitmap -> Fetched.Drawable(BitmapDrawable(data), DataSource.MEMORY)
            is ByteArray -> Fetched.Bytes(data, DataSource.MEMORY)
            is File -> fileBytes(data)
            is Uri -> uriFetched(loader, data)
            is String -> stringFetched(loader, data)
            else -> null
        }

    private fun fileBytes(file: File): Fetched? =
        if (file.isFile) Fetched.Bytes(file.readBytes(), DataSource.DISK) else null

    private suspend fun stringFetched(loader: ImageLoader, data: String): Fetched? = when {
        data.startsWith("http://", ignoreCase = true) ||
            data.startsWith("https://", ignoreCase = true) -> fetchHttp(loader, data)
        data.startsWith("data:", ignoreCase = true) ->
            dataUrlBytes(data)?.let { Fetched.Bytes(it, DataSource.MEMORY) }
        data.startsWith("minis://", ignoreCase = true) ->
            minisFile(data)?.let { fileBytes(it) }
        else -> fileBytes(File(data))
    }

    private suspend fun uriFetched(loader: ImageLoader, uri: Uri): Fetched? =
        when (uri.scheme?.lowercase()) {
            "http", "https" -> fetchHttp(loader, uri.toString())
            "file", "content" -> uri.path?.let { fileBytes(File(it)) }
            "minis" -> minisFile(uri.toString())?.let { fileBytes(it) }
            "data" -> dataUrlBytes(uri.toString())?.let { Fetched.Bytes(it, DataSource.MEMORY) }
            null, "" -> null
            else -> fileBytes(File(uri.toString()))
        }

    private suspend fun fetchHttp(loader: ImageLoader, url: String): Fetched {
        val provider = loader.callFactoryProvider
        if (provider != null) {
            val factory = provider()
            val request = okhttp3.Request.Builder().url(url).build()
            factory.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $url")
                val body = response.body ?: throw IOException("Empty response body for $url")
                return Fetched.Bytes(body.bytes(), DataSource.NETWORK)
            }
        }
        val connection = URL(url).openConnection() as? HttpURLConnection
            ?: throw IOException("Not an HTTP URL: $url")
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Accept", "image/*,*/*;q=0.8")
            connection.setRequestProperty("User-Agent", "Minis/desktop")
            val code = connection.responseCode
            if (code !in 200..299) throw IOException("HTTP $code for $url")
            val bytes = connection.inputStream.use { it.readBytes() }
            return Fetched.Bytes(bytes, DataSource.NETWORK)
        } finally {
            runCatching { connection.disconnect() }
        }
    }

    /**
     * `minis://` → the Windows Minis tree.
     *
     * This is only the *built-in* mapping, used when no `minis://` fetcher was
     * registered — upstream's `MinisImageFetcher` (which also resolves
     * per-session directories and appends the mtime to the cache key) runs first
     * whenever the application registers it.
     */
    private fun minisFile(uri: String): File? {
        val cleaned = uri.substringBefore('?').substringBefore('#')
        val path = "minis://" + cleaned.removePrefix("minis://").trimStart('/')
        val translated = runCatching {
            com.openminis.desktop.platform.AppPaths.translate(path).toFile()
        }.getOrNull()
        if (translated != null && translated.isFile) return translated
        val bare = runCatching { File(cleaned.removePrefix("minis://")) }.getOrNull()
        return if (bare != null && bare.isFile) bare else null
    }

    private fun dataUrlBytes(value: String): ByteArray? = runCatching {
        val comma = value.indexOf(',')
        if (comma < 0) return null
        val header = value.substring(0, comma)
        val payload = value.substring(comma + 1)
        if (header.contains("base64", ignoreCase = true)) {
            Base64.getDecoder().decode(payload)
        } else {
            java.net.URLDecoder.decode(payload, "UTF-8").toByteArray(Charsets.UTF_8)
        }
    }.getOrNull()

    // ── cache keys ──────────────────────────────────────────────────────────────

    private fun cacheKey(
        loader: ImageLoader,
        request: ImageRequest,
        candidates: List<Any>,
        options: Options,
    ): String? {
        val base = request.memoryCacheKey
            ?: keyerKey(loader, candidates, options)
            ?: defaultKey(request.data)
            ?: return null
        val size = request.size
        return "$base#${size.width}x${size.height}#${request.precision}"
    }

    private fun keyerKey(loader: ImageLoader, candidates: List<Any>, options: Options): String? {
        for (candidate in candidates) {
            for (factory in loader.components.keyerFactories) {
                @Suppress("UNCHECKED_CAST")
                val typedFactory = factory as Keyer.Factory<Any>
                val keyer: Keyer<*> = try {
                    typedFactory.create(candidate, options, loader)
                } catch (_: ClassCastException) {
                    null
                } ?: continue
                val key = try {
                    @Suppress("UNCHECKED_CAST")
                    val typedKeyer = keyer as Keyer<Any>
                    typedKeyer.key(candidate, options)
                } catch (_: ClassCastException) {
                    null
                }
                if (!key.isNullOrEmpty()) return key
            }
        }
        return null
    }

    private fun defaultKey(data: Any?): String? = when (data) {
        null -> null
        is File -> "${data.absolutePath}@${data.lastModified()}"
        is ByteArray -> "bytes:${data.size}:${data.contentHashCode()}"
        is Bitmap -> "bitmap:${System.identityHashCode(data)}"
        else -> data.toString()
    }

    private fun describe(data: Any): String =
        data.toString().let { if (it.length <= 160) it else it.take(160) + "…" }
}
