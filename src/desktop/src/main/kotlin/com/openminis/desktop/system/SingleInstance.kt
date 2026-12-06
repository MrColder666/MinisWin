package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import com.openminis.desktop.platform.AppPaths
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException

/**
 * One Minis per user session — and the channel that makes a toast click work.
 *
 * ### Why this exists at all
 * A WinRT toast click on an *unpackaged* app does not "activate" the running
 * process: Windows starts a second process with the toast's argument string on
 * its command line. Without single-instance handling the user would get two
 * Minis windows; without the forwarding channel the running window would never
 * learn which conversation the click meant.
 *
 * So: the first process takes an exclusive lock on
 * `%LOCALAPPDATA%\Minis\config\instance.lock`, listens on an ephemeral loopback
 * port, and writes that port to `config\instance.port`. A later process fails to
 * take the lock, connects to the port, sends its arguments (one per line), and
 * exits — the running process then applies them through
 * [SystemIntegration.handleLaunchArguments] (raise the window, open the session).
 *
 * Everything is best-effort and local: no admin, no firewall prompt (loopback
 * listeners are allowed by default), and if the lock or the socket cannot be
 * used the app simply behaves like a normal single process instead of refusing
 * to start.
 */
object SingleInstance {

    private const val TAG = "SingleInstance"

    private const val LOCK_FILE = "instance.lock"
    private const val PORT_FILE = "instance.port"

    /** Held for the life of the process; closing it would release the lock. */
    private var lockFile: RandomAccessFile? = null
    private var fileLock: FileLock? = null
    private var server: ServerSocket? = null
    private var listener: Thread? = null

    private fun lockPath(): File = File(AppIdentity.configDir(), LOCK_FILE)

    private fun portPath(): File = File(AppIdentity.configDir(), PORT_FILE)

    val isPrimary: Boolean get() = fileLock != null

    /**
     * @return true when this process is (now) the primary instance and should
     *         keep starting up; false when another instance was running and has
     *         been handed [arguments] — the caller must exit.
     */
    fun claim(arguments: List<String>, onArguments: (List<String>) -> Unit): Boolean {
        val acquired = tryAcquire()
        if (!acquired) {
            if (forwardToPrimary(arguments)) return false
            // The lock is held but nobody answers: a half-dead predecessor.
            // Treat this process as primary rather than refusing to start.
            AppLogger.warning(TAG, "lock held but no listener answered; continuing as primary")
        }
        startListener(onArguments)
        return true
    }

    private fun tryAcquire(): Boolean = runCatching {
        val file = lockPath()
        file.parentFile?.mkdirs()
        val raf = RandomAccessFile(file, "rw")
        val lock = try {
            raf.channel.tryLock()
        } catch (overlapping: OverlappingFileLockException) {
            null
        }
        if (lock == null) {
            runCatching { raf.close() }
            AppLogger.info(TAG, "another instance holds ${file.name}")
            return@runCatching false
        }
        lockFile = raf
        fileLock = lock
        true
    }.onFailure {
        AppLogger.warning(TAG, "lock unavailable (${it.message}); running without single-instance guard")
    }.getOrDefault(true)

    private fun forwardToPrimary(arguments: List<String>): Boolean {
        val port = runCatching { portPath().readText().trim().toInt() }.getOrNull()
        if (port == null || port <= 0) {
            AppLogger.warning(TAG, "no instance.port to forward to")
            return false
        }
        // A just-exiting primary may still hold the port for a moment.
        repeat(6) { attempt ->
            val sent = runCatching {
                Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
                    socket.soTimeout = 2_000
                    socket.getOutputStream().bufferedWriter(Charsets.UTF_8).use { writer ->
                        writer.write("MINIS/1\n")
                        writer.write(arguments.joinToString("\n"))
                        writer.write("\n")
                        writer.flush()
                    }
                }
                true
            }.getOrElse { false }
            if (sent) {
                AppLogger.info(TAG, "forwarded ${arguments.size} argument(s) to the running instance on port $port")
                return true
            }
            Thread.sleep(150L * (attempt + 1))
        }
        return false
    }

    private fun startListener(onArguments: (List<String>) -> Unit) {
        if (server != null) return
        val socket = runCatching {
            ServerSocket(0, 8, InetAddress.getLoopbackAddress())
        }.getOrNull()
        if (socket == null) {
            AppLogger.warning(TAG, "cannot listen on loopback; a second launch will not reach this window")
            return
        }
        server = socket
        runCatching { portPath().writeText(socket.localPort.toString(), Charsets.UTF_8) }
        val thread = Thread({
            while (!socket.isClosed) {
                val connection = runCatching { socket.accept() }.getOrNull() ?: continue
                runCatching {
                    connection.use { open ->
                        open.soTimeout = 3_000
                        val lines = open.getInputStream().bufferedReader(Charsets.UTF_8).readLines()
                        if (lines.firstOrNull() == "MINIS/1") {
                            val args = lines.drop(1).filter { it.isNotBlank() }
                            AppLogger.info(TAG, "received ${args.size} forwarded argument(s)")
                            onArguments(args)
                        }
                    }
                }.onFailure { AppLogger.warning(TAG, "forwarding read failed: ${it.message}") }
            }
        }, "minis-single-instance").apply { isDaemon = true }
        listener = thread
        thread.start()
        AppLogger.info(TAG, "primary instance, listening on 127.0.0.1:${socket.localPort}")
    }

    /** Diagnostics for 桌面设置. */
    fun describe(): String = when {
        fileLock != null -> "主实例 · 端口 ${server?.localPort ?: "—"}"
        else -> "未取得单实例锁"
    }
}
