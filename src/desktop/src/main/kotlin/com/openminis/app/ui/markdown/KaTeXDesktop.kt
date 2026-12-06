package com.openminis.app.ui.markdown

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.openminis.app.logging.AppLogger
import com.openminis.desktop.web.CefRuntime
import com.openminis.desktop.web.KatexRenderService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

private const val TAG = "KaTeXView"

/**
 * Maths, typeset by the embedded Chromium (M5).
 *
 * `com.openminis.desktop.web.KatexRenderService` renders a formula with the same
 * local KaTeX bundle the Android build ships and hands back a PNG plus the
 * measured CSS box; this composable displays that image at the CSS size, so a
 * formula visually matches the 16sp text around it and is height-correct for
 * layout (a display block reserves exactly the space it needs, inline maths sits
 * on the text baseline row).
 *
 * Degradation is honest, exactly as it was before M5: while the render is in
 * flight — and permanently, if Chromium is unavailable or KaTeX rejects the
 * source — the LaTeX is shown as a monospace chip rather than as nothing.
 */
@Composable
fun KaTeXRenderView(
    latex: String,
    displayMode: Boolean,
    modifier: Modifier = Modifier,
) {
    // The ink colour is baked into the bitmap (KaTeX paints on an opaque page),
    // so the theme is part of the render request and of its cache key.
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    var image by remember(latex, displayMode, isDark) { mutableStateOf<ImageBitmap?>(null) }
    var cssSize by remember(latex, displayMode, isDark) { mutableStateOf(IntSize.Zero) }

    // The engine's phase is part of the render request (audit B item 14).
    //
    // Chromium starts lazily and asynchronously: a message that is on screen
    // while it boots renders `null`, and the old effect was keyed only on
    // (latex, displayMode, isDark) — so it never ran again, and every formula
    // written during the first seconds of a session stayed a monospace LaTeX chip
    // until the message was re-composed for some other reason. Keying on the
    // phase re-renders exactly once when the engine becomes Ready (and, after a
    // renderer restart, once more when it comes back).
    val phase = CefRuntime.phase.collectAsState().value
    val engineReady = phase is CefRuntime.Phase.Ready
    LaunchedEffect(latex, displayMode, isDark, engineReady) {
        val rendered = withContext(Dispatchers.IO) {
            runCatching { KatexRenderService.render(latex, displayMode, isDark) }
                .onFailure { AppLogger.warning(TAG, "render threw: ${it.message}") }
                .getOrNull()
        }
        // Null means "no Chromium / KaTeX refused it": stay on the text
        // fallback instead of showing an empty box. When the reason was "Chromium
        // is not up yet", `engineReady` flips to true later and this effect runs
        // again with the same formula.
        if (rendered == null) return@LaunchedEffect
        val bitmap = withContext(Dispatchers.IO) { rendered.decode() } ?: return@LaunchedEffect
        image = bitmap
        cssSize = IntSize(rendered.cssWidth, rendered.cssHeight)
    }

    val bitmap = image
    if (bitmap != null && cssSize.width > 0 && cssSize.height > 0) {
        Image(
            bitmap = bitmap,
            contentDescription = "Math: $latex",
            modifier = modifier.size(cssSize.width.dp, cssSize.height.dp),
            contentScale = ContentScale.Fit,
        )
    } else {
        // Rendering, or no Chromium at all: the pre-M5 fallback, unchanged.
        MonospaceMath(latex = latex, displayMode = displayMode, modifier = modifier)
    }
}

/** Display-mode maths (`$$…$$` / fenced blocks) — centred, on its own line. */
@Composable
fun MathBlockView(
    latex: String,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        KaTeXRenderView(latex = latex, displayMode = true)
    }
}

/** The LaTeX source in a monospace chip — correct, legible, and honest. */
@Composable
private fun MonospaceMath(
    latex: String,
    displayMode: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .then(if (displayMode) Modifier.fillMaxWidth() else Modifier)
            .heightIn(max = 400.dp)
            .background(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                shape = RoundedCornerShape(4.dp),
            )
            .padding(horizontal = 4.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = latex,
            fontFamily = FontFamily.Monospace,
            textAlign = if (displayMode) TextAlign.Center else TextAlign.Start,
            style = if (displayMode) MaterialTheme.typography.bodyLarge else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** PNG bytes → Compose bitmap, with alpha already knocked out by the service. */
private fun KatexRenderService.KatexImage.decode(): ImageBitmap? = runCatching {
    ImageIO.read(ByteArrayInputStream(png))?.toComposeImageBitmap()
}.onFailure { AppLogger.warning(TAG, "could not decode the formula image: ${it.message}") }.getOrNull()
