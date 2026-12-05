package com.openminis.app.ui.chat.share

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.openminis.app.ui.chat.ChatMessage
import com.openminis.app.ui.chat.ChatViewModel
import org.json.JSONObject
import java.io.File

/**
 * The multi-select "Share Chat" picker on Windows.
 *
 * On Android the picker composes the chat's own rows offscreen in a `ComposeView`
 * and draws them into bitmaps / a PDF (`ChatExportRenderer`) so the exported file
 * looks exactly like the session. That pipeline is built on `android.view.View`,
 * `ViewRootForTest`, `Bitmap.compress` and `PdfRenderer`, none of which exist on
 * the JVM desktop: the whole `ui/chat/share` package is therefore excluded from
 * the ported set (see `port/upstream-files.txt`) and this file provides the
 * API-compatible surface the rest of the app calls into.
 *
 * The picker itself opens as a dialog that says sharing a chat is not available on
 * Windows yet; [buildChatShareRequest] still returns a request so the calling
 * screen keeps its single code path.
 */

/** What the picker needs to open: the cells to choose from, the title, the model. */
internal class ChatShareRequest(
    val title: String,
    val messageCount: Int,
    val initialSelection: Set<String> = emptySet(),
)

/** The chat's shareable cells, or null when there is nothing to share. */
internal fun buildChatShareRequest(
    viewModel: ChatViewModel,
    messageId: String?,
    newChatTitle: String,
    context: android.content.Context,
): ChatShareRequest? = ChatShareRequest(newChatTitle, 0)

/** The export picker. On Windows there is no offscreen renderer, so it explains that. */
@Composable
internal fun ChatShareSelectionDialog(request: ChatShareRequest, onDismiss: () -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss) {
        androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = request.title,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Sharing a chat as an image or PDF is not available on Windows yet.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                androidx.compose.material3.TextButton(onClick = onDismiss) { Text("OK") }
            }
        }
    }
}

/** The debug-RPC host the chat screen mounts; nothing to mount on Windows. */
@Composable
internal fun ChatShareDebugHost(sessionId: String, viewModel: ChatViewModel, openPicker: (String?) -> Unit) = Unit

/** `debug.chatShare.*` RPC entry points: absent on the desktop build. */
internal object ChatShareDebugRpc {
    suspend fun openPicker(params: JSONObject): JSONObject =
        JSONObject().put("ok", false).put("error", "chatShare is not available on the desktop port")

    suspend fun render(params: JSONObject): JSONObject =
        JSONObject().put("ok", false).put("error", "chatShare is not available on the desktop port")
}

// ---------------------------------------------------------------------------
// Export surface: the shapes the picker/preview code on Android builds against.
// ---------------------------------------------------------------------------

internal data class ChatExportOptions(
    val format: Format = Format.IMAGE,
    val wideLayout: Boolean = false,
    val dark: Boolean = false,
    val adaptiveTables: Boolean = false,
) {
    enum class Format { IMAGE, PDF }
}

internal sealed class ChatExportError(message: String) : Exception(message) {
    object NothingToExport : ChatExportError("nothing to export")
    object ImageTooLarge : ChatExportError("image too large")
    object WriteFailed : ChatExportError("write failed")
}

/** Where exported groups are composed; on Windows nothing is composed. */
internal class ChatExportStage(val context: android.content.Context) {
    val density: Float get() = 1f

    fun dispose() = Unit
}

/** A composed, laid-out group. The desktop never composes one. */
internal class ChatExportLaid(val widthPx: Int, val heightPx: Int)

/** The single group view the export lays out: rows at the chosen width. */
@Composable
internal fun ChatExportSurface(dark: Boolean, content: @Composable () -> Unit) = content()

/** One group of selected cells rendered at the export's width. */
@Composable
internal fun ChatExportGroupView(
    cells: List<Any?>,
    messages: Map<String, ChatMessage>,
    rowWidthDp: Float,
    canvasWidthDp: Float,
    pageColor: Color,
) = Unit

/** Offscreen chat export (image / PDF). Not implemented on the desktop port. */
internal class ChatExportRenderer {

    class Result(
        val file: File,
        val width: Int,
        val height: Int,
        val scale: Float,
        val pageCount: Int,
        val units: Int,
    )

    /** The reading width of a row, shared with the picker's layout preview. */
    val rowWidthDp: Float = 0f

    /** Exports are held in memory while the preview is open; nothing to clear here. */
    fun clearExports() = Unit

    /** Renders the request and reports the resulting files; unsupported on Windows. */
    suspend fun render(): List<Result> = throw ChatExportError.NothingToExport
}
