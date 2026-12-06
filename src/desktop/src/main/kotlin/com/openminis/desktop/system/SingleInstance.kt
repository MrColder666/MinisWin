package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import java.io.File
import java.io.RandomAccessFile
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.util.concurrent.atomic.AtomicBoolean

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
 * ### The handshake (v0.8.3)
 * The primary takes an exclusive lock on `config\instance.lock`, listens on an
 * ephemeral loopback port, and writes `port` + `pid` (two lines) to
 * `config\instance.port`. A later process:
 *
 *  1. tries the lock — three outcomes, not two:
 *     * `ACQUIRED` — this process is the primary;
 *     * `HELD` — a lock-holding process exists (maybe a stale one);
 *     * `BROKEN` — the lock could not even be attempted (I/O error). An
 *       exception is **not** evidence of ownership: v0.8.2's `getOrDefault(true)`
 *       made two processes believe they were primary whenever the profile
 *       directory misbehaved.
 *  2. on `HELD`, polls `instance.port` for up to [PRIMARY_WAIT_MS] — the primary
 *     writes it a few milliseconds after taking the lock, so reading once is a
 *     race, not a check. The record carries the **PID**, and liveness is decided
 *     by [ProcessHandle]: a port with a dead PID means the predecessor crashed
 *     without a shutdown (the v0.8.2 "Minis 没反应" case) and the lock is
 *     retried instead of being honoured.
 *  3. sends `MINIS/1` + the argument count + the arguments, then **waits for
 *     the `MINIS/1-OK` acknowledgement** (1 s). Only an acknowledged hand-over
 *     exits with [claim] = false. No ack means the "running" instance cannot
 *     receive anything: the forwarder retries the file lock and, if the holder
 *     is gone, becomes the primary itself. v0.8.2 exited "successfully" as soon
 *     as the TCP write did not throw — which is exactly how a launch could
 *     vanish while an unchatting process still held the lock.
 *
 * Everything is best-effort and local: no admin, no firewall prompt (loopback
 * listeners are allowed by default).
 */
object SingleInstance {

    private const val TAG = "SingleInstance"

    private const val LOCK_FILE = "instance.lock"
    private const val PORT_FILE = "instance.port"

    /**
     * How long a second launch waits for the primary's `instance.port` to appear.
     *
     * v0.9.0 (P2-1): 3 000 → 1 200 ms. `claim()` runs on `main` *before the first
     * frame*, and the primary writes the record a few milliseconds after taking
     * the lock — the wait only ever runs to its full length when the holder is a
     * zombie or a wedged process, i.e. exactly when waiting longer cannot help
     * (the retry loop and the dead-PID check take over from there). Polling is
     * finer (40 ms) so a live primary is still noticed immediately.
     */
    private const val PRIMARY_WAIT_MS = 1_200L

    /** Poll interval while waiting for the primary's record. */
    private const val PRIMARY_POLL_MS = 40L

    /** Socket connect/read timeout for one forward attempt. */
    private const val FORWARD_TIMEOUT_MS = 1_000

    private const val PROTOCOL = "MINIS/1"
    private const val ACK = "MINIS/1-OK"

    /** Result of one attempt at the file lock. */
    enum class LockState { ACQUIRED, HELD, BROKEN }

    /** What `instance.port` says about the running primary. */
    private data class InstanceInfo(val port: Int, val pid: Long?)

    /** Held for the life of the process; closing it would release the lock. */
    private var lockFile: RandomAccessFile? = null
    private var fileLock: FileLock? = null
    private var server: ServerSocket? = null
    private var listener: Thread? = null

    /** Set when the lock could not be taken *or* attempted but we started anyway. */
    @Volatile
    private var degraded: String? = null

    private val released = AtomicBoolean(false)

    private val lockPath: File get() = File(AppIdentity.configDir(), LOCK_FILE)

    private val portPath: File get() = File(AppIdentity.configDir(), PORT_FILE)

    /** This process's PID; written into `instance.port` and compared on [release]. */
    private val ownPid: Long = runCatching { ProcessHandle.current().pid() }.getOrDefault(-1L)

    val isPrimary: Boolean get() = fileLock != null

