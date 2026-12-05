package com.openminis.desktop.platform

import androidx.activity.result.contract.DesktopFilePickers
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import javax.swing.JFileChooser
import javax.swing.SwingUtilities

/**
 * Wires the app's file pickers to the desktop.
 *
 * Upstream asks for files through `rememberLauncherForActivityResult` (SAF on
 * Android). On the desktop every contract funnels into [DesktopFilePickers],
 * whose handler is null until something installs one — without this, "Choose
 * from Files…", image attachments and folder choices all answer "cancelled".
 *
 * File dialogs are the native Windows ones (AWT FileDialog); directory choice,
 * which FileDialog cannot express, falls back to JFileChooser.
 */
object FilePickers {

    fun install() {
        DesktopFilePickers.handler = { request ->
            when (request.kind) {
                DesktopFilePickers.Kind.OPEN_FILE,
                DesktopFilePickers.Kind.PICK_MEDIA,
                -> openFiles(request, multiple = false)
                DesktopFilePickers.Kind.OPEN_FILES -> openFiles(request, multiple = true)
                DesktopFilePickers.Kind.SAVE_FILE -> saveFile(request)
                DesktopFilePickers.Kind.OPEN_DIRECTORY -> openDirectory()
            }
        }
    }

    private fun openFiles(request: DesktopFilePickers.Request, multiple: Boolean): List<File>? =
        onEdt {
            val dialog = FileDialog(null as Frame?, "Open", FileDialog.LOAD)
            dialog.isMultipleMode = multiple
            applyFilter(dialog, request)
            dialog.isVisible = true
            val files = dialog.files?.toList().orEmpty()
            if (files.isEmpty()) null else files
        }

    private fun saveFile(request: DesktopFilePickers.Request): List<File>? =
        onEdt {
            val dialog = FileDialog(null as Frame?, "Save", FileDialog.SAVE)
            request.suggestedName?.let { dialog.file = it }
            dialog.isVisible = true
            val name = dialog.file ?: return@onEdt null
            listOf(File(dialog.directory ?: ".", name))
        }

    private fun openDirectory(): List<File>? = onEdt {
        val chooser = JFileChooser().apply {
            fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            isMultiSelectionEnabled = false
            dialogTitle = "Choose a folder"
        }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
            chooser.selectedFile?.let { listOf(it) }
        } else {
            null
        }
    }

    /**
     * FileDialog's filter only understands `*.ext` wildcards; the request
     * carries MIME types, so the extension list is derived from the few that
     * matter for this app (backups, images, documents).
     */
    private fun applyFilter(dialog: FileDialog, request: DesktopFilePickers.Request) {
        val extensions = request.mimeTypes.flatMap { mime ->
            when {
                mime.startsWith("image/") -> listOf(mime.substringAfter('/').replace("jpeg", "jpg"))
                mime == "application/zip" || mime == "application/octet-stream" -> listOf("zip", "minisbak")
                mime.startsWith("text/") -> listOf("txt", "md")
                else -> emptyList()
            }
        }.distinct()
        if (extensions.isNotEmpty()) {
            dialog.setFilenameFilter { _, name -> extensions.any { name.endsWith(".$it", ignoreCase = true) } }
        }
    }

    private fun <T> onEdt(block: () -> T): T {
        if (SwingUtilities.isEventDispatchThread()) return block()
        var result: T? = null
        var error: Throwable? = null
        SwingUtilities.invokeAndWait {
            try {
                result = block()
            } catch (t: Throwable) {
                error = t
            }
        }
        error?.let { throw it }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }
}
