package com.openminis.desktop.system

import com.openminis.app.logging.AppLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities

/**
 * The WinRT toast path (decision #8), with the degradation chain the brief asks
 * for spelled out at every step.
 *
 * ### Why a PowerShell helper
 * Java cannot call WinRT without a native bridge. The documented no-dependency
 * route for an unpackaged Win32 app is exactly what
 * `resources/system/toast.ps1` does: load the WinRT projections with a
 * `[…, ContentType=WindowsRuntime]` cast, build the toast XML by hand, and
 * `Show()` it through a `ToastNotifier` created with the app's AUMID. The same
 * script creates the Start-Menu shortcut that carries that AUMID (without it
 * Windows drops the toast for unpackaged apps).
 *
 * ### Costs that are paid up front
 *  - The helper is extracted once per version to `%LOCALAPPDATA%\Minis\system`
 *    and started through `wscript.exe` with window style 0, so no console
 *    flashes. A process per notification is acceptable: a notification is
 *    already a "user is not looking at the app" event.
 *  - Every run has a hard timeout ([POST_TIMEOUT_MS]) and runs on a single
 *    background thread with a *bounded* queue. If the machine stalls on
 *    PowerShell, notifications are dropped (counted in [dropped]) instead of
 *    piling up threads or blocking a coroutine that carries agent events.
 *
 * ### Exit codes → outcome
 * The script's contract is documented in its header; [Outcome] is the Java side
 * of it. [Result.detail] always carries the script's own sentence, which is what
 * 桌面设置 shows — a blocked PowerShell is *visible*, never silent.
 */
object ToastHelper {

    private const val TAG = "ToastHelper"

    /** Registration + a first toast can be slow on a cold PowerShell start. */
    private const val REGISTER_TIMEOUT_MS = 25_000L
    private const val POST_TIMEOUT_MS = 15_000L
    private const val STATUS_TIMEOUT_MS = 15_000L

    private const val QUEUE_DEPTH = 8

    /**
     * The wrapper's file name inside [AppIdentity.supportDir]. Passed to
     * `wscript.exe` as a bare name (never a full path) — see [hostCommand].
     */
    private const val LAUNCHER_NAME = "toast-hidden.vbs"

    /** Which of the four documented paths actually ran. */
    enum class Outcome {
        /** The toast was accepted by Windows. */
        POSTED,

        /** Windows has notifications disabled for this app or this user (exit 3). */
        DISABLED,

        /** No WinRT toast API here, or PowerShell refused to load it (exit 2). */
        WINRT_UNAVAILABLE,

        /** No PowerShell / no helper script at all — nothing could be attempted. */
        NOT_AVAILABLE,

        /** The AUMID shortcut could not be created (exit 4): toasts will not show. */
        REGISTRATION_FAILED,

        /** The helper ran and failed (exit 5, crash, timeout). */
        FAILED,
    }

    data class Button(val label: String, val args: String)

    /**
     * One toast. [launch] is what a click on the *body* activates; each button
     * carries its own distinct argument so "前往对话" and "忽略" are
     * distinguishable in [Notifier.handleActivation].
     */
    data class Toast(
        val title: String,
        val body: String,
        val launch: String,
        val tag: String? = null,
        val buttons: List<Button> = emptyList(),
    )

    data class Result(
        val outcome: Outcome,
        val detail: String = "",
        val durationMs: Long = 0,
    ) {
        val posted: Boolean get() = outcome == Outcome.POSTED
    }

    private val _lastResult = MutableStateFlow<Result?>(null)

    /** Last toast attempt — shown in 桌面设置 so a dead toast path is visible. */
    val lastResult: StateFlow<Result?> = _lastResult.asStateFlow()

    private val _lastRegistration = MutableStateFlow<Result?>(null)
    val lastRegistration: StateFlow<Result?> = _lastRegistration.asStateFlow()

    private val dropped = AtomicInteger()

    /** Notifications discarded because the queue was full (diagnostics only). */
    val droppedCount: Int get() = dropped.get()

