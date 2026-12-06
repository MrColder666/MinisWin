package com.openminis.desktop.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 终端 tab: a real PowerShell console inside the dock.
 *
 * The process is a [TerminalSession] — `powershell.exe -NoLogo -NoProfile
 * -NoExit -Command -` with piped stdin/stdout, or `MINIS_SHELL` when set. One
 * runspace lives for the life of the session, so `cd`, variables and functions
 * survive between typed commands; the transcript lives in the session, so
 * switching to 浏览器 and back shows the same scrollback.
 *
 * Rendering (v0.8.5): the console is a `LazyColumn` over the session's bounded
 * line list (last 2 000 lines) and scrolls through a `LazyListState`. It used to
 * be one `Text` holding the whole 200 000-character transcript inside a
 * `verticalScroll`: every 8 KB the shell wrote re-shaped the entire string on the
 * UI thread, so a chatty command (`dir /s`, `git log`) froze the window until it
 * finished. Now only the rows on screen are composed, and the work per chunk is
 * one small list copy on the reader thread.
 *
 * Typed lines are echoed by us (`PS> …`): with a pipe the shell never echoes.
 * Ctrl+C restarts the shell (documented in `TerminalSession.interrupt`) because
 * a pipe has no SIGINT to raise — and the transcript says so.
 */
@Composable
fun DockTerminalTab() {
    val appContext = LocalContext.current.applicationContext
    val target by DockController.terminalTarget.collectAsState()
    // One shell for the tab even across remounts (see DockController.defaultTerminalSession).
    val session = target?.session ?: DockController.defaultTerminalSession(appContext)

    var command by remember { mutableStateOf("") }
    val lines by session.lines.collectAsState()
    val state by session.state.collectAsState()
    val clearVersion by session.clearVersion.collectAsState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // One place for "send what is typed": Enter (key or IME) and the button.
    // Starting a shell spawns a process, so it happens on the IO dispatcher.
    val submit: () -> Unit = {
        val line = command
        command = ""
        if (line.isNotBlank()) {
            scope.launch {
                withContext(Dispatchers.IO) {
                    if (!session.isRunning) session.start(target?.sessionId)
                    session.sendLine(line)
                }
            }
        }
        Unit
    }

    // Start the shell on first mount of this tab; a route that asked for a
    // specific command (`initCommand`) has it typed once the prompt exists.
    LaunchedEffect(session, target?.seq) {
        if (!session.isRunning) {
            // Spawning PowerShell blocks for a moment: keep it off the UI thread.
            withContext(Dispatchers.IO) { session.start(target?.sessionId) }
        }
        val init = target?.initCommand
        if (!init.isNullOrBlank()) {
            withContext(Dispatchers.IO) { session.sendLine(init) }
            // Consumed: a later revisit of this tab must not type it again.
            DockController.consumeInitCommand()
        }
    }

    // Follow the tail as output arrives (and after a restart/clear). Only the
    // list state moves — no re-shaping of the transcript, so a fast writer
    // cannot starve the frame.
    //
    // v0.9.0 (P2-5), two defects of the `lines.size` key:
    //  1. the line list is a 2 000-line ring buffer, so once it is full `size`
    //     stops changing — the console stopped following output exactly when
    //     there was the most of it. [TerminalSession.revision] is monotonic.
    //  2. it scrolled unconditionally, so scrolling up to read something was
    //     undone by the next byte the shell wrote. Now it only follows while the
    //     user is already at the bottom (the usual "sticky tail").
    val revision by session.revision.collectAsState()
    LaunchedEffect(session, clearVersion, revision) {
        if (lines.isEmpty()) return@LaunchedEffect
        // No layout yet (first composition after a remount) counts as "at the
        // bottom": opening the tab should show the tail, not the scrollback top.
        val visible = listState.layoutInfo.visibleItemsInfo
        val atBottom = visible.isEmpty() || visible.last().index >= lines.lastIndex - 1
        if (atBottom) runCatching { listState.scrollToItem(lines.lastIndex) }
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
            // Ctrl+C: a pipe has no VINTR, so `sendInterrupt()` (a 0x03 byte into
            // stdin) did nothing visible. `interrupt()` explains and restarts the
            // shell, which is the only thing that stops a hung native command here.
            TextButton(onClick = {
                scope.launch { withContext(Dispatchers.IO) { session.interrupt() } }
            }) {
                Text("Ctrl+C", style = MaterialTheme.typography.labelSmall)
            }
            TextButton(onClick = { session.clearOutput() }) {
                Icon(Icons.Outlined.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
            }
            TextButton(onClick = {
                scope.launch { withContext(Dispatchers.IO) { session.restart(keepTranscript = false) } }
            }) {
                Icon(Icons.Outlined.RestartAlt, contentDescription = "新会话", modifier = Modifier.size(16.dp))
            }
        }
        HorizontalDivider()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(MaterialTheme.colorScheme.surface),
        ) {
            if (lines.isEmpty()) {
                Text(
                    text = "正在准备 ${session.shellLabel}…",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    itemsIndexed(lines) { _, line ->
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurface,
                            softWrap = true,
                        )
                    }
                }
            }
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
