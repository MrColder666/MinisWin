package com.openminis.desktop.dock

import com.openminis.app.logging.AppLogger
import com.openminis.app.ui.preview.WebViewHolder
import com.openminis.desktop.platform.AppPaths
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The 文件 tab's own HTML-preview owner (audit B item 10).
 *
 * The tab used to create the holder in a `remember(url) { WebViewHolder(...) }`
 * with a `DisposableEffect` that called `destroy()` on dispose. Selecting 终端 or
 * 浏览器 remounts the tab body, so *every tab switch* destroyed the embedded
 * Chromium browser and re-created + re-loaded the page on the way back — a
 * flicker, a lost scroll position and a page reload for something as harmless as
 * glancing at the console.
 *
 * Ownership now lives here, outside the composition, exactly the way the chat's
 * holder is owned by `ChatScreen`:
 *
 *  - [acquire] returns the holder for a path, creating it once;
 *  - the composable calls [detach] on dispose — the browser stays alive, the AWT
 *    component is only unparented (that is what `WebViewHolder.detach` is for);
 *  - [release] destroys it, and is called when a *different* file is previewed,
 *    when the dock closes and when the app shuts down. One preview at a time.
 *
 * The tab is a single-preview surface (a second file replaces the first), so one
 * cached holder is enough — but the cache is keyed by path so re-opening the same
 * file after `close`+re-open does not resurrect a destroyed browser.
 */
object FilesPreviewHolders {

    private const val TAG = "FilesPreview"

    /** One live holder per absolute path, so a re-mount reuses the browser. */
    private val holders = ConcurrentHashMap<String, WebViewHolder>()

    /** The path currently previewed (at most one). */
    @Volatile
    private var activePath: String? = null

    /** The holder for [file], created on first use. */
    fun acquire(file: File): WebViewHolder {
        val path = file.absolutePath
        val url = file.toURI().toString()
        activePath = path
        return holders.computeIfAbsent(path) {
            AppLogger.info(TAG, "creating a preview browser for $path")
            WebViewHolder(com.openminis.desktop.platform.AppContext, url)
        }
    }

    /**
     * The preview surface went away (tab switch, dock collapsed, file closed).
     * Unparents the component and keeps the page — see the class comment.
     */
    fun detach(file: File?) {
        val path = file?.absolutePath ?: activePath ?: return
        holders[path]?.let { holder ->
            runCatching { holder.detach() }
                .onFailure { AppLogger.warning(TAG, "detach failed for $path: ${it.message}") }
        }
    }

    /** Destroys the holder for [file] (or the active one) and forgets it. */
    fun release(file: File? = null) {
        val paths = if (file != null) listOf(file.absolutePath) else holders.keys.toList()
        for (path in paths) {
            val holder = holders.remove(path) ?: continue
            runCatching { holder.destroy() }
                .onFailure { AppLogger.warning(TAG, "destroy failed for $path: ${it.message}") }
            if (activePath == path) activePath = null
        }
    }

    /** Destroys everything — used by the dock's close and by `Shutdown`. */
    fun releaseAll() {
        release(null)
    }

    /**
     * True when [file] is the file this owner currently holds a browser for.
     * The tab uses it to decide whether a mount is a re-attach (reuse) or a new
     * preview (release the old one first).
     */
    fun isActive(file: File): Boolean = activePath == file.absolutePath
}

/**
 * Where the 文件 tab starts browsing.
 *
 * Audit B item 11: `FilesTarget.sessionId` was carried from the route
 * (`Routes.FILE_PREVIEW(sessionId)`, the sandbox browser) and then **ignored** —
 * "browse this chat's files" opened the global roots, which on the desktop means
 * every other conversation's workspace mixed in with this one's.
 *
 * Android keeps a conversation's files under
 * `<filesDir>/minis-sessions/<sessionId>/{workspace,attachments,offloads,browser}`
 * (see `com.openminis.app.data.session.SessionStorage`), and the desktop port
 * mirrors that layout under `%LOCALAPPDATA%\Minis\files\minis-sessions\…`. With a
 * session id the roots are those four directories; without one they stay the
 * app-wide folders. A session that has no directory yet still gets its own (empty)
 * root so the tab can say "this conversation has no files yet" instead of
 * silently showing somebody else's.
 */
fun filesRoots(sessionId: String?): List<Pair<String, File>> {
    val global = listOf(
        "workspace" to AppPaths.workspace,
        "attachments" to AppPaths.attachments,
        "shared" to AppPaths.shared,
        "offloads" to AppPaths.offloads,
        "browser" to AppPaths.browser,
        "skills" to AppPaths.skills,
        "memory" to AppPaths.memory,
        "downloads" to AppPaths.downloads,
    )
    val id = sessionId?.trim().orEmpty()
    if (id.isEmpty()) return global.map { it.first to it.second.toFile() }

    val sessionRoot = sessionDir(id)
    val scoped = listOf("workspace", "attachments", "offloads", "browser")
    val roots = scoped.map { name -> "$name（本会话）" to File(sessionRoot, name) }
    // `shared` is app-wide by contract (it exists precisely to be shared between
    // sessions), so it stays reachable from a session-scoped view.
    return roots + ("shared" to AppPaths.shared.toFile())
}

/** `<filesDir>/minis-sessions/<id>`, matching upstream's SessionStorage layout. */
fun sessionDir(sessionId: String): File =
    File(File(AppPaths.root.toFile(), "files"), "minis-sessions/$sessionId")
