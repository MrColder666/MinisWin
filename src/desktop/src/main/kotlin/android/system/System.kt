package android.system

/**
 * `android.system.Os` / `OsConstants`: the handful of libc queries upstream uses for
 * CPU timing (`sysconf(_SC_CLK_TCK)`). A JVM has no libc handle, so the clock tick is
 * the value Linux uses (100) and unsupported calls return -1 — which is what the
 * ported `SystemResourceMonitor` already handles when the sysconf call fails.
 */
object OsConstants {
    const val _SC_CLK_TCK = 2
    const val _SC_PAGESIZE = 39
    const val _SC_NPROCESSORS_CONF = 83
    const val _SC_NPROCESSORS_ONLN = 84
    const val _SC_PHYS_PAGES = 85

    const val O_RDONLY = 0
    const val O_WRONLY = 1
    const val O_RDWR = 2
    const val O_CREAT = 64
    const val O_TRUNC = 512
    const val O_APPEND = 1024
    const val S_IRUSR = 256
    const val S_IWUSR = 128
    const val S_IXUSR = 64
    const val ENOENT = 2
    const val EACCES = 13
    const val EINTR = 4
    const val SIGKILL = 9
    const val SIGTERM = 15
}

object Os {
    @JvmStatic
    fun sysconf(name: Int): Long = when (name) {
        OsConstants._SC_CLK_TCK -> 100L
        OsConstants._SC_PAGESIZE -> 4096L
        OsConstants._SC_NPROCESSORS_CONF, OsConstants._SC_NPROCESSORS_ONLN ->
            Runtime.getRuntime().availableProcessors().toLong()
        OsConstants._SC_PHYS_PAGES -> Runtime.getRuntime().maxMemory() / 4096L
        else -> -1L
    }

    @JvmStatic
    fun getpid(): Int = android.os.Process.myPid()

    @JvmStatic
    fun getuid(): Int = 10000

    @JvmStatic
    fun gettid(): Int = android.os.Process.myTid()

    @JvmStatic
    fun kill(pid: Int, signal: Int) {}

    @JvmStatic
    fun strerror(errno: Int): String = "errno $errno"

    @JvmStatic
    fun getenv(name: String): String? = System.getenv(name)

    @JvmStatic
    fun setenv(name: String, value: String, overwrite: Boolean) {}

    @JvmStatic
    fun unsetenv(name: String) {}

    /** `Os.stat`: file existence plus size, as the ported cleanup code expects. */
    fun stat(path: String): StructStat? {
        val file = java.io.File(path)
        if (!file.exists()) return null
        return StructStat().apply {
            st_size = file.length()
            st_mode = if (file.isDirectory) 0x4000 else 0x8000
            st_mtime = file.lastModified() / 1000
        }
    }

    fun readlink(path: String): String? =
        runCatching { java.nio.file.Files.readSymbolicLink(java.nio.file.Paths.get(path)).toString() }.getOrNull()

    class StructStat {
        var st_size: Long = 0
        var st_mode: Int = 0
        var st_mtime: Long = 0
        var st_dev: Long = 0
        var st_ino: Long = 0
    }
}
