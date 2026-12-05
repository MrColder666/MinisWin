package com.openminis.app.sandbox

import android.content.Context
import com.openminis.app.data.MountedFoldersStore
import java.io.File

/**
 * Path resolution for the sandbox, without PRoot.
 *
 * Upstream keeps a PRoot kernel plus a Linux path → host path bind table so the
 * Alpine guest's `/var/minis/...` reaches the app's own directories. Windows has
 * no PRoot and no guest: commands run in the host's POSIX shell
 * ([ExecutionCoordinator]) with `%LOCALAPPDATA%\Minis` as their working root,
 * and the tools resolve the same Linux-looking paths straight onto that tree.
 *
 * So this object is the whole "kernel": a mount table with the same keys, and
 * the four resolvers the UI and tools call. [isBooted] only reports that the
 * global mounts are registered — there is no process to boot, and pretending
 * otherwise would be dishonest.
 */
object PRootKernel {

    private const val TAG = "PRootKernel"

    /** True once [registerGlobalBindMounts] has run; there is nothing else to boot. */
    var isBooted: Boolean = false
        private set

    /**
     * Linux path → host path. Only GLOBAL directories belong here
     * (`memory`, `skills`, `shared`, `mcp-servers`, external mounts): a
     * per-session path in this process-wide table would be whichever session
     * wrote last.
     */
    val bindMounts: MutableMap<String, String> = linkedMapOf()

    /** Subdirs that live under `minis-sessions/<sessionId>/` rather than the shared pool. */
    val perSessionSubdirs: Set<String> = SessionMounts.SESSION_SUBDIRS.toSet()

    /** User-mounted external folders (Settings > Shared Folders). Optional. */
    @Volatile
    var mountedFoldersStore: MountedFoldersStore? = null

    /**
     * Host directory that plays the role of the guest `/var/minis`. On Windows
     * that is `%LOCALAPPDATA%\Minis` itself — the same folder AppPaths and the
     * shell use, so a path the shell wrote resolves here without translation.
     */
    private fun root(): File = Context.root().toFile()

    /** Marks the sandbox ready and registers the global mounts. Safe to repeat. */
    fun boot(context: Context) {
        registerGlobalBindMounts(context)
        isBooted = true
    }

    /** Linux subdirectory name of a `/var/minis/<sub>/...` path, or null. */
    private fun subdirOf(linuxPath: String): String? {
        if (!linuxPath.startsWith("/var/minis/")) return null
        val rest = linuxPath.removePrefix("/var/minis/")
        val sub = rest.substringBefore('/')
        return sub.ifEmpty { null }
    }

    /** True for `/var/minis/<attachments|offloads|workspace|browser>` and below. */
    fun isPerSessionPath(linuxPath: String): Boolean {
        val sub = subdirOf(linuxPath) ?: return false
        return sub in perSessionSubdirs
    }

    /**
     * Register the shared Minis directories so tools resolve
     * `/var/minis/{memory,skills,shared,mcp-servers}/...` without a shell
     * having run. Safe to call repeatedly.
     */
    fun registerGlobalBindMounts(context: Context) {
        val base = context.filesDir
        for (sub in SessionMounts.GLOBAL_SUBDIRS) {
            val dir = File(base, sub)
            SessionMounts.ensureDir(dir)
            bindMounts["/var/minis/$sub"] = dir.absolutePath
        }
    }

    /** Adds a global mount. Per-session paths are refused (see the class comment). */
    fun addBindMount(linuxPath: String, hostPath: String) {
        if (isPerSessionPath(linuxPath)) {
            android.util.Log.e(TAG, "refusing per-session bind mount in the global table: $linuxPath -> $hostPath")
            return
        }
        bindMounts[linuxPath] = hostPath
    }

    fun removeBindMount(linuxPath: String) {
        bindMounts.remove(linuxPath)
    }

    fun clearBindMounts() {
        bindMounts.clear()
    }

