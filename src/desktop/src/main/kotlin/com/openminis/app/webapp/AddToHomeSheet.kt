package com.openminis.app.webapp

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/**
 * Desktop replacement for upstream `webapp/AddToHomeSheet`.
 *
 * Upstream is a bottom sheet that names the app, picks an icon, writes a
 * `WebAppShortcutEntity` and calls `ShortcutPinner.pin()` — Android's
 * `ShortcutManagerCompat.requestPinShortcut`, which needs a launcher. Windows has
 * no home screen to pin to, so this dialog explains that and dismisses.
 *
 * The signature (a `@Composable (WebAppSource, () -> Unit)`) is what
 * `ChatScreen` and `FileBrowserScreen` call, so those files compile unchanged.
 */
@Composable
fun AddToHomeSheet(
    source: WebAppSource,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to Home") },
        text = {
            Text(
                "\"${source.fileName}\" can't be pinned on Windows — there is no home screen " +
                    "to add it to. Open the file from the workspace or the file browser instead.",
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("OK") }
        },
    )
}
