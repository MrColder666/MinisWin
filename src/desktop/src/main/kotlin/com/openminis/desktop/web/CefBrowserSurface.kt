package com.openminis.desktop.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openminis.app.browser.BrowserWebViewHandle
import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.BorderLayout
import java.awt.Component
import javax.swing.JPanel

/**
 * A real Chromium view inside the Compose hierarchy.
 *
 * Compose cannot host an AWT component itself, so the tab's `CefBrowser`
 * component is bridged through `SwingPanel`. Since M2 the browser is *owned by
 * the tab* (`CefTabSession`, registered in [CefTabs]), not by this composable:
 *
 *  - `key(manager)` gives every tab its own panel; switching tabs disposes this
 *    container and mounts the next tab's component;
 *  - [CefTabSession.detachFrom] only detaches the component from the Swing
 *    container — the browser, its history and its page stay alive, and the same
 *    component is mounted again when the user comes back;
 *  - the agent (`CefBrowserEngine`) drives the very same browser, so what
 *    `browser_use` does is what the user sees.
 *
 * ## Why a wrapper panel (v0.8.5)
 *
 * `session.component()` returns null while CEF is still building the browser —
 * that is normal, `onAfterCreated` has not run yet. The old code put that null in
 * a `remember`, so the tab showed "This tab has no browser yet" for the whole
 * life of the screen even though the browser appeared a second later; closing and
 * reopening the dock did not help either. Now composition always gets a *stable*
 * `JPanel` ([host]) that exists immediately, and the real component is dropped
 * into it from a coroutine once it exists. Nothing native is created during
 * composition, and no state is `remember`ed around a null.
 *
 * A crashed renderer is recreated the same way: the retry action calls
 * [CefTabSession.recreate], which closes the dead browser and builds a fresh one.
 */
@Composable
fun CefBrowserSurface(handle: BrowserWebViewHandle, modifier: Modifier = Modifier) {
    val manager = handle.manager
    key(manager) {
        val session = remember(manager) { CefTabs.ensure(manager) }
        val phase by CefRuntime.phase.collectAsState()
        val created by session.createdState.collectAsState()

        // Stable AWT host: created on the EDT (composition runs there), empty
        // until the browser exists. Never null, so it can be remembered safely.
        val host = remember(session) { JPanel(BorderLayout()) }
        var mounted by remember(session) { mutableStateOf(false) }
        var failure by remember(session) { mutableStateOf<String?>(null) }
        var attempt by remember(session) { mutableIntStateOf(0) }

        LaunchedEffect(session, phase, created, attempt) {
            if (phase is CefRuntime.Phase.Failed) {
                mounted = false
                failure = (phase as CefRuntime.Phase.Failed).reason
                return@LaunchedEffect
            }
            if (!CefRuntime.isAvailable) {
                mounted = false
                failure = null
                return@LaunchedEffect
            }
            // Creating the browser (and, after a crash, recreating it) blocks until
            // CEF answers: it must not run on the composition/render thread.
            val ok = withContext(Dispatchers.IO) {
                if (attempt > 0) runCatching { session.recreate() }.getOrDefault(false) else true
                session.attachTo(host)
            }
            mounted = ok
            failure = when {
                ok -> null
                manager.isRendererDead -> "页面进程已崩溃"
                else -> "浏览器还没准备好"
            }
            AppLogger.info("CefBrowser", "tab mount: attached=$ok (attempt=$attempt)")
        }

        if (mounted) {
            CefSwingHost(component = host, modifier = modifier) { panel -> session.detachFrom(panel) }
        } else if (failure == null) {
            StartingPane(modifier)
        } else {
            // A delegated property cannot be smart-cast; read it once.
            val reason = failure.orEmpty()
            NoBrowser(
                modifier = modifier,
                reason = reason,
                onRetry = {
                    failure = null
                    attempt++
                },
            )
        }
    }
}

/** Chromium is starting (or this tab's browser is): say so instead of showing a void. */
@Composable
private fun StartingPane(modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.height(8.dp))
        Text("正在启动页面…", style = MaterialTheme.typography.bodySmall)
    }
}

/**
 * Mounts one browser's AWT component in the Compose hierarchy.
 *
 * Shared by the browser tab ([CefBrowserSurface]) and by the in-chat HTML
 * preview (`com.openminis.app.ui.preview`), which owns a browser without being
 * a tab. [onRelease] runs when the composition drops the component: it detaches
 * the component from its Swing container without closing the page, so the same
 * browser can be mounted again later (switching tabs, expanding the preview to
 * fullscreen).
 */
@Composable
fun CefSwingHost(
    component: Component,
    modifier: Modifier = Modifier,
    onRelease: (Component) -> Unit = {},
) {
    DisposableEffect(component) {
        onDispose {
            runCatching { onRelease(component) }
                .onFailure { AppLogger.warning("CefBrowser", "release failed: ${it.message}") }
        }
    }
    SwingPanel(
        modifier = modifier,
        factory = { component },
    )
}

/** Chromium is up but this tab's browser could not be built — with a way out. */
@Composable
private fun NoBrowser(modifier: Modifier, reason: String, onRetry: () -> Unit) {
    Column(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("这个标签页暂时没有浏览器", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "$reason。Chromium 可能刚刚重启，也可能在从崩溃的渲染进程里恢复。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(12.dp))
        TextButton(onClick = onRetry) { Text("重新加载页面") }
    }
}