    private val executor = ThreadPoolExecutor(
        1, 1, 30, TimeUnit.SECONDS,
        LinkedBlockingQueue(QUEUE_DEPTH),
        { runnable -> Thread(runnable, "minis-toast").apply { isDaemon = true } },
        // v0.9.0 (P2-8): `DiscardPolicy()` dropped silently, so [droppedCount] —
        // the number 桌面设置 reports — sat at 0 while toasts were visibly
        // vanishing. Count them, and say so once (plus every 20th) so the log has
        // the moment a machine got too slow for the delivery thread.
        java.util.concurrent.RejectedExecutionHandler { _, _ ->
            val total = dropped.incrementAndGet()
            _lastResult.value = Result(Outcome.FAILED, "投递队列已满（本次已丢弃 $total 条）")
            if (total == 1 || total % 20 == 0) {
                AppLogger.warning(TAG, "toast queue full; dropped=$total (delivery thread is behind)")
            }
        },
    )

    // -- Files -----------------------------------------------------------------

    /**
     * Helper scripts already extracted in **this** process (audit A P2-17).
     *
     * [script] used to re-read the resource, re-read the file on disk and compare
     * the two byte arrays on every single call — and it is called by
     * [isAvailable] for every delivery, plus twice more per post. Two small files
     * do not sound expensive, but on a machine with an on-access antivirus each
     * `readBytes()` of a `.ps1` is a scan, on the delivery thread, per toast.
     * The result is cached here; the file is still stat-ed, so a helper deleted
     * out from under us (cleanup tool, uninstaller) is re-extracted instead of
     * silently reported as missing.
     */
    private val extractedScripts = java.util.concurrent.ConcurrentHashMap<String, File>()

    private fun script(name: String): File? {
        extractedScripts[name]?.let { cached -> if (cached.isFile) return cached }
        val dir = AppIdentity.supportDir()
        val target = File(dir, name)
        val resource = javaClass.getResourceAsStream("/system/$name")
        if (resource == null) {
            AppLogger.warning(TAG, "resource /system/$name is missing from the jar")
            return null
        }
        return runCatching {
            resource.use { input ->
                val bytes = input.readBytes()
                // Rewrite only when the content differs, so an antivirus that
                // holds the file open does not turn every launch into an error.
                val current = if (target.isFile) runCatching { target.readBytes() }.getOrNull() else null
                if (current == null || !current.contentEquals(bytes)) {
                    dir.mkdirs()
                    val tmp = File(dir, "$name.tmp")
                    tmp.writeBytes(bytes)
                    if (!tmp.renameTo(target)) {
                        target.writeBytes(bytes)
                        tmp.delete()
                    }
                }
            }
            if (target.isFile) extractedScripts[name] = target else extractedScripts.remove(name)
            target
        }.onFailure {
            AppLogger.warning(TAG, "cannot extract $name: ${it.message}")
        }.getOrNull()
    }

    fun toastScript(): File? = script("toast.ps1")

    fun launcherScript(): File? = script("toast-hidden.vbs")

    /** True when a toast can be attempted at all (PowerShell + script present). */
    fun isAvailable(): Boolean = PowerShell.isAvailable() && toastScript() != null

    // -- Registration ----------------------------------------------------------

    private val registrationLock = Any()

    @Volatile
    private var registeredInProcess: Result? = null

    private fun markerFile(): File = File(AppIdentity.supportDir(), "registered.txt")

