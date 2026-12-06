package com.openminis.app.ui.sandbox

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.openminis.desktop.dock.DockController
import com.openminis.desktop.dock.DockOpenedNotice
import com.openminis.desktop.dock.DockTab
import kotlinx.coroutines.delay
import java.io.File

/**
 * Desktop stand-ins for the PRoot/sandbox screens in
 * `com.openminis.app.ui.sandbox`.
 *
 * Two rules govern this file since v0.7.0 (decision #2 of
 * `docs/DESKTOP-SHELL.md`):
 *
 *  1. **No Rootfs entry.** The Windows build has no PRoot kernel, no rootfs image
 *     and no container DNS resolver, so [RootfsManagementScreen] is nothing but
 *     the "Android-only" notice: no "Browse files" button, no mirror chooser, no
 *     link into the container. The route itself survives because
 *     `AppNavigation` (compiled verbatim) still registers it — a deep link or an
 *     upstream row lands on the notice and nothing else.
 *  2. **File browsing is the dock's 文件 tab.** [FileBrowserScreen] and
 *     [FilePreviewScreen] used to be a full screen and a dialog destination; they
 *     now point the dock at the requested directory/file and pop themselves,
 *     leaving only a compact notice if the pop cannot happen.
 */

/** One mirror category shown on the rootfs screen (upstream `MirrorCatalog`). */
object MirrorCatalog {

    data class Category(
        val key: String,
        val title: String,
        val description: String = "",
    )

    val categories: List<Category> = listOf(
        Category("alpine", "Alpine", "Minimal Linux userland"),
        Category("ubuntu", "Ubuntu", "Full-size userland"),
        Category("debian", "Debian", "Wide package selection"),
        Category("arch", "Arch", "Rolling release"),
        Category("kali", "Kali", "Security tooling"),
        Category("void", "Void", "musl/glibc choice"),
    )

    fun categoryFromKey(key: String): Category? = categories.firstOrNull { it.key == key }
}

/**
 * The pre-dock "Android only" panel: title, explanation, Back. No action button —
 * a Rootfs screen on Windows must not offer a way into a container that is not
 * there.
 */
@Composable
private fun UnavailablePanel(
    title: String,
    body: String,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(10.dp))
        Text(
            body,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onBack) { Text("Back") }
    }
}

/**
 * PRoot rootfs management — Android only, and on the desktop it is *only* the
 * notice. `onBrowseFiles` / `onMirrorCategoryClick` are kept because
 * `AppNavigation` passes them; neither is offered as a button, so the desktop
 * shell exposes no Rootfs entry anywhere.
 */
@Composable
fun RootfsManagementScreen(
    onBack: () -> Unit,
    onBrowseFiles: () -> Unit = {},
    onMirrorCategoryClick: (MirrorCatalog.Category) -> Unit = {},
) {
    UnavailablePanel(
        title = "Linux rootfs",
        body = "The sandboxed Linux rootfs is an Android-only feature. On Windows, shell commands " +
            "run in the host environment (PowerShell / Git Bash / WSL) configured under " +
            "Settings → Shell. Files live in %LOCALAPPDATA%\\Minis — use the 文件 dock on the right.",
        onBack = onBack,
    )
}

/** Mirror selection detail — Android only. */
@Composable
fun MirrorCategoryDetailScreen(
    category: MirrorCatalog.Category,
    onBack: () -> Unit,
) {
    UnavailablePanel(
        title = category.title,
        body = "${category.description}\n\nMirror downloads are not available on Windows builds.",
        onBack = onBack,
    )
}

/** Container DNS (PRoot resolver) — Android only. */
@Composable
fun ContainerDnsScreen(onBack: () -> Unit) {
    UnavailablePanel(
        title = "Container DNS",
        body = "Container DNS overrides only apply to the Android PRoot sandbox. " +
            "Use Settings → Network on Windows.",
        onBack = onBack,
    )
}

/**
 * The sandbox file browser, docked.
 *
 * `AppNavigation` still passes the [FileBrowserViewModel] it built (rooted at the
 * PRoot rootfs on Android, at the host tree here); the desktop reads its current
 * directory, points the dock's 文件 tab at it and pops. Tapping a file inside the
 * dock calls back into [onPreviewFile], so upstream's own preview route is what
 * re-enters the dock — the contract is unchanged, only the surface is.
 */
@Composable
fun FileBrowserScreen(
    viewModel: FileBrowserViewModel,
    onBack: () -> Unit,
    onPreviewFile: (FileItem) -> Unit = {},
) {
    LaunchedEffect(viewModel) {
        val startDir = runCatching { viewModel.uiState.value.currentPath }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?.let { File(it) }
            ?.takeIf { it.isDirectory }
        DockController.openFiles(directory = startDir, onOpenFile = onPreviewFile)
        delay(80)
        runCatching { onBack() }
    }
    DockOpenedNotice(
        tab = DockTab.FILES,
        title = "文件浏览在右侧面板",
        detail = "%LOCALAPPDATA%\\Minis 下的 workspace / attachments / shared / offloads / browser / skills / memory 都能在这里浏览。",
        onBack = onBack,
    )
}

/**
 * File preview inside the sandbox — the 文件 tab's preview pane instead of a
 * dialog destination (`Routes.FILE_PREVIEW` is a `dialog()` route upstream).
 */
@Composable
fun FilePreviewScreen(
    item: FileItem,
    sessionId: String? = null,
    onBack: () -> Unit,
) {
    // `Routes.FILE_PREVIEW` is a `dialog()` destination upstream: on the desktop
    // that is a real second window, and the file itself belongs in the dock.
    // The dock is opened first; the dialog then pops itself.
    //
    // v0.8.5: this used to render *nothing*, so the window that Compose opened
    // showed an empty frame that flashed, stole focus and could stay stuck. The
    // notice below is what the window draws for the frame or two before the pop —
    // and permanently when the route is reached by a deep link and cannot pop.
    LaunchedEffect(item) {
        DockController.openFiles(
            directory = item.file.parentFile,
            file = item,
            sessionId = sessionId,
        )
        delay(40)
        runCatching { onBack() }
    }
    DockOpenedNotice(
        tab = DockTab.FILES,
        title = item.name,
        detail = "文件预览在右侧面板的 文件 标签里：${item.file.absolutePath}",
        onBack = onBack,
    )
}
