package com.openminis.app.ui.preview

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.openminis.app.logging.AppLogger
import com.openminis.desktop.dock.DockController
import com.openminis.desktop.web.CefRuntime
import com.openminis.desktop.web.CefSwingHost
import com.openminis.desktop.web.CefDetachedBrowser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.swing.JPanel
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Container
import java.io.File
import java.net.URI

/**
 * The in-chat HTML preview, backed by the embedded Chromium (M5).
 *
 * Upstream (`ui/preview/WebViewHolder.kt`, `WebPreviewBottomSheet.kt`,
 * `WebPreviewFullscreenScreen.kt`) holds one `WebView` and shares it between a
 * bottom sheet and a fullscreen surface, so expanding the sheet never reloads
 * the page. This is the same contract on Windows:
 *
 *  - [WebViewHolder] owns a `CefDetachedBrowser` (one `CefBrowser`, not a tab);
 *    `pageTitle` / `currentUrl` / `isLoading` are Compose state fed by the
 *    browser's own load/display handlers, so the sheet's chrome tracks the page;
 *  - [detach] unmounts the AWT component without touching the browser —
 *    sheet → fullscreen (`onExpandFullscreen`) and back is a re-parent;
 *  - [destroy] closes the browser; the owner (`ChatScreen`) then drops the
 *    holder, which is exactly what `isDead` is for.
 *
 * The composable signatures are the upstream ones, unchanged, because
 * `ChatScreen` is compiled verbatim against them. When Chromium cannot start,
 * both surfaces fall back to what the port showed before: the URL with an
 * "Open in browser" action — and that action stays available in the working
 * path too, as a secondary button in the toolbar.
 */
class WebViewHolder(val context: Context, url: String?) {

    private var browser = CefDetachedBrowser("WebPreview")

    /**
     * The stable Swing wrapper the composition mounts (v0.8.5).
     *
     * [component] used to return null while Chromium was still building the
     * browser, and the preview `remember`ed that null: the dock then showed the
     * "no browser yet" fallback for the life of the screen even though the page
     * existed. A panel that always exists fixes that — the browser is dropped into
     * it when it arrives.
     */
    private val hostPanel = JPanel(BorderLayout())

    val host: Component get() = hostPanel

    /** True when there is a page to show (a destroyed holder has none). */
    val hasPage: Boolean get() = !isDead && !currentUrl.isNullOrBlank()

    var currentUrl by mutableStateOf(url)
        private set

    var pageTitle by mutableStateOf("")
        private set

    var isLoading by mutableStateOf(true)
        private set

    /** Mirrors Android's "renderer gone / destroyed" flag; the owner rebuilds. */
    var isDead by mutableStateOf(false)
        private set

    @Volatile
    private var started = false

    @Volatile
    private var lastComponent: Component? = null

    /** Creates the browser on first use; safe to call from every composition. */
    fun startIfNeeded() {
        if (started || isDead) return
        val target = currentUrl?.takeIf { it.isNotBlank() } ?: return
        if (!CefRuntime.isAvailable) return
        started = true
        val created = browser.open(target, events())
        if (created == null) {
            started = false
            AppLogger.warning(TAG, "no browser for $target")
        }
    }

    /** The AWT component, or null when Chromium is unavailable / still starting. */
    fun component(): Component? {
        startIfNeeded()
        val component = browser.component()
        lastComponent = component
        return component
    }

    /**
     * Creates the browser if needed and puts its component into [host].
     *
     * Blocks until CEF answers, so call it from `Dispatchers.IO`; returns false
     * when there is no browser to mount (Chromium down, or creation failed).
     */
    fun attach(): Boolean {
        startIfNeeded()
        val component = browser.component()
        lastComponent = component
        if (component == null) return false
        if (component.parent !== hostPanel) {
            runCatching { (component.parent as? Container)?.remove(component) }
            hostPanel.removeAll()
            hostPanel.add(component, BorderLayout.CENTER)
            hostPanel.revalidate()
            hostPanel.repaint()
        }
        return true
    }

    /**
     * Builds a brand-new browser (v0.8.5).
     *
     * A renderer that crashed leaves a `CefBrowser` whose component paints
     * nothing, and [startIfNeeded] refuses to start while [isDead] — the old
     * preview was therefore permanently blank after one renderer crash. Closing
     * the old browser and opening a fresh one is the only recovery that works,
     * and the URL is preserved.
     */
    fun revive(): Boolean {
        runCatching { browser.close() }
        browser = CefDetachedBrowser("WebPreview")
        started = false
        isDead = false
        return attach()
    }

    fun loadUrl(url: String) {
        currentUrl = url
        if (started) {
            runCatching { browser.open(url) }
        }
    }

    /** Re-loads the current URL (the toolbar's refresh). */
    fun reload() {
        val target = currentUrl?.takeIf { it.isNotBlank() } ?: return
        if (browser.isAlive) {
            runCatching { browser.open(target) }
        } else {
            started = false
            isDead = false
            startIfNeeded()
        }
    }

