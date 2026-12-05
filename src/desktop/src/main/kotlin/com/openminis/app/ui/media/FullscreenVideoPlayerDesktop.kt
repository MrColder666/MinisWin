package com.openminis.app.ui.media

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File

/**
 * Desktop stand-in for upstream's `ui/media/InlineMediaPlayer.kt` full-screen video
 * dialog (an `AndroidView(VideoView)` composition).
 *
 * Windows has no `VideoView`; the port plays media through the OS handler instead, so
 * this dialog offers to hand the file to the default player and otherwise shows the
 * file it was asked to show. Same signature as upstream, so `ChatScreen` and
 * `StreamingMarkdownText` compile unchanged.
 */
@Composable
fun MinisFullscreenVideoPlayer(
    file: File,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        ) {
            Text(
                text = file.name,
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "Video playback uses the Windows media player.",
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodySmall,
            )
            Button(
                onClick = {
                    runCatching {
                        if (java.awt.Desktop.isDesktopSupported()) {
                            java.awt.Desktop.getDesktop().open(file)
                        }
                    }
                    onDismiss()
                },
            ) { Text("Play") }
            Button(onClick = onDismiss) { Text("Close") }
        }
    }
}
