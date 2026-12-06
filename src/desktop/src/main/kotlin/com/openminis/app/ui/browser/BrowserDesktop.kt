package com.openminis.app.ui.browser

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openminis.app.browser.BrowserHistoryStore
import com.openminis.app.browser.BrowserTabPool
import com.openminis.app.browser.BrowserWebViewHandle
import com.openminis.desktop.dock.BrowserPanel
import com.openminis.desktop.dock.DockController
import com.openminis.desktop.web.CefBrowserSurface
import com.openminis.desktop.web.CefRuntime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Desktop replacement for the Android WebView host (`ui/browser/BrowserWebView.kt`).
 *
 * The tab renders in a real embedded Chromium (`desktop/web/CefBrowserSurface`).
 * Chromium is a native library that can refuse to start (missing VC++ runtime, an
 * antivirus blocking libcef.dll, a damaged bundle): in that case this falls back
 * to the URL plus "Open in system browser", so the app keeps working instead of
 * failing to open a tab.
 *
 * Since the dock landed (v0.7.0) this composable is mounted by the dock's 浏览器
 * tab, so what `browser_use` drives and what the user sees are the same browser.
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
        modifier = modifier.fillMaxSize().padding(24.dp),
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
        modifier = modifier.fillMaxSize().padding(24.dp),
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

/**
 * Upstream's browser sheet, docked (desktop stand-in for
 * `ui/browser/BrowserSheet.kt`, which is therefore no longer in
 * `port/upstream-files.txt` — this function replaces it with the same package,
 * name and signature so `ChatScreen` and `SessionListScreen` compile unchanged).
 *
 * The sheet was a `ModalBottomSheet` over the chat: a modal for something that
 * decision #2 says belongs in the right-hand dock. Here it hands the pool the
 * chat already owns to the dock's 浏览器 tab and dismisses the upstream state, so
 * the chat keeps the full width and the page — tab bar, address bar, downloads,
 * history, settings — is on the right. Nothing is rendered: there is no sheet.
 */
@Composable
fun BrowserSheet(
    tabPool: BrowserTabPool,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(tabPool) {
        DockController.openBrowser(
            pool = tabPool,
            panel = BrowserPanel.NONE,
            onClose = onDismiss,
        )
        onDismiss()
    }
}

/**
 * Downloads, docked: a panel of the 浏览器 tab instead of a dialog
 * (`BrowserDownloadsSheet` upstream is a `Dialog`).
 */
@Composable
fun BrowserDownloadsSheet(
    tabPool: BrowserTabPool,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(tabPool) {
        DockController.openBrowser(pool = tabPool, panel = BrowserPanel.DOWNLOADS, onClose = onDismiss)
        onDismiss()
    }
}

/**
 * History, docked: a panel of the 浏览器 tab. `onNavigate` is forwarded to the
 * dock, so a clicked entry still goes through upstream's own handler.
 */
@Composable
fun BrowserHistorySheet(
    historyStore: BrowserHistoryStore,
    onNavigate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(historyStore) {
        DockController.openBrowser(
            panel = BrowserPanel.HISTORY,
            historyStore = historyStore,
            onNavigate = onNavigate,
            onClose = onDismiss,
        )
        onDismiss()
    }
}

/**
 * Browser settings, docked: a panel of the 浏览器 tab (engine version, user
 * agent, where downloads land).
 */
@Composable
fun BrowserSettingsSheet(
    tabPool: BrowserTabPool,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(tabPool) {
        DockController.openBrowser(pool = tabPool, panel = BrowserPanel.SETTINGS, onClose = onDismiss)
        onDismiss()
    }
}