    fun setTitle(title: String) {
        pageTitle = title
    }

    /** Unparents the component but keeps the page (sheet → fullscreen). */
    fun detach() {
        browser.releaseComponent(lastComponent)
        lastComponent = null
    }

    fun destroy() {
        isDead = true
        started = false
        runCatching { browser.close() }
    }

    private fun events(): CefRuntime.PageEvents = object : CefRuntime.PageEvents {
        override fun onAddressChanged(url: String) {
            if (url.isNotBlank()) currentUrl = url
        }

        override fun onTitleChanged(title: String) {
            if (title.isNotBlank()) pageTitle = title
        }

        override fun onLoadingStateChanged(isLoading: Boolean, canGoBack: Boolean, canGoForward: Boolean) {
            this@WebViewHolder.isLoading = isLoading
        }

        override fun onLoadFinished(url: String, httpStatusCode: Int) {
            isLoading = false
        }

        override fun onRenderProcessTerminated(status: String, exitCode: Int, url: String) {
            AppLogger.error(TAG, "preview renderer died: $status ($exitCode)")
            isDead = true
        }
    }

    private companion object {
        private const val TAG = "WebPreviewDesktop"
    }
}

/**
 * Owner-scoped holder, matching upstream's `rememberWebViewHolder(url)`.
 *
 * Audit B item 10: the `DisposableEffect` was empty, so a holder — and with it a
 * whole `CefBrowser`, its renderer process and its page — was created every time
 * a chat previewed something and **never** closed, not even when the chat screen
 * left the composition. One page per previewed file, for the life of the process.
 * Now leaving the chat (or previewing a different URL, which re-keys the
 * `remember`) destroys the browser; the dock's own preview surface calls
 * [WebViewHolder.detach] while it is showing the page, and the holder's `isDead`
 * flag is what tells the dock to say "此页面已关闭" instead of mounting a corpse.
 */
@Composable
fun rememberWebViewHolder(url: String): WebViewHolder {
    val appContext = LocalContext.current.applicationContext
    val holder = remember(url) { WebViewHolder(appContext, url) }
    DisposableEffect(holder) {
        onDispose {
            runCatching { holder.destroy() }
                .onFailure { AppLogger.warning("WebPreviewDesktop", "holder destroy failed: ${it.message}") }
        }
    }
    return holder
}

internal fun openInSystemBrowser(url: String?) {
    val target = url?.takeIf { it.isNotBlank() } ?: return
    // A file:// page is the common case in chat: hand the file's folder to the
    // shell instead of a percent-encoded URL, which no Windows browser resolves.
    val local = target.removePrefix("file://").takeIf { target.startsWith("file://") }
    runCatching {
        if (!java.awt.Desktop.isDesktopSupported()) return@runCatching
        val desktop = java.awt.Desktop.getDesktop()
        if (local != null) {
            val file = File(URI("file://" + local))
            if (file.isFile) desktop.open(file) else desktop.open(file.parentFile ?: file)
        } else if (desktop.isSupported(java.awt.Desktop.Action.BROWSE)) {
            desktop.browse(URI(target))
        }
    }.onFailure {
        AppLogger.warning("WebPreviewDesktop", "could not open $target: ${it.message}")
    }
}

/**
 * Chrome around the preview: title, URL, the actions, and the page itself.
 *
 * Renders the real browser when there is one and the pre-M5 dialog content when
 * there is not, so the user always knows which of the two they are looking at.
 */
