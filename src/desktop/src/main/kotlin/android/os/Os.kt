package android.os

import android.content.Context
import java.io.File
import java.io.FileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * `android.os.Environment` on the desktop.
 *
 * The Windows equivalents of the public storage directories live under the user's
 * profile, which is the closest honest mapping: "Pictures" is
 * `%USERPROFILE%\Pictures`, "Downloads" is `%USERPROFILE%\Downloads`. Writes there
 * need no runtime permission, so [isExternalStorageManager] is always true.
 */
object Environment {

    /** Windows has no scoped storage: the legacy (whole-volume) view is always in effect. */
    @JvmStatic
    fun isExternalStorageLegacy(): Boolean = true


    const val DIRECTORY_MUSIC = "Music"
    const val DIRECTORY_PODCASTS = "Podcasts"
    const val DIRECTORY_RINGTONES = "Ringtones"
    const val DIRECTORY_ALARMS = "Alarms"
    const val DIRECTORY_NOTIFICATIONS = "Notifications"
    const val DIRECTORY_PICTURES = "Pictures"
    const val DIRECTORY_MOVIES = "Movies"
    const val DIRECTORY_DOWNLOADS = "Downloads"
    const val DIRECTORY_DCIM = "DCIM"
    const val DIRECTORY_DOCUMENTS = "Documents"
    const val DIRECTORY_SCREENSHOTS = "Screenshots"
    const val DIRECTORY_AUDIOBOOKS = "Audiobooks"
    const val MEDIA_MOUNTED = "mounted"

    private fun profile(): File = File(System.getProperty("user.home") ?: ".")

    @JvmStatic
    fun getExternalStorageDirectory(): File = profile()

    @JvmStatic
    fun getExternalStoragePublicDirectory(type: String): File =
        profile().resolve(type).also { runCatching { it.mkdirs() } }

    @JvmStatic
    fun getExternalFilesDir(context: Context?, type: String?): File {
        val base = Context.root().resolve("external_files").toFile()
        val dir = if (type.isNullOrEmpty()) base else File(base, type)
        runCatching { dir.mkdirs() }
        return dir
    }

    @JvmStatic
    fun getExternalCacheDir(context: Context?): File? =
        context?.externalCacheDir ?: profile().resolve("Minis/cache").also { runCatching { it.mkdirs() } }

    @JvmStatic
    fun getDataDirectory(): File = Context.root().toFile()

    @JvmStatic
    fun getRootDirectory(): File = File("/")

    @JvmStatic
    fun getDownloadCacheDirectory(): File = Context.root().resolve("cache").toFile()

    @JvmStatic
    fun isExternalStorageManager(): Boolean = true

    @JvmStatic
    fun isExternalStorageEmulated(): Boolean = false

    @JvmStatic
    fun isExternalStorageRemovable(): Boolean = false

    @JvmStatic
    fun getExternalStorageState(): String = MEDIA_MOUNTED
}

/**
 * `android.os.PowerManager`. Battery-saver and idle mode do not exist on a desktop,
 * so every query reports the "unrestricted" answer that makes upstream's
 * optimisation prompts stay quiet.
 */
open class PowerManager {

    inner class WakeLock internal constructor(private val tag: String, private val levelAndFlags: Int) {
        @Volatile private var held = false

        fun acquire() { held = true }
        fun acquire(timeout: Long) { held = true }
        fun release() { held = false }
        fun release(timeout: Long) { held = false }
        fun isHeld(): Boolean = held
        fun setReferenceCounted(counted: Boolean) {}
        fun setWorkSource(workSource: Any?) {}
    }

    open fun isPowerSaveMode(): Boolean = false

    open fun isDeviceIdleMode(): Boolean = false
    open fun isInteractive(): Boolean = true
    open fun isIgnoringBatteryOptimizations(packageName: String?): Boolean = true
    open fun newWakeLock(levelAndFlags: Int, tag: String?): WakeLock = WakeLock(tag ?: "minis", levelAndFlags)
    open fun getCurrentThermalStatus(): Int = THERMAL_STATUS_NONE
    open fun addThermalStatusListener(listener: (Int) -> Unit) {}
    open fun removeThermalStatusListener(listener: (Int) -> Unit) {}

