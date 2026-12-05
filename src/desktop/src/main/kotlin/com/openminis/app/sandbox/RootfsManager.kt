package com.openminis.app.sandbox

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

/**
 * The sandbox's root directory — the Windows counterpart of the Alpine rootfs.
 *
 * Upstream downloads an Alpine tarball, unpacks it into `alpine-rootfs` and
 * execs `/bin/sh` inside it through PRoot. None of that exists on Windows:
 * commands run in the host's own POSIX shell (see [ExecutionCoordinator]) and
 * `/var/minis/...` maps onto `%LOCALAPPDATA%\Minis` (see [PRootKernel]).
 *
 * What remains is the directory the file-browser screens treat as `/`:
 * [rootfsDir]. It holds a *view* of the app tree — one directory junction (or
 * symlink) per shared folder, plus the same set under `var/minis/` so the
 * screens that build `File(rootfsDir, "var/minis/<folder>")` land on real
 * files. Nothing is copied and nothing is extracted; the folders themselves
 * stay where the rest of the app expects them.
 *
 * [installIfNeeded] therefore prepares that view rather than "installing" an
 * OS, [refreshDns] has no resolv.conf to rewrite, and [reset] only rebuilds the
 * links — it never deletes the user's files.
 */
class RootfsManager private constructor(private val context: Context) {

    companion object {
        private const val TAG = "RootfsManager"

        /** Directories that make up the sandbox view, in display order. */
        private val VIEW_DIRS = listOf(
            "workspace", "attachments", "offloads", "shared", "memory", "skills", "mcp-servers", "browser",
        )

        @Volatile
        private var instance: RootfsManager? = null

        fun getInstance(context: Context): RootfsManager =
            instance ?: synchronized(this) {
                instance ?: RootfsManager(context.applicationContext).also { instance = it }
            }
    }

    /** What the file browser calls `/`. Never an OS image — see the class comment. */
    val rootfsDir: File = File(context.filesDir, "rootfs")

    private val _installState = MutableStateFlow<RootfsInstallState>(
        if (rootfsDir.isDirectory) RootfsInstallState.Installed else RootfsInstallState.Idle,
    )
    val installState: StateFlow<RootfsInstallState> = _installState.asStateFlow()

    /**
     * True once [rootfsDir] exists. There is no version marker to compare: the
     * Windows build has no userland, so "installed" means "the sandbox tree is
     * present", which is all any caller can act on.
     */
    val isInstalled: Boolean get() = rootfsDir.isDirectory

    /**
     * Prepare the sandbox view. Idempotent; already-installed managers return
     * immediately. There is no Alpine tarball to unpack on Windows — the honest
     * equivalent is creating the view the UI browses.
     */
    suspend fun installIfNeeded() = withContext(Dispatchers.IO) {
        if (isInstalled && viewIsComplete()) {
            _installState.value = RootfsInstallState.Installed
            return@withContext
        }
        _installState.value = RootfsInstallState.Preparing
        try {
            ensureView()
            _installState.value = RootfsInstallState.Installed
        } catch (t: Throwable) {
            _installState.value = RootfsInstallState.Failed(t.message ?: t.javaClass.simpleName)
            throw t
        }
    }

    /**
     * Delete and rebuild the view's links. The linked-to folders are untouched:
     * only the junction/symlink entries inside [rootfsDir] are removed, so this
     * cannot lose a chat, a skill or a memory file. Returns null because there
     * is no user-data backup to hand back (nothing was moved).
     */
    suspend fun reset(keepUserData: Boolean = false): File? = withContext(Dispatchers.IO) {
        _installState.value = RootfsInstallState.Preparing
        try {
            if (rootfsDir.exists()) {
                // Remove links only, never their targets: walk one level at a time.
                for (child in rootfsDir.listFiles().orEmpty()) deleteLink(child)
                val varMinis = File(rootfsDir, "var/minis")
                for (child in varMinis.listFiles().orEmpty()) deleteLink(child)
            }
            ensureView()
            _installState.value = RootfsInstallState.Installed
        } catch (t: Throwable) {
            _installState.value = RootfsInstallState.Failed(t.message ?: t.javaClass.simpleName)
            throw t
        }
        android.util.Log.i(TAG, "sandbox view rebuilt (keepUserData=$keepUserData; no files were deleted)")
        null
    }

