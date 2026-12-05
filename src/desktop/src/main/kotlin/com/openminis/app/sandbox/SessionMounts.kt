package com.openminis.app.sandbox

import android.content.Context
import java.io.File

/**
 * The `/var/minis` layout, in one place.
 *
 * Upstream uses these lists to build PRoot's per-invocation `-b host:linux`
 * bind mounts. Windows has no bind mounts: [PRootKernel] resolves a Linux path
 * straight onto `%LOCALAPPDATA%\Minis` instead. The *names* still matter,
 * because the UI (file browser, delete policy, image fetcher) asks which
 * subdirectories are session-scoped and which are shared.
 */
object SessionMounts {

    /** Subdirs that belong to ONE chat session on Android (see [sessionDir]). */
    val SESSION_SUBDIRS = listOf("attachments", "offloads", "workspace", "browser")

    /** Subdirs shared by every session — one folder per machine. */
    val GLOBAL_SUBDIRS = listOf("memory", "skills", "shared", "mcp-servers")

    /**
     * Host directory backing `/var/minis/<subdir>` for [sessionId].
     *
     * Same relative layout as upstream (`minis-sessions/<id>/<subdir>` under the
     * app's files dir) so a session's files stay separate from the shared pool
     * even though one desktop user owns all of them.
     */
    fun sessionDir(filesDir: File, sessionId: String, subdir: String): File =
        File(filesDir, "minis-sessions/$sessionId/$subdir")

    /** Create [dir] if needed and report whether it is usable. */
    internal fun ensureDir(dir: File): Boolean {
        if (dir.isDirectory) return true
        dir.mkdirs()
        return dir.isDirectory
    }

    /**
     * Linux path → host path for one session: the desktop equivalent of
     * upstream's `build()`. Kept as a plain map (no `-b` argv exists here) so
     * the interactive terminal and the coordinator can share one definition.
     */
    fun forSession(context: Context, sessionId: String?): Map<String, String> {
        val filesDir = context.filesDir
        val out = LinkedHashMap<String, String>()
        if (sessionId != null) {
            for (sub in SESSION_SUBDIRS) {
                val dir = sessionDir(filesDir, sessionId, sub)
                if (ensureDir(dir)) out["/var/minis/$sub"] = dir.absolutePath
            }
        }
        for (sub in GLOBAL_SUBDIRS) {
            val dir = File(filesDir, sub)
            if (ensureDir(dir)) out["/var/minis/$sub"] = dir.absolutePath
        }
        return out
    }
}
