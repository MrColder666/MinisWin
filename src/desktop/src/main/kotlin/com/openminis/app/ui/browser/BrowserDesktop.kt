package com.openminis.app.ui.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openminis.app.browser.BrowserHistoryStore
import com.openminis.app.browser.BrowserTabPool
import com.openminis.app.browser.BrowserWebViewHandle
import com.openminis.app.browser.DownloadEntry
import com.openminis.desktop.web.CefBrowserSurface
import com.openminis.desktop.web.CefRuntime
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.clickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Desktop replacement for the Android WebView host (`ui/browser/BrowserWebView.kt`).
 *
 * The tab renders in a real embedded Chromium (`desktop/web/CefBrowserSurface`).
 * Chromium is a native library that can refuse to start (missing VC++ runtime, an
 * antivirus blocking libcef.dll, a damaged bundle): in that case this falls back
 * to what the port shipped before M1 — the URL plus "Open in system browser" — so
 * the app keeps working instead of failing to open a tab.
 */
@Composable
fun BrowserWebView(
    webView: BrowserWebViewHandle?,
    modifier: Modifier = Modifier,
) {
    val phase by CefRuntime.phase.collectAsState()

    // Chromium loads native libraries and spawns its helper processes: start it
    // exactly once, off the UI thread. init() is idempotent and never throws.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { CefRuntime.init() }
    }

    when (val current = phase) {
        is CefRuntime.Phase.Ready ->
            if (webView != null) {
                CefBrowserSurface(webView, modifier)
            } else {
                BrowserPlaceholder(null, null, modifier)
            }

        is CefRuntime.Phase.Failed -> BrowserPlaceholder(webView, current.reason, modifier)
        else -> BrowserStarting(current, modifier)
    }
}

/** Startup screen: the only thing the user sees while Chromium comes up. */
@Composable
private fun BrowserStarting(phase: CefRuntime.Phase, modifier: Modifier = Modifier) {
    val message = (phase as? CefRuntime.Phase.Starting)?.message ?: "Starting Chromium…"
    val percent = (phase as? CefRuntime.Phase.Starting)?.percent ?: -1
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = if (percent >= 0) "$message $percent%" else message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The pre-M1 view: URL plus "open in system browser". Used when Chromium is not
 * available (and for the "no tab" case).
 */
@Composable
private fun BrowserPlaceholder(
    webView: BrowserWebViewHandle?,
    reason: String?,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Web view", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(
            text = webView?.url?.takeIf { it.isNotBlank() } ?: "No page loaded",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        if (reason != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Chromium could not start: $reason",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = { webView?.url?.let { openInSystemBrowser(it) } },
            enabled = !webView?.url.isNullOrBlank(),
        ) { Text("Open in system browser") }
    }
}

private fun openInSystemBrowser(url: String) = CefRuntime.openExternally(url)

/** Downloads list. Desktop downloads land in the session folder; nothing is queued here. */
@Composable
fun BrowserDownloadsSheet(
    tabPool: BrowserTabPool,
    onDismiss: () -> Unit,
) {
    val downloads: List<DownloadEntry> by tabPool.downloads.collectAsState()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth(0.6f).heightIn(max = 520.dp)) {
            Column(Modifier.padding(20.dp)) {
                Text("Downloads", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                if (downloads.isEmpty()) {
                    Text(
                        "No downloads yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        items(downloads) { entry ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = entry.fileName,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (entry.done) "done" else "${(entry.progress.coerceIn(0f, 1f) * 100).toInt()}%",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { tabPool.clearDownloads(); onDismiss() }) { Text("Clear") }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

/** History list backed by [BrowserHistoryStore]. */
@Composable
fun BrowserHistorySheet(
    historyStore: BrowserHistoryStore,
    onNavigate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var revision by remember { mutableStateOf(0) }
    val entries = remember(revision, query) { historyStore.search(query) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth(0.6f).heightIn(max = 560.dp)) {
            Column(Modifier.padding(20.dp)) {
                Text("History", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    placeholder = { Text("Search history") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                if (entries.isEmpty()) {
                    Text(
                        "Nothing here yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    LazyColumn(Modifier.weight(1f, fill = false)) {
                        items(entries) { entry ->
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable { onNavigate(entry.url) }
                                    .padding(vertical = 6.dp),
                            ) {
                                Text(
                                    text = entry.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = entry.url,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { historyStore.clear(); revision++ }) { Text("Clear") }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}

/** Browser settings. The desktop embeds no WebView, so only defaults are shown. */
@Composable
fun BrowserSettingsSheet(
    tabPool: BrowserTabPool,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth(0.55f)) {
            Column(Modifier.padding(20.dp)) {
                Text("Browser settings", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(10.dp))
                Text(
                    "The desktop build drives the bundled headless browser; " +
                        "engine options are configured in Settings → Browser.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "User agent: ${tabPool.currentUserAgentProfile.value}",
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
            }
        }
    }
}
