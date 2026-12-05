package com.openminis.app.ui.markdown

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Desktop stand-in for upstream's `KaTeXView.kt`.
 *
 * The Android renderer puts KaTeX in a pooled off-screen `WebView` and snapshots the
 * result (`KatexWebViewPool`). Compose Desktop has no WebView, and pulling in a
 * Chromium runtime for a formula would be far more than the port needs, so maths is
 * shown as its LaTeX source in a monospace chip: correct, legible, and honest about
 * being a rendering fallback. The call sites keep the identical signatures, so when a
 * real desktop math renderer lands only this file changes.
 */
@Composable
fun KaTeXRenderView(
    latex: String,
    displayMode: Boolean,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .then(if (displayMode) Modifier.fillMaxWidth() else Modifier)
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
