package com.openminis.app.ui.sandbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Desktop stand-ins for the PRoot/sandbox screens in
 * `com.openminis.app.ui.sandbox`.
 *
 * The Windows build has no PRoot kernel, no rootfs image and no container
 * DNS resolver, so these screens state that the feature is Android-only
 * instead of pretending to manage a container. The call sites in
 * AppNavigation (rootfs management, container DNS, mirror catalog,
 * container file browser/preview) keep their signatures so the navigation
 * graph is unchanged.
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

@Composable
private fun UnavailablePanel(
    title: String,
    body: String,
    onBack: () -> Unit,
    extra: (@Composable () -> Unit)? = null,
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
        if (extra != null) {
            Spacer(Modifier.height(16.dp))
            extra()
        }
        Spacer(Modifier.height(20.dp))
        OutlinedButton(onClick = onBack) { Text("Back") }
    }
}

/** PRoot rootfs management — Android only. */
@Composable
fun RootfsManagementScreen(
    onBack: () -> Unit,
    onBrowseFiles: () -> Unit = {},
    onMirrorCategoryClick: (MirrorCatalog.Category) -> Unit = {},
) {
    UnavailablePanel(
        title = "Linux rootfs",
        body = "The sandboxed Linux rootfs is an Android-only feature. " +
            "On Windows, shell commands run in the host environment " +
            "(Git Bash / WSL) configured under Settings \u2192 Shell.",
        onBack = onBack,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onBrowseFiles) { Text("Browse files") }
            Spacer(Modifier.weight(1f))
        }
    }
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
            "Use Settings \u2192 Network on Windows.",
        onBack = onBack,
    )
}

/**
 * Sandbox file browser. The desktop shell shares the host filesystem, so
 * there is nothing rootfs-relative to browse here — point the user at the
 * mounted folders instead.
 */
@Composable
fun FileBrowserScreen(
    viewModel: FileBrowserViewModel,
    onBack: () -> Unit,
    onPreviewFile: (FileItem) -> Unit = {},
) {
    UnavailablePanel(
        title = "Files",
        body = "The container file browser reads the Android PRoot rootfs. " +
            "On Windows use Shared Folders / mounted folders to reach files.",
        onBack = onBack,
    )
}

/** File preview inside the sandbox — same reasoning as [FileBrowserScreen]. */
@Composable
fun FilePreviewScreen(
    item: FileItem,
    sessionId: String? = null,
    onBack: () -> Unit,
) {
    UnavailablePanel(
        title = item.name,
        body = "Previewing sandbox files is not available on Windows builds.",
        onBack = onBack,
    )
}