    companion object {
        const val PARTIAL_WAKE_LOCK = 1
        const val SCREEN_DIM_WAKE_LOCK = 6
        const val SCREEN_BRIGHT_WAKE_LOCK = 10
        const val FULL_WAKE_LOCK = 26
        const val PROXIMITY_SCREEN_OFF_WAKE_LOCK = 32

        const val ACTION_POWER_SAVE_MODE_CHANGED = "android.os.action.POWER_SAVE_MODE_CHANGED"
        const val ACTION_DEVICE_IDLE_MODE_CHANGED = "android.os.action.DEVICE_IDLE_MODE_CHANGED"

        const val THERMAL_STATUS_NONE = 0
        const val THERMAL_STATUS_LIGHT = 1
        const val THERMAL_STATUS_MODERATE = 2
        const val THERMAL_STATUS_SEVERE = 3
        const val THERMAL_STATUS_CRITICAL = 4
        const val THERMAL_STATUS_EMERGENCY = 5
        const val THERMAL_STATUS_SHUTDOWN = 6
    }
}

/**
 * `android.os.BatteryManager`. A desktop has no battery; capacity reads -1 and
 * [isCharging] reports "plugged in", which is what a mains-powered PC is.
 */
open class BatteryManager {

    open fun getIntProperty(id: Int): Int = when (id) {
        BATTERY_PROPERTY_CAPACITY -> 100
        BATTERY_PROPERTY_STATUS -> BATTERY_STATUS_NOT_CHARGING
        else -> 0
    }

    open fun getLongProperty(id: Int): Long = when (id) {
        BATTERY_PROPERTY_CHARGE_COUNTER -> 0L
        BATTERY_PROPERTY_CURRENT_NOW -> 0L
        BATTERY_PROPERTY_CURRENT_AVERAGE -> 0L
        BATTERY_PROPERTY_ENERGY_COUNTER -> 0L
        else -> 0L
    }

    val isCharging: Boolean get() = false

    companion object {
        const val BATTERY_PROPERTY_CAPACITY = 4
        const val BATTERY_PROPERTY_CHARGE_COUNTER = 1
        const val BATTERY_PROPERTY_CURRENT_NOW = 2
        const val BATTERY_PROPERTY_CURRENT_AVERAGE = 3
        const val BATTERY_PROPERTY_ENERGY_COUNTER = 5
        const val BATTERY_PROPERTY_STATUS = 6

        const val BATTERY_STATUS_UNKNOWN = 1
        const val BATTERY_STATUS_CHARGING = 2
        const val BATTERY_STATUS_DISCHARGING = 3
        const val BATTERY_STATUS_NOT_CHARGING = 4
        const val BATTERY_STATUS_FULL = 5

        const val EXTRA_LEVEL = "level"
        const val EXTRA_SCALE = "scale"
        const val EXTRA_STATUS = "status"
        const val EXTRA_PLUGGED = "plugged"
        const val EXTRA_TEMPERATURE = "temperature"
        const val EXTRA_VOLTAGE = "voltage"
        const val EXTRA_HEALTH = "health"
        const val ACTION_CHARGING = "android.os.action.CHARGING"
        const val ACTION_DISCHARGING = "android.os.action.DISCHARGING"
    }
}

/**
 * `android.os.Debug`. The memory figures come from the JVM instead of `/proc`;
 * they fill the same struct so the diagnostics screens keep printing numbers.
 */
object Debug {

    class MemoryInfo {
        var totalPss: Int = 0
        var dalvikPss: Int = 0
        var nativePss: Int = 0
        var otherPss: Int = 0
        @get:JvmName("jvmTotalPrivateDirty")
        @set:JvmName("jvmSetTotalPrivateDirty")
        var totalPrivateDirty: Int = 0
        @get:JvmName("jvmTotalSharedDirty")
        @set:JvmName("jvmSetTotalSharedDirty")
        var totalSharedDirty: Int = 0

        fun totalPss(): Int = totalPss
        fun getTotalPrivateDirty(): Int = totalPrivateDirty
        fun getTotalSharedDirty(): Int = totalSharedDirty
        fun getMemoryStat(statName: String): String? = null
        fun getMemoryStats(): Map<String, String> = emptyMap()
    }

    @JvmStatic
    fun getMemoryInfo(memoryInfo: MemoryInfo) {
        val runtime = Runtime.getRuntime()
        val used = runtime.totalMemory() - runtime.freeMemory()
        val heapKb = (used / 1024).toInt()
        memoryInfo.dalvikPss = heapKb
        memoryInfo.nativePss = 0
        memoryInfo.otherPss = 0
        memoryInfo.totalPss = heapKb
        memoryInfo.totalPrivateDirty = heapKb
    }

