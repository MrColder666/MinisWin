package com.openminis.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.openminis.app.ui.components.MinisButton
import com.openminis.app.ui.components.MinisOutlinedButton
import com.openminis.app.ui.components.RowLabel
import com.openminis.app.ui.components.SectionCard
import com.openminis.app.ui.components.SectionDivider
import com.openminis.app.ui.components.SectionFooter
import com.openminis.app.ui.components.SectionHeader
import com.openminis.app.ui.theme.MinisTheme

/**
 * M1 beachhead: the window renders upstream's own theme and components, not a
 * re-drawing. If this screen looks right, the design system ported correctly
 * and the real screens can be compiled against it.
 */
fun main() = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "Minis",
        state = rememberWindowState(size = DpSize(1180.dp, 820.dp)),
    ) {
        MinisTheme(darkTheme = true) {
            DesignSystemProbe()
        }
    }
}

@Composable
private fun DesignSystemProbe() {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp)) {
            Text("Minis", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "上游主题与组件直编验证 · v0.2.0",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))

            SectionHeader("模型")
            SectionCard {
                RowLabel("Anthropic · Claude Sonnet 4.5")
                SectionDivider()
                RowLabel("OpenAI · GPT-5")
                SectionDivider()
                RowLabel("Google · Gemini 3 Pro")
            }
            SectionFooter("这一整块由上游 ui/components/SectionDesign.kt 渲染，未作改动。")

            Spacer(Modifier.height(24.dp))
            SectionHeader("按钮")
            Row(verticalAlignment = Alignment.CenterVertically) {
                MinisButton(onClick = {}) { Text("主按钮") }
                Spacer(Modifier.width(12.dp))
                MinisOutlinedButton(onClick = {}) { Text("次要按钮") }
                Spacer(Modifier.width(12.dp))
                Text("文字按钮", style = MaterialTheme.typography.bodyMedium)
            }

            Spacer(Modifier.height(24.dp))
            SectionHeader("排版")
            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(16.dp)) {
                Text("Headline", style = MaterialTheme.typography.headlineSmall)
                Text("Title", style = MaterialTheme.typography.titleMedium)
                Text("Body", style = MaterialTheme.typography.bodyMedium)
                Text("Caption", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
