package coil.compose

import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.imageLoader
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.ImageResult
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Coil 2's `coil.compose.AsyncImagePainter`, scoped to what the ported UI uses.
 *
 * `ui/chat/StreamingMarkdownText` is the only caller, and it needs exactly two
 * things: `painter.state` inside a `SubcomposeAsyncImage` slot, and the type
 * `AsyncImagePainter.State.Error` to branch on:
 *
 *   when (painter.state) {
 *       is AsyncImagePainter.State.Error -> BrokenImagePlaceholder(alt = block.alt)
 *       else -> SubcomposeAsyncImageContent()
 *   }
 *
 * So this is the *state machine*, not a `Painter` subclass: the drawing is done
 * by `Image(bitmap, …)` in [AsyncImage] / [SubcomposeAsyncImageContent], where the
 * decoded [ImageBitmap] is available directly. Same observable states, same
 * names, less machinery — and no dependency on `Painter` invalidation ordering.
 */
interface AsyncImagePainter {

    /** The current state of the load. Reading it from a composable subscribes to changes. */
    val state: State

    /** Coil 2's state model, unchanged. */
    sealed interface State {

        /** Nothing requested yet. */
        data object Empty : State

        /** Decoding; [request] is the one being executed. */
        data class Loading(val request: ImageRequest) : State

        /** Decoded. [result] carries the drawable and where it came from. */
        data class Success(val request: ImageRequest, val result: SuccessResult) : State

        /** Failed. [result] carries the throwable. */
        data class Error(val request: ImageRequest, val result: ErrorResult) : State
    }
}

/**
 * The concrete painter behind [rememberAsyncImagePainter].
 *
 * Holds the state in Compose snapshot state (so a background completion
 * recomposes the caller) and keeps the Compose-ready [composedBitmap] next to it,
 * built off the UI thread when the decode finishes.
 */
internal class RealAsyncImagePainter(
    val request: ImageRequest,
    val imageLoader: ImageLoader,
    val placeholder: Painter? = null,
    val error: Painter? = null,
    val fallback: Painter? = null,
) : AsyncImagePainter {

    override var state: AsyncImagePainter.State by mutableStateOf(AsyncImagePainter.State.Empty)
        private set

    /** The decoded bitmap as Compose wants it, or null while loading/failed. */
    var composedBitmap: ImageBitmap? by mutableStateOf(null)
        private set

    /** The decoded drawable, for callers that want the pixels rather than the state. */
    val drawable: Drawable? get() = (state as? AsyncImagePainter.State.Success)?.result?.drawable

    /** Run the load. Called once per painter from a `LaunchedEffect` on the IO dispatcher. */
    suspend fun load() {
        state = AsyncImagePainter.State.Loading(request)
        val result: ImageResult = imageLoader.execute(request)
        val success = result as? SuccessResult
        if (success != null) composedBitmap = success.drawable.toImageBitmapOrNull()
        state = if (success != null) {
            AsyncImagePainter.State.Success(request, success)
        } else {
            AsyncImagePainter.State.Error(request, result as ErrorResult)
        }
    }
}

/**
 * Coil 2's `rememberAsyncImagePainter`.
 *
 * [model] may be a ready [ImageRequest] or raw data (String, `Uri`, `File`,
 * `ByteArray`, `Bitmap`); raw data is wrapped in a request for [imageLoader]'s
 * context, exactly as `AsyncImage` does internally on Android.
 */
@Composable
fun rememberAsyncImagePainter(
    model: Any?,
    imageLoader: ImageLoader? = null,
    placeholder: Painter? = null,
    error: Painter? = null,
    fallback: Painter? = null,
): AsyncImagePainter {
    val context = LocalContext.current
    val loader = imageLoader ?: LocalImageLoader.current ?: context.imageLoader
    val request = remember(model, loader) { model.toImageRequest(context) }
    val painter = remember(request, loader, placeholder, error, fallback) {
        RealAsyncImagePainter(request, loader, placeholder, error, fallback)
    }
    LaunchedEffect(painter) {
        withContext(Dispatchers.IO) { painter.load() }
    }
    return painter
}

/** Wrap raw model data in an [ImageRequest]; pass an existing request through untouched. */
internal fun Any?.toImageRequest(context: android.content.Context): ImageRequest =
    if (this is ImageRequest) this else ImageRequest.Builder(context).data(this).build()

/**
 * The [ImageBitmap] behind [this], or null when it holds no bitmap.
 *
 * `android.graphics.drawable.BitmapDrawable` is the shape the desktop loader
 * produces; the reflective `getBitmap()` covers a fetcher that supplied its own
 * drawable type (which is what `androidx.core.graphics.drawable.toBitmap` does for
 * the same reason).
 */
internal fun Drawable.toImageBitmapOrNull(): ImageBitmap? {
    val bitmap: Bitmap? = when (this) {
        is BitmapDrawable -> getBitmap()
        else -> runCatching {
            javaClass.getMethod("getBitmap").invoke(this) as? Bitmap
        }.getOrNull()
    } ?: return null
    return runCatching { bitmap.image.toComposeImageBitmap() }.getOrNull()
}
