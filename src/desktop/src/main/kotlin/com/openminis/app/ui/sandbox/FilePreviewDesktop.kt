package com.openminis.app.ui.sandbox

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Desktop stand-ins for upstream's `ui/sandbox/FilePreviewScreen.kt` previews.
 *
 * That screen is an Android View/WebView composition and is not in the compiled set,
 * but `SessionSkillsSheet` reuses its two preview composables, so the names, package
 * and signatures are reproduced here on top of the port's own image decoding and
 * plain file reads.
 */
private const val MAX_TEXT_PREVIEW_BYTES = 128 * 1024

@Composable
fun ImagePreview(item: FileItem) {
    var bitmap by remember(item.file) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var error by remember(item.file) { mutableStateOf<String?>(null) }

    LaunchedEffect(item.file) {
        val result = withContext(Dispatchers.IO) {
            runCatching { android.graphics.BitmapFactory.decodeFile(item.file.absolutePath) }
        }
        bitmap = result.getOrNull()
        error = result.exceptionOrNull()?.message
    }

    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val image = bitmap
        when {
            image != null -> Image(
                bitmap = image.asImageBitmap(),
                contentDescription = item.name,
                modifier = Modifier.fillMaxWidth(),
                contentScale = ContentScale.Fit,
            )
            error != null -> Text(
                text = error.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            else -> Text(text = item.name, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun TextPreview(item: FileItem) {
    var content by remember(item.file) { mutableStateOf<String?>(null) }
    var error by remember(item.file) { mutableStateOf<String?>(null) }

    LaunchedEffect(item.file) {
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val file = item.file
                val length = minOf(file.length(), MAX_TEXT_PREVIEW_BYTES.toLong()).toInt()
                val bytes = ByteArray(length)
                File(file.absolutePath).inputStream().use { it.read(bytes) }
                String(bytes, Charsets.UTF_8)
            }
        }
        content = result.getOrNull()
        error = result.exceptionOrNull()?.message
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .horizontalScroll(rememberScrollState())
            .padding(4.dp),
    ) {
        val text = content
        when {
            text != null -> Text(
                text = text,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            error != null -> Text(
                text = error.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            else -> Text(text = "…", style = MaterialTheme.typography.bodySmall)
        }
    }
}
