package com.openminis.desktop.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.openminis.app.sandbox.TerminalSession
import kotlinx.coroutines.launch

/**
 * 终端 tab: a real PowerShell console inside the dock.
 *
 * The process is a [TerminalSession] — `powershell.exe -NoLogo -NoProfile
 * -NoExit -Command -` with piped stdin/stdout, or `MINIS_SHELL` when set. One
 * runspace lives for the life of the session, so `cd`, variables and functions
 * survive between typed commands; the transcript (ANSI-stripped) lives in the
 * session, so switching to 浏览器 and back shows the same scrollback.
 *
 * Typed lines are echoed by us (`PS> …`): with a pipe the shell never echoes.
 * Ctrl+C restarts the shell (documented in `TerminalSession.interrupt`) because
 * a pipe has no SIGINT to raise.
 */
@Composable
fun DockTerminalTab() {
    val appContext = LocalContext.current.applicationContext
    val target by DockController.terminalTarget.collectAsState()
    // One shell for the tab even across remounts (see DockController.defaultTerminalSession).
    val session = target?.session ?: DockController.defaultTerminalSession(appContext)

    var command by remember { mutableStateOf("") }
    val transcript by session.transcript.collectAsState()
    val state by session.state.collectAsState()
    val clearVersion by session.clearVersion.collectAsState()
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()

    // One place for "send what is typed": Enter (key or IME) and the button.
    val submit: () -> Unit = {
        val line = command
        command = ""
        if (line.isNotBlank()) {
            if (!session.isRunning) session.start()
            session.sendLine(line)
        }
        scope.launch { runCatching { scroll.scrollTo(scroll.maxValue) } }
        Unit
    }

    // Start the shell on first mount of this tab; a route that asked for a
    // specific command (`initCommand`) has it typed once the prompt exists.
    LaunchedEffect(session, target?.seq) {
        if (!session.isRunning) {
            // Spawning PowerShell blocks for a moment: keep it off the UI thread.
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { session.start(target?.sessionId) }
        }
        val init = target?.initCommand
        if (!init.isNullOrBlank()) {
            session.sendLine(init)
            // Consumed: a later revisit of this tab must not type it again.
            DockController.consumeInitCommand()
        }
    }

    // Follow the tail as output arrives (and after a restart/clear).
    LaunchedEffect(transcript.length, clearVersion) {
        runCatching { scroll.scrollTo(scroll.maxValue) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = session.shellLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (state == TerminalSession.State.BOOTING) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
            }
            TextButton(onClick = { session.sendInterrupt() }) { Text("Ctrl+C", style = MaterialTheme.typography.labelSmall) }
            TextButton(onClick = { session.clearOutput() }) {
                Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            TextButton(onClick = { session.restart(keepTranscript = false) }) {
                Icon(Icons.Outlined.RestartAlt, contentDescription = "新会话", modifier = Modifier.size(16.dp))
            }
        }
        HorizontalDivider()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(MaterialTheme.colorScheme.surface)
                .verticalScroll(scroll)
                .padding(horizontal = 8.dp, vertical = 6.dp),
        ) {
            Text(
                text = transcript.ifEmpty { "正在准备 ${session.shellLabel}…" },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                value = command,
                onValueChange = { command = it },
                modifier = Modifier.weight(1f).onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Enter) {
                        submit()
                        true
                    } else {
                        false
                    }
                },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                placeholder = { Text("输入命令，回车发送", style = MaterialTheme.typography.bodySmall) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
            )
        }
    }
}
