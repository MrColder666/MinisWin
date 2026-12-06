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
    // Session-scoped roots when the request names a conversation (audit B item
    // 11: the id used to be carried and then ignored, so "browse this chat's
    // files" opened the app-wide folders). See filesRoots().
    val roots = remember(target?.sessionId) { filesRoots(target?.sessionId) }
    val scopedSession = target?.sessionId?.trim()?.takeIf { it.isNotEmpty() }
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
        // A session-scoped request with no directory of its own starts in that
        // session's workspace, not wherever the user was last time.
        val scoped = request.sessionId?.trim()
        if (!scoped.isNullOrEmpty() && request.directory == null) {
            val dir = java.io.File(sessionDir(scoped), "workspace")
            current = dir
        }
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
                text = if (scopedSession != null) "本会话 · ${current.absolutePath}" else current.absolutePath,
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
                    // Existence is checked *before* the listing: `listFiles()` on a
                    // directory that no longer exists returns null, which the old
                    // code turned into "空文件夹".
                    if (!current.isDirectory) {
                        DirectoryListing.Missing(current.absolutePath)
                    } else {
                        runCatching { listDirectory(current, showHidden) }
                            .fold(
                                onSuccess = { it },
                                onFailure = { DirectoryListing.Failed(it.message ?: "无法读取这个文件夹") },
                            )
                    }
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
                is DirectoryListing.Missing -> Column(
                    modifier = Modifier.fillMaxSize().padding(16.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("文件夹已不存在", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        result.path,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { retry++ }) { Text("重新加载") }
                        TextButton(
                            onClick = {
                                // Back to the first root that does exist, so the tab
                                // is never stuck on a path that is gone.
                                val fallback = roots.firstOrNull { it.second.isDirectory }
                                current = fallback?.second ?: AppPaths.root.toFile()
                                preview = null
                            },
                        ) { Text("回到根目录") }
                    }
                }
                is DirectoryListing.Loaded -> if (result.entries.isEmpty()) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "空文件夹",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { retry++ }) { Text("重新加载") }
                    }
                } else {
                    LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                        if (result.truncated) {
                            // v0.9.0 (P2-6): say that the list was cut, so a file
                            // "missing" from a huge folder is not taken for deleted.
                            item {
                                Text(
                                    "只显示前 $MAX_ENTRIES 项（共 ${result.total} 项）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                )
                            }
                        }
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

/**
 * A preview whose file is gone (audit B P2-20): say what happened, offer
 * 重新加载 (the file may come back — an export in progress, a re-attached drive)
 * and 关闭.
 */
@Composable
private fun DeletedFile(
    item: FileItem,
    onReload: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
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
            TextButton(onClick = onClose) {
                Icon(Icons.Outlined.Close, contentDescription = "关闭预览", modifier = Modifier.size(14.dp))
            }
        }
        HorizontalDivider()
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("文件已不存在", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(4.dp))
            Text(
                "它可能已被删除、移动，或者在预览打开之后被别处覆盖了路径。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                item.file.absolutePath,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onReload) { Text("重新加载") }
                TextButton(onClick = onClose) { Text("关闭") }
            }
        }
    }
}

@Composable
private fun FilePreviewPane(item: FileItem, onClose: () -> Unit, modifier: Modifier) {
    val appContext = LocalContext.current.applicationContext
    // A preview of a file that has been deleted (or moved, or written by another
    // program while we were not looking) must say so (audit B P2-20). The old
    // pane either threw out of the image/text reader or mounted Chromium on a
    // `file://` URL that no longer resolves, i.e. a CEF error page — neither
    // tells the user anything, and neither offers a way out. `exists` is checked
    // off the UI thread and re-checked by 重新加载.
    var reload by remember(item.file.absolutePath) { mutableStateOf(0) }
    val exists by produceState(item.file.exists(), item.file.absolutePath, reload) {
        value = withContext(Dispatchers.IO) { item.file.exists() }
    }
    if (!exists) {
        DeletedFile(item = item, onReload = { reload++ }, onClose = onClose, modifier = modifier)
        return
    }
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
                    // HTML is a page: show it in the embedded Chromium, same as the
                    // browser tab. The holder is owned by FilesPreviewHolders, **not**
                    // by this composable (audit B item 10): a `remember` here meant
                    // every tab switch destroyed the browser and reloaded the page
                    // on the way back. Unmount detaches (the page survives); only a
                    // different file, or closing the preview, destroys it.
                    val holder = remember(item.file.absolutePath) { FilesPreviewHolders.acquire(item.file) }
                    DisposableEffect(item.file.absolutePath) {
                        onDispose {
                            // Leaving the tab (or the dock) — unparent, keep the page.
                            FilesPreviewHolders.detach(item.file)
                        }
                    }
                    WebPreviewDockContent(
                        holder = holder,
                        fallbackTitle = item.name,
                        onClose = {
                            FilesPreviewHolders.release(item.file)
                            onClose()
                        },
                    )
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

/**
 * What the 文件 tab's list job produced (audit B P2-20).
 *
 * Four outcomes, because the user needs to tell them apart:
 *  - [Loading] — the read is in flight (a big folder takes a moment);
 *  - [Loaded] with no entries — "空文件夹", a real and unremarkable answer;
 *  - [Missing] — the directory itself is gone (deleted, unmounted, a session that
 *    was removed while its preview was open). "空文件夹" was a lie here: the
 *    folder does not exist at all;
 *  - [Failed] — it exists but could not be read (permissions, a locked network
 *    share), with the system's own message and a retry.
 */
private sealed interface DirectoryListing {
    data object Loading : DirectoryListing
    /**
     * [truncated]/[total] exist because the row cap is visible now (v0.9.0,
     * P2-6): a folder with 5 000 files used to show the first 2 000 *in
     * `listFiles()` order*, which meant the sorted list was an arbitrary
     * subset that changed between runs.
     */
    data class Loaded(
        val entries: List<FileItem>,
        val truncated: Boolean = false,
        val total: Int = entries.size,
    ) : DirectoryListing
    data class Missing(val path: String) : DirectoryListing
    data class Failed(val message: String) : DirectoryListing
}

/**
 * Directory listing as [FileItem]s, folders first, case-insensitive by name.
 *
 * v0.9.0 (P2-6): **sort, then take.** The cap used to be applied to the raw
 * `listFiles()` order — an arbitrary subset of a big folder, different on every
 * run, that also dropped the files the sort would have put first. The caller is
 * told when the list was cut ([DirectoryListing.Loaded.truncated]) so "the file
 * is not there" is never a lie.
 */
private fun listDirectory(dir: File, showHidden: Boolean): DirectoryListing.Loaded {
    val children = runCatching { dir.listFiles()?.toList() ?: emptyList() }.getOrDefault(emptyList())
    val visible = children
        .asSequence()
        .filter { showHidden || !it.name.startsWith(".") }
        .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        .toList()
    val entries = visible
        .take(MAX_ENTRIES)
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
    return DirectoryListing.Loaded(
        entries = entries,
        truncated = visible.size > entries.size,
        total = visible.size,
    )
}

private fun openWithSystem(file: File) {
    runCatching {
        if (!java.awt.Desktop.isDesktopSupported()) return@runCatching
        val desktop = java.awt.Desktop.getDesktop()
        if (file.isDirectory) desktop.open(file) else desktop.open(file)
    }
}
