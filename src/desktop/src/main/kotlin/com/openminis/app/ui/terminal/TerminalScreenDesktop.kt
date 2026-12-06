package com.openminis.app.ui.terminal

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.openminis.app.sandbox.TerminalSession
import com.openminis.desktop.dock.DockController
import com.openminis.desktop.dock.DockOpenedNotice
import com.openminis.desktop.dock.DockTab
import kotlinx.coroutines.delay

/**
 * Desktop replacement for upstream `ui/terminal/TerminalScreen.kt`.
 *
 * Decision #2 of `docs/DESKTOP-SHELL.md`: the terminal is the dock's 终端 tab,
 * not a screen. The route survives (the chat menu's 终端 item, deep links), so
 * this keeps upstream's exact signature and does two things:
 *
 *  1. hands the session upstream created — a real PowerShell process, see
 *     [TerminalSession] — to the dock, which starts it and shows its transcript;
 *  2. pops itself, so the user lands back where they were with the console
 *     running on the right. If the pop is swallowed (a deep link with nothing
 *     below it, a navigation transition in flight) the compact notice below is
 *     what remains on screen: no dialog, no full-screen takeover.
 */
@Composable
fun TerminalScreen(
    terminalSession: TerminalSession,
    onBack: () -> Unit,
    initCommand: String? = null,
    sessionId: String? = null,
) {
    LaunchedEffect(terminalSession) {
        DockController.openTerminal(
            session = terminalSession,
            initCommand = initCommand,
            sessionId = sessionId,
        )
        // Let the dock paint before unwinding this destination.
        delay(80)
        runCatching { onBack() }
    }
    DockOpenedNotice(
        tab = DockTab.TERMINAL,
        title = initCommand?.takeIf { it.isNotBlank() }?.let { "请求的命令：$it" } ?: "PowerShell 会话",
        detail = "终端在右侧面板中运行；可以用上面的返回键回到之前的页面。",
        onBack = onBack,
    )
}