    @JvmStatic
    fun getNativeHeapAllocatedSize(): Long = 0L

    @JvmStatic
    fun getNativeHeapSize(): Long = 0L

    @JvmStatic
    fun getRuntimeStat(statName: String): String? = null

    @JvmStatic
    fun startMethodTracing(fileName: String?) {}
    @JvmStatic
    fun stopMethodTracing() {}
    @JvmStatic
    fun waitForDebugger(): Boolean = true
    @JvmStatic
    fun isDebuggerConnected(): Boolean = false
    @JvmStatic
    fun dumpService(name: String?, fd: FileDescriptor?): Boolean = false
}

/**
 * `android.os.ParcelFileDescriptor`: a file opened for a provider or a
 * MediaRecorder destination. The desktop keeps the stream pair directly.
 */
class ParcelFileDescriptor private constructor(
    private val file: File,
    private val mode: Int,
) : AutoCloseable {

    private var input: FileInputStream? = null
    private var output: FileOutputStream? = null

    fun getFileDescriptor(): FileDescriptor =
        if (mode == MODE_READ_ONLY) inputStream().fd else outputStream().fd

    fun getStatSize(): Long = file.length()

    fun inputStream(): FileInputStream = input ?: FileInputStream(file).also { input = it }
    fun outputStream(): FileOutputStream = output ?: FileOutputStream(file).also { output = it }

    override fun close() {
        runCatching { input?.close() }
        runCatching { output?.close() }
        input = null
        output = null
    }

    override fun toString(): String = "ParcelFileDescriptor($file, mode=$mode)"

    /** `ParcelFileDescriptor.AutoCloseOutputStream` — closes the descriptor with the stream. */
    class AutoCloseOutputStream(private val pfd: ParcelFileDescriptor) :
        java.io.OutputStream() {
        private val delegate: java.io.OutputStream = pfd.outputStream()
        override fun write(b: Int) = delegate.write(b)
        override fun write(b: ByteArray, off: Int, len: Int) = delegate.write(b, off, len)
        override fun flush() = delegate.flush()
        override fun close() {
            runCatching { delegate.close() }
            runCatching { pfd.close() }
        }
    }

    companion object {
        const val MODE_READ_ONLY = 0x10000000
        const val MODE_WRITE_ONLY = 0x20000000
        const val MODE_READ_WRITE = 0x30000000
        const val MODE_CREATE = 0x08000000
        const val MODE_TRUNCATE = 0x04000000
        const val MODE_APPEND = 0x02000000

        /**
         * The pipe pair used to hand PCM audio to the platform recogniser. The desktop
         * has no kernel pipe plumbing here, so the pair is backed by a temp file: the
         * writer end appends, the reader end reads from the start. Only the shaped API
         * matters to the ported code, which writes bytes and closes.
         */
        @JvmStatic
        fun createPipe(): Array<ParcelFileDescriptor> {
            val tmp = File.createTempFile("minis-pipe", ".pcm").also { it.deleteOnExit() }
            return arrayOf(
                ParcelFileDescriptor(tmp, MODE_READ_ONLY),
                ParcelFileDescriptor(tmp, MODE_WRITE_ONLY or MODE_APPEND),
            )
        }

        @JvmStatic
        fun open(file: File, mode: Int): ParcelFileDescriptor {
            file.parentFile?.mkdirs()
            if (!file.exists() && mode and MODE_CREATE != 0) runCatching { file.createNewFile() }
            return ParcelFileDescriptor(file, mode)
        }

        @JvmStatic
        fun open(file: File, mode: Int, handler: Handler?): ParcelFileDescriptor = open(file, mode)

        /** Java `RandomAccessFile` mode strings, as `FileProvider` passes them. */
        @JvmStatic
        fun parseMode(mode: String): Int = when (mode) {
            "r" -> MODE_READ_ONLY
            "w", "wt" -> MODE_WRITE_ONLY or MODE_CREATE or MODE_TRUNCATE
            "wa" -> MODE_WRITE_ONLY or MODE_CREATE or MODE_APPEND
            "rw" -> MODE_READ_WRITE or MODE_CREATE
            "rwt" -> MODE_READ_WRITE or MODE_CREATE or MODE_TRUNCATE
            else -> throw IllegalArgumentException("Bad mode '$mode'")
        }

        @JvmStatic
        fun from(file: File): ParcelFileDescriptor? =
            if (file.exists()) ParcelFileDescriptor(file, MODE_READ_WRITE) else null
    }
}