    /**
     * @return true when this process is (now) the primary instance and should
     *         keep starting up; false when another instance was running, has
     *         been handed [arguments] **and acknowledged it** — the caller must exit.
     */
    fun claim(arguments: List<String>, onArguments: (List<String>) -> Unit): Boolean {
        when (tryAcquire()) {
            LockState.ACQUIRED -> {
                startListener(onArguments)
                return true
            }
            LockState.HELD -> {
                val info = awaitPrimary()
                if (info != null) {
                    if (info.pid != null && !isAlive(info.pid)) {
                        // A predecessor died without its shutdown hook (killed,
                        // or it crashed before installing one). Its lock may
                        // already be gone — retry instead of trusting the file.
                        AppLogger.warning(TAG, "instance.port names pid ${info.pid}, which is not running; ignoring it")
                    } else if (forward(info.port, arguments)) {
                        return false
                    } else {
                        AppLogger.warning(
                            TAG,
                            "primary on port ${info.port} (pid ${info.pid ?: "?"}) did not acknowledge; " +
                                "retrying the file lock",
                        )
                    }
                } else {
                    AppLogger.warning(TAG, "lock is held but instance.port never appeared within ${PRIMARY_WAIT_MS}ms")
                }

                // The holder may be a zombie: wait for it to die, then take over.
                repeat(3) { attemptIndex ->
                    runCatching { Thread.sleep(150L * (attemptIndex + 1)) }
                    when (tryAcquire()) {
                        LockState.ACQUIRED -> {
                            AppLogger.info(TAG, "lock acquired after the previous holder let go")
                            startListener(onArguments)
                            return true
                        }
                        LockState.HELD -> Unit
                        LockState.BROKEN -> Unit
                    }
                }
                degraded = "lock held by a process that never acknowledged"
                AppLogger.error(
                    TAG,
                    "another process holds the lock but does not answer on the loopback port; " +
                        "starting anyway (a second window beats a launch that does nothing)",
                )
            }
            LockState.BROKEN -> {
                // Never "assume primary" on an exception. Give the filesystem a
                // second chance first: these failures are usually transient.
                repeat(3) { attemptIndex ->
                    runCatching { Thread.sleep(100L * (attemptIndex + 1)) }
                    if (tryAcquire() == LockState.ACQUIRED) {
                        AppLogger.info(TAG, "lock acquired on retry ${attemptIndex + 1}")
                        startListener(onArguments)
                        return true
                    }
                }
                // The lock is unusable and no primary could be reached: starting
                // is still better than a process that does nothing, but it is
                // recorded as degraded so `describe()` (and the log) says so.
                degraded = "the single-instance lock could not be taken"
                AppLogger.error(TAG, "single-instance lock unavailable; starting without a guard")
            }
        }
        startListener(onArguments)
        return true
    }

    /**
     * One attempt. `BROKEN` (an exception) is reported as such — the caller
     * decides, unlike v0.8.2's `getOrDefault(true)`.
     */
    private fun tryAcquire(): LockState {
        val raf: RandomAccessFile
        try {
            val file = lockPath
            file.parentFile?.mkdirs()
            raf = RandomAccessFile(file, "rw")
        } catch (t: Throwable) {
            AppLogger.warning(TAG, "lock attempt failed: ${t::class.simpleName}: ${t.message}")
            return LockState.BROKEN
        }
        val lock: FileLock? = try {
            raf.channel.tryLock()
        } catch (overlapping: OverlappingFileLockException) {
            // This JVM already holds it (same process) — still "held".
            null
        } catch (t: Throwable) {
            runCatching { raf.close() }
            AppLogger.warning(TAG, "lock attempt failed: ${t::class.simpleName}: ${t.message}")
            return LockState.BROKEN
        }
        if (lock == null) {
            runCatching { raf.close() }
            AppLogger.info(TAG, "another instance holds ${LOCK_FILE}")
            return LockState.HELD
        }
        lockFile = raf
        fileLock = lock
        return LockState.ACQUIRED
    }

