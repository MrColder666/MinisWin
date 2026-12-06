package com.openminis.desktop.system

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Fallback #3 of the notification chain: a banner inside the window.
 *
 * It is the last resort — when the WinRT toast is unavailable *and* there is no
 * tray icon to hang a balloon on — so its job is to be impossible to miss when
 * the user comes back to the window, and to explain the non-obvious cases (a
 * window hidden to the tray, a toast path that failed). It is also what
 * `WindowController.hideToTray` uses to say "Minis is still running".
 *
 * Rendered by `Main.kt` as an overlay on top of the shell, aligned top-centre; it
 * auto-dismisses (see [Notifier.showBanner]) and can be acted on ("打开") or
 * closed by hand.
 */
@Composable
fun NotificationBanner(modifier: Modifier = Modifier) {
    val banner by Notifier.banner.collectAsState()
    val current = banner ?: return

    Surface(
        modifier = modifier.padding(top = 12.dp).widthIn(max = 560.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = MaterialTheme.shapes.medium,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.width(360.dp)) {
                Text(current.title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(
                    current.body,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                )
            }
            if (current.sessionId != null) {
                TextButton(onClick = {
                    WindowController.show()
                    WindowController.openSession(current.sessionId)
                    Notifier.dismissBanner()
                }) { Text("打开") }
            } else {
                TextButton(onClick = {
                    WindowController.show()
                    Notifier.dismissBanner()
                }) { Text("知道了") }
            }
            TextButton(onClick = { Notifier.dismissBanner() }) { Text("关闭") }
        }
    }
}
