package com.openminis.desktop.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import com.openminis.app.ui.preview.WebPreviewDockContent
import com.openminis.app.ui.preview.WebViewHolder
import com.openminis.app.ui.sandbox.FileItem
import com.openminis.app.ui.sandbox.ImagePreview
import com.openminis.app.ui.sandbox.TextPreview
import com.openminis.desktop.platform.AppPaths
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files

/**
 * 文件 tab: the Windows counterpart of the sandbox file browser + preview.
 *
 * `%LOCALAPPDATA%\Minis` is what `/var/minis` is on the phone, so the dock walks
 * exactly the folders the agent works in (workspace / attachments / shared /
 * offloads / browser / skills / memory / downloads) and previews a file in
 * place: text and images through upstream's own preview composables, HTML in the
 * same Chromium the browser tab uses.
 *
 * Route-driven usage stays intact: when upstream asks for a file
 * (`FileBrowserScreen` / `FilePreviewScreen`, which used to be a full screen and
 * a dialog), its `onPreviewFile` hook is called for a tapped file, so the
 * caller's own navigation is what re-enters the dock.
 */
@Composable
fun DockFilesTab() {
    val target by DockController.filesTarget.collectAsState()
    val roots = remember {
        listOf(
            "workspace" to AppPaths.workspace,
            "attachments" to AppPaths.attachments,
            "shared" to AppPaths.shared,
            "offloads" to AppPaths.offloads,
            "browser" to AppPaths.browser,
            "skills" to AppPaths.skills,
            "memory" to AppPaths.memory,
            "downloads" to AppPaths.downloads,
        ).map { it.first to it.second.toFile() }
    }
    var current by remember { mutableStateOf(FilesTabState.current) }
    var preview by remember { mutableStateOf(FilesTabState.preview) }
    var showHidden by remember { mutableStateOf(FilesTabState.showHidden) }
    // Only a retry after a failed listing re-runs the IO job; the directory and
    // the hidden toggle are the real keys.
    var retry by remember { mutableStateOf(0) }

    // A route's request is applied once and then dropped from the request object,
    // so switching dock tabs (which remounts this composable) neither replays it
    // nor loses where the user had browsed to.
    LaunchedEffect(target?.seq) {
        val request = target ?: return@LaunchedEffect
        request.directory?.takeIf { it.isDirectory }?.let { current = it }
        request.file?.let { file ->
            file.file.parentFile?.let { current = it }
            preview = file
        }
        DockController.consumeFilesRequest()
    }
    LaunchedEffect(current, preview, showHidden) {
        FilesTabState.current = current
        FilesTabState.preview = preview
        FilesTabState.showHidden = showHidden
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            roots.forEach { (label, dir) ->
                TextButton(onClick = { current = dir; preview = null }) {
                    Text(label, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        HorizontalDivider()
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { current.parentFile?.let { current = it } },
                enabled = current.parentFile != null,
                modifier = Modifier.size(28.dp),
            ) {
                Icon(Icons.Outlined.ArrowUpward, contentDescription = "上一级", modifier = Modifier.size(16.dp))
            }
            Text(
                text = current.absolutePath,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { showHidden = !showHidden }, modifier = Modifier.size(28.dp)) {
                Icon(
                    if (showHidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = "显示隐藏文件",
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        HorizontalDivider()
        val file = preview
        if (file != null) {
            FilePreviewPane(
                item = file,
                onClose = { preview = null },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        } else {
            // Listing is IO: `remember { listDirectory(...) }` ran listFiles + three
            // stats per child + a full sort *on the composition thread*, which froze
            // the window for 0.5–3 s in a big folder and showed nothing while it did
            // (v0.8.5). It is a produceState on Dispatchers.IO now, keyed on
            // (directory, show hidden), with its own loading and error states.
            val listing by produceState<DirectoryListing>(
                initialValue = DirectoryListing.Loading,
                current,
                showHidden,
                retry,
            ) {
                value = DirectoryListing.Loading
                value = withContext(Dispatchers.IO) {
                    runCatching { listDirectory(current, showHidden) }
                        .fold(
                            onSuccess = { DirectoryListing.Loaded(it) },
                            onFailure = { DirectoryListing.Failed(it.message ?: "无法读取这个文件夹") },
                        )
                }
            }
            when (val result = listing) {
                is DirectoryListing.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                }
                is DirectoryListing.Failed -> Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "读不出 ${current.name.ifBlank { current.absolutePath }}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        result.message,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { retry++ }) { Text("重试") }
                }
                is DirectoryListing.Loaded -> if (result.entries.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            "空文件夹",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        items(result.entries) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    // v0.8.5: a tapped file opens *here*. Calling the
                                    // caller's `onOpenFile` hook navigated to
                                    // `Routes.FILE_PREVIEW`, which is a `dialog()`
                                    // destination — i.e. a second OS window that
                                    // flashed blank and stole focus.
                                    if (item.isDirectory) {
                                        current = item.file
                                    } else {
                                        preview = item
                                    }
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (item.isDirectory) Icons.Outlined.Folder else Icons.AutoMirrored.Filled.InsertDriveFile,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.name,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (!item.isDirectory) {
                                Text(
                                    item.formattedSize,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                            HorizontalDivider()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FilePreviewPane(item: FileItem, onClose: () -> Unit, modifier: Modifier) {
    val appContext = LocalContext.current.applicationContext
    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { openWithSystem(item.file) }) {
                Icon(Icons.AutoMirrored.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
            }
            TextButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = "关闭预览", modifier = Modifier.size(14.dp))
            }
        }
        HorizontalDivider()
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            when {
                item.isImageFile -> ImagePreview(item)
                item.isHtmlFile -> {
                    // HTML is a page: show it in the embedded Chromium, same as
                    // the browser tab (one page at a time, owned by this pane).
                    val url = remember(item.file.absolutePath) { item.file.toURI().toString() }
                    val holder = remember(url) { WebViewHolder(appContext, url) }
                    DisposableEffect(holder) { onDispose { runCatching { holder.destroy() } } }
                    WebPreviewDockContent(holder = holder, fallbackTitle = item.name, onClose = onClose)
                }
                item.isTextFile -> TextPreview(item)
                else -> Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        item.file.absolutePath,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(12.dp))
                    TextButton(onClick = { openWithSystem(item.file) }) { Text("用系统程序打开") }
                }
            }
        }
    }
}

/**
 * What the 文件 tab is looking at, kept out of the composition: the tab unmounts
 * whenever another dock tab is selected, and a remembered value would send the
 * user back to the root folder each time.
 */
private object FilesTabState {
    var current: File = AppPaths.root.toFile()
    var preview: FileItem? = null
    var showHidden: Boolean = false
}

/** Rows listed per folder: bounded *before* any child is stat-ed. */
private const val MAX_ENTRIES = 2_000

/** What the 文件 tab's list job produced, so loading and failure are visible. */
private sealed interface DirectoryListing {
    data object Loading : DirectoryListing
    data class Loaded(val entries: List<FileItem>) : DirectoryListing
    data class Failed(val message: String) : DirectoryListing
}

/** Directory listing as [FileItem]s, folders first, case-insensitive by name. */
private fun listDirectory(dir: File, showHidden: Boolean): List<FileItem> {
    val children = runCatching { dir.listFiles()?.toList() ?: emptyList() }.getOrDefault(emptyList())
    return children
        .asSequence()
        .filter { showHidden || !it.name.startsWith(".") }
        .take(MAX_ENTRIES)
        .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        .map { child ->
            FileItem(
                file = child,
                name = child.name,
                isDirectory = child.isDirectory,
                isSymlink = runCatching { Files.isSymbolicLink(child.toPath()) }.getOrDefault(false),
                size = if (child.isDirectory) 0L else runCatching { child.length() }.getOrDefault(0L),
                modifiedMs = runCatching { child.lastModified() }.getOrDefault(0L),
            )
        }
        .toList()
}

private fun openWithSystem(file: File) {
    runCatching {
        if (!java.awt.Desktop.isDesktopSupported()) return@runCatching
        val desktop = java.awt.Desktop.getDesktop()
        if (file.isDirectory) desktop.open(file) else desktop.open(file)
    }
}