    /**
     * Create the Start-Menu shortcut that carries the AUMID, once per
     * version+launcher. Safe to call from any thread and cheap after the first
     * call; [force] re-runs it (the 桌面设置 "重新注册" button).
     */
    fun ensureRegistered(force: Boolean = false): Result {
        val exe = AppIdentity.executable
            ?: return Result(Outcome.NOT_AVAILABLE, "开发运行（javaw.exe）无法注册 AUMID 快捷方式").also {
                _lastRegistration.value = it
            }
        if (!isAvailable()) {
            return Result(Outcome.NOT_AVAILABLE, "找不到 PowerShell 或辅助脚本").also { _lastRegistration.value = it }
        }
        val aumid = AppIdentity.aumid()
        val marker = "${com.openminis.app.BuildConfig.VERSION_NAME}|${exe.absolutePath}|$aumid"
        if (!force && registeredInProcess?.posted == true) return registeredInProcess!!
        synchronized(registrationLock) {
            if (!force) {
                registeredInProcess?.let { if (it.posted) return it }
                val stored = runCatching { markerFile().readText(Charsets.UTF_8).trim() }.getOrNull()
                val shortcut = AppIdentity.startMenuShortcut()
                if (stored == marker && shortcut != null && shortcut.isFile) {
                    return Result(Outcome.POSTED, "快捷方式已是最新（$shortcut）").also {
                        registeredInProcess = it
                        _lastRegistration.value = it
                    }
                }
            }
            val result = runRegister(exe, aumid)
            if (result.posted) {
                runCatching { markerFile().writeText(marker, Charsets.UTF_8) }
                registeredInProcess = result
            }
            _lastRegistration.value = result
            AppLogger.info(TAG, "AUMID register -> ${result.outcome} ${result.detail}")
            return result
        }
    }

    /**
     * Registration state, for [postNow]: `null` until the first attempt settles.
     * [registeredInProcess] is only ever written by [ensureRegistered].
     */
    private val registering = java.util.concurrent.atomic.AtomicBoolean(false)

    /** Set while a background registration is in flight, so callers can wait briefly. */
    @Volatile
    private var registrationFuture: java.util.concurrent.Future<*>? = null

    /**
     * Starts the AUMID registration on its own thread (audit A P2-16).
     *
     * Called once from `SystemIntegration.install()`, i.e. before the first
     * frame. Deliberately *not* the delivery executor: that one must stay free to
     * post toasts, and this run can take 25 s on a cold PowerShell.
     */
    fun preRegisterAsync() {
        if (registering.getAndSet(true)) return
        registrationFuture = runCatching {
            registrationExecutor.submit {
                try {
                    // Two extra attempts for the transient outcomes only: a dev
                    // run has no .exe to register and a disabled-notification
                    // machine will not change its mind in 20 s, but a PowerShell
                    // that was still starting is worth one more try. Without this
                    // a single failed background attempt would leave toasts dead
                    // for the whole session (delivery itself no longer registers).
                    var result = ensureRegistered()
                    var attempt = 0
                    while (!result.posted &&
                        result.outcome != Outcome.NOT_AVAILABLE &&
                        result.outcome != Outcome.DISABLED &&
                        attempt < 2
                    ) {
                        attempt++
                        Thread.sleep(20_000L * attempt)
                        result = ensureRegistered()
                    }
                    AppLogger.info(TAG, "background AUMID registration: ${result.outcome} ${result.detail}")
                } catch (t: Throwable) {
                    AppLogger.warning(TAG, "background AUMID registration failed: ${t.message}")
                    CrashHandler.record(t, origin = "toast[AUMID]", fatal = false)
                } finally {
                    registering.set(false)
                }
            }
        }.onFailure {
            registering.set(false)
            AppLogger.warning(TAG, "could not start AUMID registration: ${it.message}")
        }.getOrNull()
    }