    /** Size of the sandbox view in bytes, following the links the way a user expects. */
    suspend fun getRootfsSize(): Long = withContext(Dispatchers.IO) {
        if (!rootfsDir.exists()) return@withContext 0L
        calculateDirSize(rootfsDir, HashSet())
    }

    /**
     * Restoring a rootfs backup is an Android-only operation: the backup is a
     * copy of the Alpine userland's `/root` + `/var/minis`. Windows has neither,
     * so this refuses instead of pretending to have restored anything.
     */
    suspend fun restoreUserData(backupDir: File) {
        throw UnsupportedOperationException(
            "Restoring a rootfs backup needs the Alpine userland, which the Windows build does not have; " +
                "use Settings > Backup & Restore for chat data.",
        )
    }

    /**
     * Upstream rewrites the rootfs's `/etc/resolv.conf` so the guest resolver
     * follows the system (or the Container Network choice).
     *
     * On Windows commands resolve names through the host resolver — there is no
     * file to write and no guest resolver to point anywhere — so this is a
     * deliberate no-op. The Container Network setting is still stored, and
     * `ContainerDns.plan` still reports what it would have applied.
     */
    fun refreshDns() {
        android.util.Log.d(TAG, "refreshDns: no-op on Windows (host resolver; no guest /etc/resolv.conf)")
    }

    // ── the view ────────────────────────────────────────────────────────────

    private fun viewIsComplete(): Boolean =
        VIEW_DIRS.all { File(rootfsDir, it).isDirectory } && File(rootfsDir, "var/minis").isDirectory

    private fun ensureView() {
        rootfsDir.mkdirs()
        val varMinis = File(rootfsDir, "var/minis").also { it.mkdirs() }
        for (name in VIEW_DIRS) {
            val target = File(context.filesDir, name).also { it.mkdirs() }
            link(File(rootfsDir, name), target)
            link(File(varMinis, name), target)
        }
    }

    /**
     * Point [link] at [target]. NTFS junctions need no elevation, so `mklink /J`
     * is the Windows path; elsewhere (and as a fallback) a symbolic link, and if
     * both fail the entry is simply absent — the browser then shows one missing
     * folder instead of a broken tree.
     */
    private fun link(link: File, target: File): Boolean {
        if (link.isDirectory) return true
        link.parentFile?.mkdirs()
        val junction = runCatching {
            ProcessBuilder("cmd", "/c", "mklink", "/J", link.absolutePath, target.absolutePath)
                .redirectErrorStream(true)
                .start()
                .waitFor(5, TimeUnit.SECONDS)
        }.getOrDefault(false)
        if (junction && link.isDirectory) return true
        val symlink = runCatching { Files.createSymbolicLink(link.toPath(), target.toPath()) }.isSuccess
        if (!symlink) android.util.Log.w(TAG, "could not link ${link.name} -> ${target.absolutePath}")
        return symlink && link.isDirectory
    }

    /** Remove a link (or an empty directory); a link's target is never followed. */
    private fun deleteLink(file: File) {
        if (Files.isSymbolicLink(file.toPath())) {
            runCatching { Files.deleteIfExists(file.toPath()) }
            return
        }
        // A junction reports isDirectory()==true but has no children of its own
        // through File.listFiles() when the target is gone; try the plain
        // delete and leave anything with real content alone.
        if (file.listFiles().isNullOrEmpty()) runCatching { Files.deleteIfExists(file.toPath()) }
    }

    private fun calculateDirSize(dir: File, seen: MutableSet<String>): Long {
        // Links can point back into the tree; guard against revisiting a target.
        val key = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
        if (!seen.add(key)) return 0L
        var total = 0L
        val children = dir.listFiles() ?: return 0L
        for (child in children) {
            total += if (child.isDirectory) calculateDirSize(child, seen) else child.length()
        }
        return total
    }
}
