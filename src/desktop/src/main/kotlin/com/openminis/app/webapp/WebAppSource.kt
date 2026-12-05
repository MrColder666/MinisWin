package com.openminis.app.webapp

import java.io.File

/**
 * Desktop replacement for upstream `webapp/WebAppPathResolver` + `WebAppSource`,
 * the pair that lets a local HTML file become a pinned "app" shortcut.
 *
 * Windows has no home screen to pin to, so [AddToHomeSheet] explains that and
 * dismisses; the source model and the scope inference are kept because
 * `ChatScreen` and `FileBrowserScreen` build them before offering the action.
 */
sealed class WebAppSource {
    abstract val fileName: String

    /** Chat attachment → would be copied into the session's attachments dir. */
    data class ChatAttachment(
        val uri: android.net.Uri,
        override val fileName: String,
        val sessionId: String,
        val sessionTitle: String?,
    ) : WebAppSource()

    /**
     * FileBrowser row → host file already on disk, linked in place.
     * [linuxPath] is the absolute `/var/minis/...` path the shortcut persists;
     * [pathScope] is `shared` or `mount`; [scopeContext] is null for shared, the
     * mount name for mount.
     */
    data class HostFile(
        val file: File,
        override val fileName: String,
        val pathScope: String,
        val scopeContext: String?,
        val linuxPath: String,
    ) : WebAppSource()
}

/**
 * Maps a host file back onto the `/var/minis` tree it came from.
 *
 * Upstream walks `PRootKernel.bindMounts` (the guest's mount table). The desktop
 * has no PRoot, so the same question is answered against
 * [com.openminis.desktop.platform.AppPaths]: `shared/` and `mounts/<name>/` are
 * the only scopes a web app may live in, matching upstream's rules.
 */
object WebAppPathResolver {

    const val SCOPE_SHARED = "shared"
    const val SCOPE_MOUNT = "mount"

    /**
     * @return `(pathScope, scopeContext, linuxPath)`, or null when [hostFile] is
     * outside the shared folder and the external mounts (memory/skills/sessions
     * have no web-app support, exactly as upstream).
     */
    fun inferScope(hostFile: File): Triple<String, String?, String>? {
        val hostAbs = hostFile.absolutePath.replace('\\', '/')
        val root = com.openminis.desktop.platform.AppPaths.root.toAbsolutePath().toString().replace('\\', '/').trimEnd('/')

        val sharedBase = "$root/shared"
        if (hostAbs == sharedBase || hostAbs.startsWith("$sharedBase/")) {
            val tail = hostAbs.removePrefix(sharedBase).removePrefix("/")
            val linuxPath = if (tail.isEmpty()) "/var/minis/shared" else "/var/minis/shared/$tail"
            return Triple(SCOPE_SHARED, null, linuxPath)
        }

        val mountsBase = "$root/mounts"
        if (hostAbs.startsWith("$mountsBase/")) {
            val rest = hostAbs.removePrefix("$mountsBase/")
            val mountName = rest.substringBefore('/')
            if (mountName.isEmpty()) return null
            val tail = rest.removePrefix(mountName).removePrefix("/")
            val linuxPath = if (tail.isEmpty()) {
                "/var/minis/mounts/$mountName"
            } else {
                "/var/minis/mounts/$mountName/$tail"
            }
            return Triple(SCOPE_MOUNT, mountName, linuxPath)
        }
        return null
    }

    /** Resolve a persisted shortcut back to a readable host file. */
    fun resolveHostFile(linuxPath: String): File? {
        if (!linuxPath.startsWith("/var/minis/")) return null
        val file = com.openminis.desktop.platform.AppPaths.translate(linuxPath).toFile()
        return file.takeIf { it.exists() }
    }
}