    /** One thread, daemon: registration must never keep the process alive. */
    private val registrationExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "minis-toast-register").apply { isDaemon = true }
    }

    /**
     * Waits up to [timeoutMs] for a registration that is already running — used
     * by the settings screen's "测试通知", where the user has just asked for a
     * toast and a balloon would be a confusing answer while the shortcut is
     * literally being created.
     */
    private fun awaitRegistration(timeoutMs: Long) {
        val future = registrationFuture ?: return
        runCatching { future.get(timeoutMs, TimeUnit.MILLISECONDS) }
    }

    private fun runRegister(exe: File, aumid: String): Result {
        val parameters = buildList {
            add("Mode" to "register")
            add("Aumid" to aumid)
            add("ExePath" to exe.absolutePath)
            AppIdentity.startMenuShortcut()?.let { add("ShortcutPath" to it.absolutePath) }
        }
        val command = hostCommand(parameters)
        if (command.isEmpty()) return Result(Outcome.NOT_AVAILABLE, "没有可用的 PowerShell")
        val result = PowerShell.run(command, REGISTER_TIMEOUT_MS)
        return interpret(result, register = true)
    }

    // -- Posting ---------------------------------------------------------------

    /**
     * Post [toast] off the UI thread. Returns immediately; the outcome is
     * published in [lastResult] and, for a synchronous caller (tests), in the
     * `Future`-less void. Callers that need the outcome use [postBlocking].
     */
    fun postAsync(toast: Toast) {
        if (SwingUtilities.isEventDispatchThread()) {
            // Never run a 15 s process from the EDT; the queue is bounded so a
            // stuck machine drops notifications rather than freezing the app.
            executor.execute { postNow(toast) }
        } else {
            executor.execute { postNow(toast) }
        }
    }

    /**
     * Blocking variant, for the settings screen's "测试通知" and for diagnostics.
     *
     * Waits at most 3 s for an in-flight background registration (see
     * [preRegisterAsync]) so the first test notification of a session is a toast
     * rather than a balloon — three seconds is short enough that the delivery
     * thread is never held for the 25 s a cold registration can take.
     */
    fun postBlocking(toast: Toast): Result {
        if (registeredInProcess?.posted != true && registering.get()) awaitRegistration(3_000)
        return postNow(toast)
    }

    private fun postNow(toast: Toast): Result {
        // Delivery only posts (audit A P2-16). Registration is an up-to-25 s
        // PowerShell run; doing it here, on the single delivery thread, made the
        // first toast of a session block that thread for half a minute while the
        // bounded queue (8) dropped everything behind it. It is started in the
        // background at startup ([preRegisterAsync]) and retried by its own
        // executor, so this method only reports the state it finds — the caller
        // ([Notifier.deliver]) then falls through to the tray balloon.
        val registration = registeredInProcess
        if (registration?.posted != true) {
            val why = registration?.detail
                ?: if (registering.get()) "AUMID 快捷方式正在后台注册" else "AUMID 快捷方式尚未注册"
            val result = Result(Outcome.REGISTRATION_FAILED, why)
            _lastResult.value = result
            return result
        }
        if (toastScript() == null) {
            return Result(Outcome.NOT_AVAILABLE, "toast.ps1 缺失").also { _lastResult.value = it }
        }

        val payloadFile = writePayload(toast)
            ?: return Result(Outcome.FAILED, "无法写入 payload 文件").also { _lastResult.value = it }
        return try {
            val command = hostCommand(
                listOf("Mode" to "post", "Payload" to payloadFile.absolutePath),
            )
            if (command.isEmpty()) {
                return Result(Outcome.NOT_AVAILABLE, "没有可用的 PowerShell").also { _lastResult.value = it }
            }
            val result = interpret(PowerShell.run(command, POST_TIMEOUT_MS), register = false)
            _lastResult.value = result
            if (!result.posted) AppLogger.info(TAG, "toast not shown: ${result.outcome} ${result.detail}")
            result
        } finally {
            payloadFile.delete()
        }
    }

    private fun writePayload(toast: Toast): File? = runCatching {
        val json = JSONObject()
            .put("title", toast.title)
            .put("body", toast.body)
            .put("launch", toast.launch)
            .put("aumid", AppIdentity.aumid())
        toast.tag?.let { json.put("tag", it) }
        if (toast.buttons.isNotEmpty()) {
            val array = JSONArray()
            toast.buttons.forEach { button ->
                array.put(JSONObject().put("label", button.label).put("args", button.args))
            }
            json.put("buttons", array)
        }
        val file = File(
            AppIdentity.supportDir(),
            "toast-" + System.nanoTime().toString(36) + "-" + Thread.currentThread().id + ".json",
        )
        // A UTF-8 BOM makes PowerShell 5.1's `Get-Content -Encoding UTF8` decode
        // this as UTF-8 even on a machine whose console code page is GBK; without
        // it a Chinese toast body came back as garbage (audit A P1-6).
        file.writeBytes(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + json.toString().toByteArray(Charsets.UTF_8))
        file
    }.onFailure {
        AppLogger.warning(TAG, "payload write failed: ${it.message}")
    }.getOrNull()

    /**
     * The argument vector for one helper run — **ASCII only, by construction**.
     *
     * v0.8.6 (audit A P1-6). The old form was
     * `powershell.exe … -File <script> -Mode post -Payload <path>`, and every one
     * of those values is a path under `%LOCALAPPDATA%`. On `C:\Users\张伟\…`
     * the JDK handed PowerShell an ANSI command line, PowerShell 5.1 decoded it
     * with CP936-as-mojibake, so the script was "not found" and toasts never
     * appeared even though nothing failed visibly.
     *
     * Now the script path *and* every parameter travel inside
     * `-EncodedCommand` (base64 of UTF-16LE — pure ASCII on the command line,
     * decoded by PowerShell itself), so the ANSI round-trip cannot touch them.
     *
     * The VBS wrapper is the one place a path still appears in an argument
     * vector; it is passed as the bare file name [LAUNCHER_NAME] and resolved
     * against the child's working directory, which [PowerShell.run] sets to the
     * support dir. `CreateProcess`'s current-directory parameter is wide, so a
     * Chinese home directory survives there.
     */
    private fun hostCommand(parameters: List<Pair<String, String>>): List<String> {
        val host = PowerShell.host()
        val script = toastScript()
        if (host == null || script == null) return emptyList()
        val vbs = launcherScript()
        val useWrapper = DesktopSettings.current().toastViaWscript && PowerShell.wscript != null && vbs != null
        val encoded = PowerShell.encodedCommand(PowerShell.bootstrapScript(script, parameters))
        return if (useWrapper) {
            listOf(PowerShell.wscript!!.absolutePath, "//B", "//Nologo", LAUNCHER_NAME, encoded)
        } else {
            listOf(
                host.absolutePath,
                "-NoLogo",
                "-NoProfile",
                "-NonInteractive",
                "-ExecutionPolicy", "Bypass",
                "-WindowStyle", "Hidden",
                "-EncodedCommand", encoded,
            )
        }
    }

    private fun interpret(result: PowerShell.Result, register: Boolean): Result {
        if (result.error != null) {
            return Result(Outcome.NOT_AVAILABLE, "无法启动 PowerShell：${result.error}", result.durationMs)
        }
        if (result.timedOut) {
            return Result(Outcome.FAILED, "辅助脚本超时（${result.durationMs} ms）", result.durationMs)
        }
        val outcome = when (result.exitCode) {
            0 -> Outcome.POSTED
            2 -> Outcome.WINRT_UNAVAILABLE
            3 -> Outcome.DISABLED
            4 -> Outcome.REGISTRATION_FAILED
            else -> Outcome.FAILED
        }
        return Result(outcome, result.output.take(300), result.durationMs)
    }

    // -- Diagnostics -----------------------------------------------------------

    /** `-Mode status` (one JSON line) for the settings screen. Never throws. */
    fun status(): String = runCatching {
        if (toastScript() == null) return@runCatching "helper missing"
        val command = hostCommand(listOf("Mode" to "status", "Aumid" to AppIdentity.aumid()))
        if (command.isEmpty()) return@runCatching "no PowerShell"
        val result = PowerShell.run(command, STATUS_TIMEOUT_MS)
        when {
            result.error != null -> "PowerShell: ${result.error}"
            result.timedOut -> "status timed out"
            else -> result.output.ifBlank { "exit ${result.exitCode}" }
        }
    }.getOrElse { "status failed: ${it.message}" }
}
