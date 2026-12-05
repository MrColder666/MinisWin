package com.openminis.app.ui.preview

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.weight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Desktop replacement for the upstream WebView-backed HTML preview surface
 * (`ui/preview/WebPreviewBottomSheet.kt`, `WebPreviewFullscreenScreen.kt`,
 * `WebViewHolder.kt`).
 *
 * Compose Desktop has no WebView, so the holder only remembers the URL it was
 * opened for, and both surfaces render the URL with an "open in browser"
 * action (the system browser does the rendering). Everything the compiled
 * callers touch — [WebViewHolder.currentUrl], [WebViewHolder.isDead],
 * `destroy()`, `detach()`, `startIfNeeded()` — keeps the same shape so
 * ChatScreen's sheet → fullscreen → close sequencer works unchanged.
 */
class WebViewHolder(val context: Context, url: String?) {

    var currentUrl: String? = url
        private set

    var pageTitle: String = ""
        private set

    /** Mirrors the Android "renderer process gone" flag. A desktop holder never dies. */
    var isDead: Boolean = false
        private set

    fun startIfNeeded() = Unit

    fun loadUrl(url: String) {
        currentUrl = url
    }

    fun setTitle(title: String) {
        pageTitle = title
    }

    /** No view to unparent on the desktop; kept for API parity. */
    fun detach() = Unit

    fun destroy() {
        isDead = true
    }
}

/** Owner-scoped holder, matching upstream's `rememberWebViewHolder(url)`. */
@Composable
fun rememberWebViewHolder(url: String): WebViewHolder {
    val appContext = LocalContext.current.applicationContext
    val holder = remember(url) { WebViewHolder(appContext, url) }
    DisposableEffect(holder) {
        onDispose { }
    }
    return holder
}

internal fun openInSystemBrowser(url: String?) {
    val target = url?.takeIf { it.isNotBlank() } ?: return
    runCatching {
        val uri = java.net.URI(target)
        if (java.awt.Desktop.isDesktopSupported()) {
            java.awt.Desktop.getDesktop().browse(uri)
        }
    }.onFailure {
        com.openminis.app.logging.AppLogger.warning("WebPreviewDesktop", "could not open $target: ${it.message}")
    }
}

@Composable
private fun PreviewBody(
    url: String?,
    fallbackTitle: String,
    onReload: () -> Unit,
    onClose: () -> Unit,
    secondaryActionLabel: String,
    onSecondaryAction: (() -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val label = fallbackTitle.ifBlank { url ?: "Web preview" }
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = url ?: "No URL",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Web pages are rendered by the system browser on Windows.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(20.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { openInSystemBrowser(url) }) { Text("Open in browser") }
            OutlinedButton(onClick = onReload) { Text("Reload") }
            Spacer(Modifier.weight(1f))
            if (onSecondaryAction != null) {
                TextButton(onClick = onSecondaryAction) { Text(secondaryActionLabel) }
            }
            TextButton(onClick = onClose) { Text("Close") }
        }
    }
}

@Composable
fun WebPreviewBottomSheet(
    holder: WebViewHolder,
    onDismiss: () -> Unit,
    onExpandFullscreen: (() -> Unit)? = null,
    fallbackTitle: String = "",
    pinSessionId: String? = null,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxWidth(0.8f).fillMaxSize(0.7f), tonalElevation = 3.dp) {
            PreviewBody(
                url = holder.currentUrl,
                fallbackTitle = fallbackTitle,
                onReload = { holder.startIfNeeded() },
                onClose = onDismiss,
                secondaryActionLabel = "Fullscreen",
                onSecondaryAction = onExpandFullscreen,
            )
        }
    }
}

@Composable
fun WebPreviewFullscreenScreen(
    holder: WebViewHolder,
    fallbackTitle: String = "",
    onCollapseToSheet: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(modifier = Modifier.fillMaxSize(), tonalElevation = 3.dp) {
            PreviewBody(
                url = holder.currentUrl,
                fallbackTitle = fallbackTitle,
                onReload = { holder.startIfNeeded() },
                onClose = onDismiss,
                secondaryActionLabel = "Collapse",
                onSecondaryAction = onCollapseToSheet,
            )
        }
    }
}
