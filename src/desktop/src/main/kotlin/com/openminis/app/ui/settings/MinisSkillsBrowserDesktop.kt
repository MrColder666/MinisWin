package com.openminis.app.ui.settings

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
import com.openminis.app.data.repository.SkillRepository

/**
 * Desktop replacement for upstream `ui/settings/MinisSkillsBrowserScreen.kt`,
 * which imports skills by driving a WebView at github.com/OpenMinis/MinisSkills.
 * The desktop has no embedded WebView, so the store is opened in the system
 * browser and the screen says where installs land.
 */
@Composable
fun MinisSkillsBrowserScreen(
    skillRepository: SkillRepository,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Minis Skills", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        Text(
            text = "The in-app skills browser is a WebView. On Windows the " +
                "catalog opens in your system browser \u2014 copy a skill's SKILL.md " +
                "into %APPDATA%\\Minis\\skills to install it, or add the repo under " +
                "Settings \u2192 Skills.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = {
                runCatching {
                    if (java.awt.Desktop.isDesktopSupported()) {
                        java.awt.Desktop.getDesktop().browse(java.net.URI("https://github.com/OpenMinis/MinisSkills"))
                    }
                }
            },
        ) { Text("Open skills repository") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack) { Text("Back") }
    }
}
