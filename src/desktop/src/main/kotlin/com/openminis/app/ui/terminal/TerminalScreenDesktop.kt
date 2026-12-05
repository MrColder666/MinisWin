package com.openminis.app.ui.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openminis.app.sandbox.TerminalSession

/**
 * Desktop replacement for upstream `ui/terminal/TerminalScreen.kt`.
 *
 * The Android screen hosts a VT100 emulator view over a PRoot pty. The
 * desktop runs shell commands through the platform shell, so this screen
 * explains where to run them instead of opening a pty it cannot attach to.
 * The parameters mirror the upstream composable so the navigation graph is
 * untouched.
 */
@Composable
fun TerminalScreen(
    terminalSession: TerminalSession,
    onBack: () -> Unit,
    initCommand: String? = null,
    sessionId: String? = null,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Terminal", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        Text(
            text = "The in-app terminal attaches to the Android PRoot pty. " +
                "On Windows, shell commands run in the configured shell " +
                "(Git Bash, WSL or PowerShell); open that shell directly to work " +
                "interactively.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if (!initCommand.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Requested command: $initCommand",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        if (!sessionId.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Session: $sessionId",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onBack) { Text("Back") }
    }
}
