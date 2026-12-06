package com.openminis.desktop.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * The compact stand-in every former modal route renders now.
 *
 * Decision #2 of `docs/DESKTOP-SHELL.md`: 终端 / 浏览器 / 文件预览 are dock tabs,
 * so a route that used to take the window (or open a dialog) opens the dock and
 * shows this card for the frame or two before it pops itself — and stays as the
 * permanent explanation when there is nothing to pop (a deep link, or a route
 * that is the start destination).
 *
 * Deliberately small: it never draws a Dialog and never covers the shell.
 */
@Composable
fun DockOpenedNotice(
    tab: DockTab,
    title: String = "",
    detail: String? = null,
    onBack: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(12.dp))
                .padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (tab) {
                        DockTab.TERMINAL -> Icons.Outlined.Terminal
                        DockTab.BROWSER -> Icons.Outlined.Language
                        DockTab.FILES -> Icons.Outlined.Folder
                    },
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.size(8.dp))
                Text("已在右侧打开：${tab.label}", style = MaterialTheme.typography.titleSmall)
            }
            if (title.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = detail ?: "桌面端不再为此弹窗：面板可以收起（chevron）或关闭（✕），内容不会丢。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (onBack != null) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onBack) {
                    Icon(Icons.Outlined.ChevronLeft, contentDescription = null, modifier = Modifier.size(16.dp))
                    Text("返回")
                }
            }
        }
    }
}
