package com.openminis.app.ui.chat.voice

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp

/**
 * The voice transcript's edit mode.
 *
 * On Android this is a real `EditText` (see `ui/chat/voice/VoiceTranscriptEditor.kt`
 * upstream), because Compose's text fields count clicks for the mouse only and a
 * double tap on touch merely moved the caret. The desktop has a mouse, so the
 * Compose field behaves like the iOS editor already — this is the same
 * `BasicTextField` the Android version replaced.
 */
@Composable
internal fun VoiceTranscriptEditor(
    value: String,
    onValueChange: (String) -> Unit,
    maxHeight: Dp,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier.heightIn(max = maxHeight)) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = LocalTextStyle.current.merge(
                TextStyle(color = MaterialTheme.colorScheme.onSurface),
            ),
            modifier = Modifier.heightIn(max = maxHeight),
        )
    }
}