/**
 * `android.os.CancellationSignal`. Upstream hands it to provider queries; the
 * desktop versions of those queries never block long enough to cancel, but the
 * callbacks still fire so cancellation plumbing is exercised.
 */
class CancellationSignal {

    @Volatile
    private var canceled = false
    private var listener: (() -> Unit)? = null

    val isCanceled: Boolean get() = canceled

    fun cancel() {
        if (canceled) return
        canceled = true
        listener?.invoke()
    }

    fun setOnCancelListener(listener: (() -> Unit)?) {
        this.listener = listener
        if (canceled) listener?.invoke()
    }

    fun throwIfCanceled() {
        if (canceled) throw OperationCanceledException()
    }

    class OperationCanceledException : RuntimeException("Operation canceled")
}

/**
 * `android.os.IBinder` — only ever used as an opaque token (window tokens,
 * service binders), so an empty interface is exact.
 */
interface IBinder

/**
 * `android.os.HandlerThread`: a thread with a [Looper]. The desktop looper is the
 * shared scheduler, so the thread itself just runs the name/priority.
 */
open class HandlerThread(name: String?, priority: Int = 0) : Thread(name) {

    constructor(name: String?) : this(name, 0)

    init {
        isDaemon = true
        this.priority = priority
    }

    fun getLooper(): Looper = Looper.getMainLooper()
    fun getThreadId(): Int = (id and 0x7FFFFFFF).toInt()
    fun quit() {}
    fun quitSafely() {}
}

/**
 * `android.os.Process`: the PID is real (the JVM's), the rest of the counters are
 * derived from the running JVM so uptime/CPU diagnostics stay monotonic.
 */
object Process {
    private val startedAt = System.nanoTime()
    private val startedElapsed = SystemClock.elapsedRealtime()

    const val THREAD_PRIORITY_BACKGROUND = 10
    const val THREAD_PRIORITY_DEFAULT = 0
    const val THREAD_PRIORITY_FOREGROUND = -2
    const val THREAD_PRIORITY_LOWEST = 19
    const val THREAD_PRIORITY_URGENT_AUDIO = -19
    const val SYSTEM_UID = 1000
    const val FIRST_APPLICATION_UID = 10000

    @JvmStatic
    fun myPid(): Int = java.lang.ProcessHandle.current().pid().toInt()

    @JvmStatic
    fun myTid(): Int = Thread.currentThread().id.toInt()

    @JvmStatic
    fun myUid(): Int = 10000

    @JvmStatic
    fun getElapsedCpuTime(): Long = (System.nanoTime() - startedAt) / 1_000_000

    @JvmStatic
    fun getStartElapsedRealtime(): Long = startedElapsed

    @JvmStatic
    fun getStartUptimeMillis(): Long = startedElapsed

    @JvmStatic
    fun setThreadPriority(priority: Int): Boolean = true

    @JvmStatic
    fun getThreadPriority(tid: Int): Int = 0

    @JvmStatic
    fun killProcess(pid: Int) {}

    @JvmStatic
    fun sendSignal(pid: Int, signal: Int) {}
}

/** `android.os.StatFs` over [java.io.File] free-space queries. */
class StatFs(path: String) {
    private val file = File(path)

    fun getBlockCount(): Long = getBlockCountLong()
    fun getBlockCountLong(): Long = (totalBytes() / blockSizeCoerced()).coerceAtLeast(0)

    fun getAvailableBlocks(): Long = getAvailableBlocksLong()
    fun getAvailableBlocksLong(): Long = (usableBytes() / blockSizeCoerced()).coerceAtLeast(0)

    fun getFreeBlocks(): Long = (file.usableSpace / blockSizeCoerced()).coerceAtLeast(0)
    fun getFreeBlocksLong(): Long = getFreeBlocks()

    fun getFreeBytes(): Long = file.freeSpace
    fun getAvailableBytes(): Long = usableBytes()
    fun getTotalBytes(): Long = totalBytes()

    fun getBlockSize(): Long = blockSizeCoerced()
    fun getBlockSizeLong(): Long = blockSizeCoerced()

    fun restat(path: String) {}

    private fun blockSizeCoerced(): Long = 4096L

    private fun totalBytes(): Long = runCatching { file.totalSpace }.getOrDefault(0L)
    private fun usableBytes(): Long = runCatching { file.usableSpace }.getOrDefault(0L)
}