@Composable
private fun PreviewScaffold(
    holder: WebViewHolder,
    fallbackTitle: String,
    onClose: () -> Unit,
    secondaryLabel: String,
    secondaryIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onSecondary: (() -> Unit)?,
) {
    val phase by CefRuntime.phase.collectAsState()
    // Chromium loads native libraries: start it off the UI thread, once.
    LaunchedEffect(Unit) {
        if (!CefRuntime.isAvailable) withContext(Dispatchers.IO) { CefRuntime.init() }
    }
    val ready = phase is CefRuntime.Phase.Ready
    // Never hand composition a null browser: mount a stable panel now, fill it
    // when the (or a revived) browser exists. See [WebViewHolder.host].
    val host = remember(holder) { holder.host }
    var mounted by remember(holder) { mutableStateOf(false) }
    var attempt by remember(holder) { mutableIntStateOf(0) }
    val dead = holder.isDead
    LaunchedEffect(holder, ready, dead, attempt) {
        if (!ready || dead) {
            mounted = false
            return@LaunchedEffect
        }
        mounted = withContext(Dispatchers.IO) {
            if (attempt > 0) holder.revive() else runCatching { holder.attach() }.getOrDefault(false)
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        PreviewToolbar(
            title = holder.pageTitle.ifBlank { fallbackTitle.ifBlank { holder.currentUrl.orEmpty() } },
            subtitle = holder.currentUrl.orEmpty(),
            isLoading = holder.isLoading,
            onReload = { holder.reload() },
            onOpenExternal = { openInSystemBrowser(holder.currentUrl) },
            secondaryLabel = secondaryLabel,
            secondaryIcon = secondaryIcon,
            onSecondary = onSecondary,
            onClose = onClose,
        )
        HorizontalDivider()
        Box(Modifier.fillMaxSize()) {
            if (mounted) {
                // ONE release path (audit B, JCEF focus). There used to be two —
                // this `DisposableEffect` and `CefSwingHost`'s own `onRelease` —
                // so every unmount detached twice: the second call passed a null
                // component to `releaseComponent`, and on a re-mount the browser
                // could be left parented in a container nobody was drawing.
                // `onRelease` is the contract (it runs when the composition drops
                // the component); the extra effect is gone.
                CefSwingHost(
                    component = host,
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { holder.detach() },
                )
            } else {
                PreviewFallback(
                    url = holder.currentUrl,
                    fallbackTitle = fallbackTitle,
                    ready = ready,
                    reason = (phase as? CefRuntime.Phase.Failed)?.reason,
                    dead = dead,
                    onRetry = if (ready) {
                        {
                            attempt++
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

@Composable
private fun PreviewToolbar(
    title: String,
    subtitle: String,
    isLoading: Boolean,
    onReload: () -> Unit,
    onOpenExternal: () -> Unit,
    secondaryLabel: String,
    secondaryIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onSecondary: (() -> Unit)?,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isLoading) {
            CircularProgressIndicator(Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
            Spacer(Modifier.width(6.dp))
        }
        // Secondary action: the system browser is never the only way to see a
        // page, but it stays one tap away (M5 keeps this on purpose).
        OutlinedButton(onClick = onOpenExternal) {
            Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.width(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Open in browser", style = MaterialTheme.typography.labelMedium)
        }
        if (onSecondary != null) {
            IconButton(onClick = onSecondary) {
                Icon(secondaryIcon, contentDescription = secondaryLabel)
            }
        }
        IconButton(onClick = onReload) {
            Icon(Icons.Default.Refresh, contentDescription = "Reload")
        }
        IconButton(onClick = onClose) {
            Icon(Icons.Default.Close, contentDescription = "Close")
        }
    }
}

/** Chromium unavailable (or still starting): the honest pre-M5 surface. */
@Composable
private fun PreviewFallback(
    url: String?,
    fallbackTitle: String,
    ready: Boolean,
    reason: String?,
    dead: Boolean = false,
    onRetry: (() -> Unit)? = null,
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
            text = when {
                dead -> "页面进程已崩溃，重新加载可以恢复。"
                ready && reason == null -> "Chromium could not open this page. It can still be opened in the system browser."
                reason != null -> "The embedded browser could not start ($reason)."
                else -> "Starting the embedded browser…"
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        if (onRetry != null) {
            TextButton(onClick = onRetry) { Text("重新加载") }
            Spacer(Modifier.height(4.dp))
        }
        TextButton(onClick = { openInSystemBrowser(url) }) { Text("Open in browser") }
    }
}

/**
 * The dock's preview surface (浏览器 tab, preview mode).
 *
 * Same chrome and same browser as before, minus the fullscreen/collapse pair:
 * in the dock the "sheet" and the "fullscreen screen" are the same thing, so
 * only the close action is left.
 */
@Composable
fun WebPreviewDockContent(
    holder: WebViewHolder,
    fallbackTitle: String = "",
    onClose: () -> Unit,
) {
    PreviewScaffold(
        holder = holder,
        fallbackTitle = fallbackTitle,
        onClose = onClose,
        secondaryLabel = "",
        secondaryIcon = Icons.Default.Refresh,
        onSecondary = null,
    )
}

/**
 * Upstream's in-chat preview sheet, docked.
 *
 * `ChatScreen` still calls this every time a page/HTML file is previewed; the
 * desktop stand-in asks the dock to show the *same* holder and composes nothing
 * (a notice here would be drawn on top of the chat, which is exactly what a
 * dialog did before and what decision #2 removes). The close button in the dock
 * calls back into [onDismiss], so the chat's own state clears as before.
 */
@Composable
fun WebPreviewBottomSheet(
    holder: WebViewHolder,
    onDismiss: () -> Unit,
    onExpandFullscreen: (() -> Unit)? = null,
    fallbackTitle: String = "",
    pinSessionId: String? = null,
) {
    LaunchedEffect(holder) {
        DockController.openPreview(holder, fallbackTitle, onClose = onDismiss)
    }
    // Fullscreen has no meaning in the dock: onExpandFullscreen is intentionally unused.
}

/**
 * Upstream's "expanded" preview, docked: a second request for the same holder —
 * the page is already mounted in the browser tab, so this only makes sure the
 * dock is showing it (e.g. after the user closed the panel).
 */
@Composable
fun WebPreviewFullscreenScreen(
    holder: WebViewHolder,
    fallbackTitle: String = "",
    onCollapseToSheet: () -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(holder) {
        DockController.openPreview(holder, fallbackTitle, onClose = onDismiss)
    }
    // Collapsing back to a "sheet" is a no-op: the dock is the one surface.
}
