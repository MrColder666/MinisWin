package com.openminis.desktop.web

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.awt.SwingPanel
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.openminis.app.browser.BrowserWebViewHandle
import com.openminis.app.logging.AppLogger

/**
 * A real Chromium view inside the Compose hierarchy.
 *
 * Compose cannot host an AWT component itself, so the tab's `CefBrowser`
 * component is bridged through `SwingPanel`. Since M2 the browser is *owned by
 * the tab* (`CefTabSession`, registered in [CefTabs]), not by this composable:
 *
 *  - `key(manager)` gives every tab its own `SwingPanel`; switching tabs
 *    disposes this container and mounts the next tab's component;
 *  - [CefTabSession.releaseComponent] only detaches the component from the Swing
 *    container — the browser, its history and its page stay alive, and the same
 *    component is mounted again when the user comes back;
 *  - the agent (`CefBrowserEngine`) drives the very same browser, so what
 *    `browser_use` does is what the user sees.
 *
 * When Chromium is not available the caller (`BrowserWebView`) shows its own
 * fallback; here a missing component just renders an explanation.
 */
@Composable
fun CefBrowserSurface(handle: BrowserWebViewHandle, modifier: Modifier = Modifier) {
    val manager = handle.manager
    key(manager) {
        val session = remember(manager) { CefTabs.ensure(manager) }
        val component = remember(session) {
            runCatching { session.component() }
                .onFailure { AppLogger.warning("CefBrowser", "jcef: no component: ${it.message}") }
                .getOrNull()
        }
        if (component == null) {
            NoBrowser(modifier)
        } else {
            DisposableEffect(session, component) {
                onDispose { session.releaseComponent(component) }
            }
            SwingPanel(
                modifier = modifier,
                factory = { component },
            )
        }
    }
}

/** Chromium is up but this tab's browser could not be built (or is being rebuilt). */
@Composable
private fun NoBrowser(modifier: Modifier) {
    Column(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("This tab has no browser yet", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Chromium refused a browser for this tab (it may be recovering from a crashed " +
                "renderer). Retry the navigation, or close the tab and open a new one.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