    /**
     * Reads `instance.port` until it holds a usable record or [PRIMARY_WAIT_MS]
     * passes. The primary writes the file right after `tryLock` succeeds, so a
     * single read races it — that race is why a toast click from the Start Menu
     * (which starts within milliseconds of the primary) used to open a second
     * window.
     */
    private fun awaitPrimary(): InstanceInfo? {
        val deadline = System.currentTimeMillis() + PRIMARY_WAIT_MS
        while (true) {
            readPortFile()?.let { return it }
            if (System.currentTimeMillis() >= deadline) return null
            runCatching { Thread.sleep(PRIMARY_POLL_MS) }
        }
    }

    /**
     * `instance.port` holds the port on the first line and the owning PID on the
     * second. A one-line file (v0.8.2) is still accepted — the PID check is then
     * simply unavailable.
     */
    private fun readPortFile(): InstanceInfo? = runCatching {
        val file = portPath
        if (!file.isFile) return@runCatching null
        val lines = file.readLines(Charsets.UTF_8)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        val port = lines.getOrNull(0)?.toIntOrNull()
        if (port == null || port <= 0 || port > 65535) {
            AppLogger.warning(TAG, "instance.port is not a port (${lines.firstOrNull()?.take(20)})")
            return@runCatching null
        }
        InstanceInfo(port, lines.getOrNull(1)?.toLongOrNull())
    }.getOrNull()

    /** [ProcessHandle]-based liveness; a PID we cannot inspect counts as dead. */
    private fun isAlive(pid: Long): Boolean = runCatching {
        ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
    }.getOrDefault(false)

    /**
     * Sends the arguments and **requires** [ACK]. Returns true only when the
     * primary confirmed that it received them.
     */
    private fun forward(port: Int, arguments: List<String>): Boolean {
        val attempt = runCatching {
            Socket(InetAddress.getLoopbackAddress(), port).use { socket ->
                socket.soTimeout = FORWARD_TIMEOUT_MS
                socket.tcpNoDelay = true
                val writer = socket.getOutputStream().bufferedWriter(Charsets.UTF_8)
                writer.write(PROTOCOL)
                writer.write("\n")
                writer.write(arguments.size.toString())
                writer.write("\n")
                arguments.forEach { argument ->
                    // One argument per line: a newline inside an argument would
                    // otherwise become two arguments on the far side.
                    writer.write(argument.replace('\n', ' ').replace('\r', ' '))
                    writer.write("\n")
                }
                writer.flush()
                val reply = socket.getInputStream().bufferedReader(Charsets.UTF_8).readLine()?.trim()
                reply == ACK
            }
        }.getOrElse {
            AppLogger.warning(TAG, "forwarding to 127.0.0.1:$port failed: ${it.message}")
            false
        }
        if (attempt) {
            AppLogger.info(TAG, "forwarded ${arguments.size} argument(s) to the primary on port $port (acknowledged)")
        }
        return attempt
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
        released.set(false)
        val pid = ownPid
        // v0.9.0 (P0-3): only the process that actually holds the file lock may
        // advertise itself. A *degraded* start (lock held by a process that never
        // answered, or an unusable lock file) used to overwrite the real
        // primary's `instance.port` with its own port/pid while the primary was
        // still listening — so later launches forwarded to the wrong window, and
        // this process's exit then deleted the file outright. Leaving the record
        // alone keeps the primary reachable; this instance is simply not a
        // forwarding target, which is exactly what "degraded" means.
        if (fileLock == null) {
            AppLogger.warning(
                TAG,
                "degraded instance: not writing $PORT_FILE (the record belongs to the lock holder); " +
                    "this window can only be reached directly" + (degraded?.let { " — $it" } ?: ""),
            )
        } else {
            runCatching { portPath.writeText("${socket.localPort}\n$pid\n", Charsets.UTF_8) }
                .onFailure { AppLogger.warning(TAG, "could not write ${PORT_FILE}: ${it.message}") }
        }

        val thread = Thread({
            var consecutiveFailures = 0
            // Exits when the socket is closed ([release]) — an `accept()` on a
            // closed ServerSocket throws, and v0.8.2 turned that into a `continue`,
            // i.e. a 100 % CPU spin for the rest of the process's life.
            while (!socket.isClosed) {
                val connection = try {
                    socket.accept()
                } catch (io: java.io.IOException) {
                    if (socket.isClosed) break
                    consecutiveFailures++
                    if (consecutiveFailures >= 3) {
                        AppLogger.warning(TAG, "accept failed ${consecutiveFailures}x (${io.message}); stopping the listener")
                        break
                    }
                    runCatching { Thread.sleep(200) }
                    continue
                }
                consecutiveFailures = 0
                handleConnection(connection, onArguments)
            }
            AppLogger.info(TAG, "single-instance listener stopped")
        }, "minis-single-instance").apply { isDaemon = true }
        listener = thread
        thread.start()
        AppLogger.info(
            TAG,
            "primary instance, listening on 127.0.0.1:${socket.localPort} pid=$pid" +
                (degraded?.let { " (degraded: $it)" } ?: ""),
        )
    }

