package coil.compose

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.imageLoader

/** Coil's default alpha for a decoded image. */
const val DefaultAlpha: Float = 1f

/**
 * Coil 2's `coil.compose.AsyncImage`, in the parameter order upstream calls it in.
 *
 * Every ported call site (`ui/markdown/MarkdownText`,
 * `ui/chat/ChatUserMessageUI`, `ui/chat/ChatComposerWidgets`,
 * `ui/components/ImageGalleryViewer`, `ui/components/FullscreenImageViewer`,
 * `ui/chat/ChatAssistantMessageUI`, …) passes `model`, `contentDescription`,
 * `modifier` and `contentScale` by name:
 *
 *     AsyncImage(
 *         model = model,
 *         contentDescription = block.alt,
 *         contentScale = ContentScale.Fit,
 *         modifier = Modifier.fillMaxWidth()…,
 *     )
 *
 * so those four are the load-bearing ones. `model` accepts raw data or a
 * ready-built `ImageRequest` (which is how `MinisImageBlock` carries the chat
 * session through to `MinisImageFetcher`).
 *
 * The image is loaded on `Dispatchers.IO` the first time the request is
 * composed; while it loads, `placeholder` is drawn, and if it fails, `error`
 * (or `fallback`). [onLoading]/[onSuccess]/[onError] fire once per state change,
 * which is Coil's contract. When there is nothing to draw at all, an empty
 * [Spacer] keeps the caller's modifier in the layout, so a row does not jump when
 * an image arrives — Coil's painter would draw nothing but still reserve
 * intrinsic size; this port reserves the same slot.
 */
@Composable
fun AsyncImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    placeholder: Painter? = null,
    error: Painter? = null,
    fallback: Painter? = null,
    onLoading: ((AsyncImagePainter.State.Loading) -> Unit)? = null,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)? = null,
    onError: ((AsyncImagePainter.State.Error) -> Unit)? = null,
    alignment: Alignment = Alignment.Center,
    contentScale: ContentScale = ContentScale.Fit,
    alpha: Float = DefaultAlpha,
    colorFilter: ColorFilter? = null,
) {
    val painter = rememberAsyncImagePainter(
        model = model,
        imageLoader = LocalImageLoader.current ?: LocalContext.current.imageLoader,
        placeholder = placeholder,
        error = error,
        fallback = fallback,
    )
    AsyncImageStateCallbacks(painter, onLoading, onSuccess, onError)

    val state = painter.state
    val bitmap = (painter as? RealAsyncImagePainter)?.composedBitmap
    val statePainter: Painter? = when {
        state is AsyncImagePainter.State.Loading -> placeholder
        state is AsyncImagePainter.State.Error -> error ?: fallback
        else -> fallback
    }
    when {
        bitmap != null -> Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            modifier = modifier,
            alignment = alignment,
            contentScale = contentScale,
            alpha = alpha,
            colorFilter = colorFilter,
        )
        statePainter != null -> Image(
            painter = statePainter,
            contentDescription = contentDescription,
            modifier = modifier,
            alignment = alignment,
            contentScale = contentScale,
            alpha = alpha,
            colorFilter = colorFilter,
        )
        else -> Spacer(modifier = modifier)
    }
}

/** Fire Coil's three per-state callbacks exactly once per state change. */
@Composable
internal fun AsyncImageStateCallbacks(
    painter: AsyncImagePainter,
    onLoading: ((AsyncImagePainter.State.Loading) -> Unit)?,
    onSuccess: ((AsyncImagePainter.State.Success) -> Unit)?,
    onError: ((AsyncImagePainter.State.Error) -> Unit)?,
) {
    val state = painter.state
    LaunchedEffect(state) {
        when (state) {
            is AsyncImagePainter.State.Loading -> onLoading?.invoke(state)
            is AsyncImagePainter.State.Success -> onSuccess?.invoke(state)
            is AsyncImagePainter.State.Error -> onError?.invoke(state)
            AsyncImagePainter.State.Empty -> Unit
        }
    }
}