    /**
     * True when [linuxPath] points into a user-mounted folder whose effective
     * writability is off, so file_write / file_edit can refuse before touching
     * disk. Read-only folder mounts are a real feature on Windows too (the user
     * can mount a folder read-only), so the check is not a stub.
     */
    fun isLinuxPathUnderReadOnlyMount(linuxPath: String): Boolean {
        val prefix = "/var/minis/mounts/"
        if (!linuxPath.startsWith(prefix)) return false
        val store = mountedFoldersStore ?: return false
        val name = linuxPath.removePrefix(prefix).substringBefore('/')
        if (name.isEmpty()) return false
        val entry = store.entries.value.firstOrNull { it.name == name } ?: return false
        return !entry.effectiveWritable
    }

    /**
     * Mount roots for the `@`-mention index, so `@<mountName>/...` resolves in
     * the composer. Only folders that resolved to a real host directory are
     * listed — an unusable mount must not offer suggestions that cannot open.
     */
    fun mountEntriesForIndex(context: Context): List<com.openminis.app.data.FileMentionIndex.MountEntry> {
        val store = mountedFoldersStore ?: return emptyList()
        return store.entries.value.mapNotNull { entry ->
            val host = entry.resolvedHostPath ?: return@mapNotNull null
            com.openminis.app.data.FileMentionIndex.MountEntry(name = entry.name, root = File(host))
        }
    }

    /**
     * Resolve a Linux path against the mount table, longest prefix first.
     *
     * Anything under `/var/minis/` that no mount covers resolves onto the app
     * root directly (`/var/minis/workspace/x` → `%LOCALAPPDATA%\Minis\workspace\x`),
     * which is where the shell writes. Any other absolute path has no host
     * equivalent here (upstream would have found it inside the Alpine rootfs),
     * so it answers null rather than inventing a location.
     */
    fun resolveHostPath(linuxPath: String): File? {
        val sorted = bindMounts.keys.sortedByDescending { it.length }
        for (mountPoint in sorted) {
            if (linuxPath == mountPoint || linuxPath.startsWith("$mountPoint/")) {
                val hostBase = bindMounts[mountPoint] ?: continue
                val relative = linuxPath.removePrefix(mountPoint).removePrefix("/")
                return if (relative.isEmpty()) File(hostBase) else File(hostBase, relative)
            }
        }
        if (linuxPath == "/var/minis" || linuxPath.startsWith("/var/minis/")) {
            return File(root(), linuxPath.removePrefix("/var/minis").trimStart('/'))
        }
        return null
    }

    /**
     * Resolve a `/var/minis/...` path against ONE session's directory.
     *
     * Session-scoped subdirs answer `minis-sessions/<sessionId>/<sub>` — the
     * caller knows which chat it is reading for, so it gets that chat's files
     * and never a sibling's. Shared subdirs and everything outside
     * `/var/minis/` fall back to [resolveHostPath].
     */
    fun resolveSessionHostPath(sessionId: String, linuxPath: String, context: Context): File? {
        if (!linuxPath.startsWith("/var/minis/")) return resolveHostPath(linuxPath)
        val rest = linuxPath.removePrefix("/var/minis/")
        val slash = rest.indexOf('/')
        val subdir = if (slash < 0) rest else rest.substring(0, slash)
        if (subdir !in perSessionSubdirs) return resolveHostPath(linuxPath)
        val sessionBase = SessionMounts.sessionDir(context.filesDir, sessionId, subdir)
        // A chat's private directory only exists once something created it. The
        // desktop shell works in the shared workspace (%LOCALAPPDATA%\Minis\workspace),
        // so a file the agent just wrote lives there; resolving it into a
        // never-created session directory would report a file the shell clearly
        // has as missing. Answer the shared path in that case.
        if (!sessionBase.isDirectory) return resolveHostPath(linuxPath)
        val tail = if (slash < 0) "" else rest.substring(slash + 1)
        return if (tail.isEmpty()) sessionBase else File(sessionBase, tail)
    }
}