    /** One forwarded launch: parse, answer with the ack, then apply. */
    private fun handleConnection(connection: Socket, onArguments: (List<String>) -> Unit) {
        runCatching {
            connection.use { open ->
                open.soTimeout = 3_000
                val reader = open.getInputStream().bufferedReader(Charsets.UTF_8)
                val writer = open.getOutputStream().bufferedWriter(Charsets.UTF_8)
                val header = reader.readLine()
                if (header != PROTOCOL) {
                    AppLogger.warning(TAG, "unknown peer protocol: ${header?.take(20)}")
                    writer.write("MINIS/1-ERR\n")
                    writer.flush()
                    return@use
                }
                val count = reader.readLine()?.trim()?.toIntOrNull() ?: 0
                val args = buildList {
                    repeat(count.coerceIn(0, 64)) {
                        reader.readLine()?.let { line -> if (line.isNotBlank()) add(line) }
                    }
                }
                // Acknowledge *before* applying: the forwarder only needs to know
                // the arguments arrived, and the window work happens here.
                writer.write("$ACK\n")
                writer.flush()
                AppLogger.info(TAG, "received ${args.size} forwarded argument(s)")
                onArguments(args)
            }
        }.onFailure { AppLogger.warning(TAG, "forwarding read failed: ${it.message}") }
    }

    /**
     * Shutdown-hook / [com.openminis.desktop.system.Shutdown] cleanup: stop
     * accepting, remove `instance.port` (a stale file makes the next launch wait
     * for an answer that cannot come) and release the lock. Idempotent.
     */
    fun release() {
        if (!released.compareAndSet(false, true)) return
        runCatching { server?.close() }.onFailure { AppLogger.warning(TAG, "closing the listener failed: ${it.message}") }
        server = null
        listener = null
        // v0.9.0 (P0-3): delete `instance.port` only when *this* process wrote
        // it. A degraded instance never wrote it (see [startListener]), so
        // deleting here would blind every later launch to the real primary —
        // they would wait 3 s for an answer, find nothing and open a second
        // window. The record names its owner; the owner is the only one who may
        // remove it.
        val recordedPid = recordedOwnerPid()
        if (recordedPid != null && recordedPid == ownPid) {
            runCatching {
                if (portPath.exists() && !portPath.delete()) AppLogger.warning(TAG, "could not delete ${PORT_FILE}")
            }
        } else if (recordedPid != null) {
            AppLogger.info(TAG, "leaving $PORT_FILE alone: it belongs to pid $recordedPid, not $ownPid")
        }
        runCatching { fileLock?.release() }
        runCatching { lockFile?.close() }
        fileLock = null
        lockFile = null
    }

    /** The PID recorded on the second line of `instance.port`, or null when absent/unreadable. */
    private fun recordedOwnerPid(): Long? = runCatching {
        if (!portPath.isFile) return@runCatching null
        portPath.readLines(Charsets.UTF_8).getOrNull(1)?.trim()?.toLongOrNull()
    }.getOrNull()

    /** Diagnostics for 桌面设置. */
    fun describe(): String = when {
        fileLock != null && degraded != null -> "主实例（降级：$degraded）· 端口 ${server?.localPort ?: "—"}"
        fileLock != null -> "主实例 · 端口 ${server?.localPort ?: "—"}"
        degraded != null -> "未持有单实例锁（$degraded）"
        else -> "未取得单实例锁"
    }
}
