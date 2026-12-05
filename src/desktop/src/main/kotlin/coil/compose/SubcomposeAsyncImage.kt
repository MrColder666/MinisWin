package coil.compose

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader

/**
 * The scope a `SubcomposeAsyncImage` content slot runs in: Coil 2's
 * `coil.compose.SubcomposeAsyncImageScope`, whose only member upstream reads is
 * `painter`.
 */
interface SubcomposeAsyncImageScope {

    /** The painter whose [AsyncImagePainter.state] the slot branches on. */
    val painter: AsyncImagePainter
}

/** Adds the layout values [SubcomposeAsyncImageContent] draws with. */
internal class SubcomposeAsyncImageScopeImpl(
    override val painter: AsyncImagePainter,
    val contentDescription: String?,
    val alignment: Alignment,
    val contentScale: ContentScale,
    val alpha: Float,
    val colorFilter: ColorFilter?,
) : SubcomposeAsyncImageScope

/**
 * Coil 2's `coil.compose.SubcomposeAsyncImage` — the entry point
 * `ui/chat/StreamingMarkdownText` uses so a broken image can render a visible
 * placeholder instead of a blank gap:
 *
 *     SubcomposeAsyncImage(
 *         model = imageRequest,
 *         contentDescription = block.alt,
 *         modifier = imageBaseModifier,
 *         contentScale = ContentScale.FillWidth,
 *     ) {
 *         when (painter.state) {
 *             is AsyncImagePainter.State.Error -> BrokenImagePlaceholder(alt = block.alt)
 *             else -> SubcomposeAsyncImageContent()
 *         }
 *     }
 *
 * Layout is a real subcomposition: the slot is composed inside
 * `SubcomposeLayout` and measured with the constraints the caller's modifier sets,
 * so the slot decides the size — the same behaviour as Coil's own implementation,
 * and the reason a 4:3 placeholder and a natural-aspect image both lay out
 * correctly under the same modifier.
 */
@Composable
fun SubcomposeAsyncImage(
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
    content: @Composable SubcomposeAsyncImageScope.() -> Unit = { SubcomposeAsyncImageContent() },
) {
    val painter = rememberAsyncImagePainter(
        model = model,
        imageLoader = LocalImageLoader.current ?: LocalContext.current.imageLoader,
        placeholder = placeholder,
        error = error,
        fallback = fallback,
    )
    AsyncImageStateCallbacks(painter, onLoading, onSuccess, onError)

    val scope = remember(painter, contentDescription, alignment, contentScale, alpha, colorFilter) {
        SubcomposeAsyncImageScopeImpl(
            painter = painter,
            contentDescription = contentDescription,
            alignment = alignment,
            contentScale = contentScale,
            alpha = alpha,
            colorFilter = colorFilter,
        )
    }

    SubcomposeLayout(modifier = modifier) { constraints ->
        val placeables = subcompose(Unit) { scope.content() }
            .map { it.measure(constraints) }
        val width = placeables.maxOfOrNull { it.width } ?: 0
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            placeables.forEach { it.place(0, 0) }
        }
    }
}

/**
 * Coil 2's `coil.compose.SubcomposeAsyncImageContent` — draw the loaded image with
 * the parent's scale/alignment/alpha, doing nothing while it loads or after it
 * fails (the slot's own `when` is what renders those states).
 */
@Composable
fun SubcomposeAsyncImageScope.SubcomposeAsyncImageContent() {
    val scope = this as? SubcomposeAsyncImageScopeImpl
    val bitmap = (painter as? RealAsyncImagePainter)?.composedBitmap
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = scope?.contentDescription,
            modifier = Modifier,
            alignment = scope?.alignment ?: Alignment.Center,
            contentScale = scope?.contentScale ?: ContentScale.Fit,
            alpha = scope?.alpha ?: DefaultAlpha,
            colorFilter = scope?.colorFilter,
        )
    }
}
