package com.openminis.desktop.system

import com.openminis.app.config.confirm.ConfigConfirmationGate
import com.openminis.app.logging.AppLogger

/**
 * The single entry point `main()` calls before the window exists.
 *
 * Responsibilities, in the order they must happen:
 *
 *  1. **Read the settings + write the AUMID file** — decisions #3/#4/#6/#8 all
 *     read `DesktopSettings`, and `aumid.txt` must exist before the first toast
 *     can be attributed to Minis.
 *  2. **Parse the launch arguments** (`minis:open/<sessionId>`, `--aumid-args …`).
 *     A toast click starts a *new process* with the toast's argument; that token
 *     is the only thing that tells us which conversation the user clicked.
 *  3. **Single instance** — if a Minis is already running, forward the arguments
 *     to it and tell `main()` to stop starting up ([claim] returning false).
 *  4. **Install the event sources** ([Notifier.install]) and the two upstream
 *     hooks that have no notification of their own on the desktop:
 *     `ConfigConfirmationGate.backgroundNotifier` (a `minis-config` change
 *     waiting for approval) and `AgentForegroundService.onWorkFinished`.
 *
 * Every step is wrapped: a failure here must cost a notification, never the
 * launch of the app.
 */
object SystemIntegration {

    private const val TAG = "SystemIntegration"

    /**
     * Tokens seen before the window existed; replayed by [onWindowReady].
     *
     * Guarded by [activationLock] **together with** [windowReady] (audit A
     * P2-14). The old code read `windowReady` and then enqueued in two separate
     * steps, so a token forwarded on the listener thread could read
     * `windowReady == false`, get pre-empted, and then be enqueued *after*
     * [onWindowReady] had already drained the queue — the click was lost and the
     * app opened on the wrong screen. One lock covers the decision and the
     * append, and the flush loops until the queue is empty.
     */
    private val pendingActivations = mutableListOf<String>()

    private val activationLock = Any()

    @Volatile
    private var windowReady = false

    /**
     * @return true when this process should continue (it is the primary
     *         instance); false when the arguments were handed to the running
     *         instance and `main()` must return immediately.
     */
    fun install(arguments: Array<String>): Boolean {
        // 1. Settings + identity (both are cheap and never throw).
        runCatching { DesktopSettings.current() }
        runCatching { AppIdentity.aumid() }

        val initialTokens = activationTokens(arguments.toList())

        // 2. Single instance. The callback runs on the listener thread when a
        //    later launch (a toast click) forwards its arguments here.
        val primary = runCatching {
            SingleInstance.claim(arguments.toList()) { forwarded -> handleLaunchArguments(forwarded) }
        }.onFailure {
            AppLogger.warning(TAG, "single instance unavailable: ${it.message}")
        }.getOrDefault(true)

        if (!primary) {
            AppLogger.info(TAG, "another instance is running; arguments forwarded, exiting")
            return false
        }

        // 3. Hooks that make upstream's own paths reach the desktop notifier.
        installConfigGateHooks()

        // 4. Sources.
        runCatching { Notifier.install() }.onFailure {
            AppLogger.warning(TAG, "notifier not installed: ${it.message}")
        }

        // 4b. The AUMID shortcut (audit A P2-16). Registering it is a
        // PowerShell run of up to 25 s, and it used to happen *inside* the first
        // toast's delivery on the single delivery thread — so the first
        // notification of a session blocked that thread for up to half a minute
        // and the eight-slot queue dropped everything that arrived meanwhile.
        // Start it now, on its own thread, and let delivery only post.
        runCatching { ToastHelper.preRegisterAsync() }.onFailure {
            AppLogger.warning(TAG, "AUMID pre-registration not started: ${it.message}")
        }

        // 5. Deliver what launched us (queued until the window exists).
        handleLaunchArguments(arguments.toList())

        AppLogger.info(
            TAG,
            "shell ready: tray=${TrayIcon.statusText()} instance=${SingleInstance.describe()} " +
                "launcher=${AppIdentity.executable?.absolutePath ?: "dev"} tokens=${initialTokens.size}",
        )
        // 开机自启 is a `reg.exe` child process with a 5 s timeout. It used to be
        // queried right here — on the startup thread, before the first frame —
        // just to fill in a log line; on a locked-down machine that was five
        // seconds of "Minis did not start". Ask in the background instead; the
        // answer lands in `AutoStart.cached()` for 桌面设置.
        AutoStart.prefetch()
        // Same for the Windows dark-mode query: DesktopAppearance.install()
        // schedules it on Dispatchers.IO and returns immediately.
        return true
    }

    /** Called by [WindowController.attach] once a frame exists. */
    fun onWindowReady() {
        synchronized(activationLock) { windowReady = true }
        ForegroundState.refresh()
        flushPendingActivation()
    }

    /**
     * Arguments of a second launch (or of this one, if it arrived before the
     * window): raise the window and, when the token names a session, open it.
     *
     * Before the window exists the tokens are queued instead of applied —
     * `WindowController` would have nothing to raise yet, and the frame's first
     * paint would otherwise race the navigation.
     */
    fun handleLaunchArguments(arguments: List<String>) {
        val tokens = activationTokens(arguments)
        if (tokens.isEmpty()) {
            // A bare second launch: the user just wants the window back.
            WindowController.show()
            return
        }
        // Decide *and* enqueue under one lock: the window cannot become ready
        // between the two statements any more.
        val queued = synchronized(activationLock) {
            if (!windowReady) pendingActivations += tokens
            !windowReady
        }
        if (queued) {
            AppLogger.info(TAG, "activation queued until the window exists: ${tokens.size} token(s)")
            return
        }
        deliver(tokens)
    }

    /** Applies each token, one failure at a time, without dropping the rest. */
    private fun deliver(tokens: List<String>) {
        tokens.forEach { token ->
            runCatching { Notifier.handleActivation(token) }
                .onSuccess { handled ->
                    if (!handled) AppLogger.info(TAG, "ignored launch argument: ${token.take(40)}")
                }
                .onFailure {
                    AppLogger.warning(TAG, "activation '${token.take(40)}' failed: ${it.message}")
                    CrashHandler.record(it, origin = "activation[${token.take(20)}]", fatal = false)
                }
        }
    }

    /**
     * Drains the queue, **looping until it is empty**: a token forwarded while
     * this flush is running (batched by another thread's `handleLaunchArguments`)
     * used to sit in the list until the next launch. The lock is released while
     * the tokens are applied so a slow navigation cannot block the listener
     * thread that queues the next one.
     */
    private fun flushPendingActivation() {
        while (true) {
            val queued = synchronized(activationLock) {
                if (pendingActivations.isEmpty()) {
                    emptyList()
                } else {
                    pendingActivations.toList().also { pendingActivations.clear() }
                }
            }
            if (queued.isEmpty()) return
            AppLogger.info(TAG, "flushing ${queued.size} queued activation token(s)")
            deliver(queued)
        }
    }

    /**
     * Extract activation tokens from a command line.
     *
     * Two spellings are accepted because both occur in practice:
     *  - the toast's `launch`/`arguments` string arrives as its own bare argument
     *    (`… Minis.exe minis:open/<id>`);
     *  - a script or a shortcut may pass it explicitly as `--aumid-args <token>`
     *    (or `--aumid-args=<token>`), which is what the docs and the
     *    Start-Menu shortcut example use.
     */
    fun activationTokens(arguments: List<String>): List<String> {
        val tokens = mutableListOf<String>()
        var index = 0
        while (index < arguments.size) {
            val raw = arguments[index].trim()
            when {
                raw == "--aumid-args" && index + 1 < arguments.size -> {
                    tokens += arguments[index + 1].trim().trim('"')
                    index++
                }
                raw.startsWith("--aumid-args=") -> tokens += raw.substringAfter("--aumid-args=").trim().trim('"')
                raw.startsWith("minis:") -> tokens += raw
            }
            index++
        }
        return tokens.filter { it.isNotEmpty() }
    }

    /**
     * `minis-config` changes and config-file edits go through upstream's
     * `ConfigConfirmationGate`, which asks for a notification through an injected
     * lambda. On Android that lambda is `ConfigConfirmNotifier` (a
     * NotificationManagerCompat post, which the desktop shim drops); here it is
     * the desktop notifier, so a "需要你拍板" toast carries the same caption the
     * Android notification would have shown.
     */
    private fun installConfigGateHooks() {
        runCatching {
            ConfigConfirmationGate.backgroundNotifier = { change ->
                Notifier.onPendingConfigChange(change)
            }
            ConfigConfirmationGate.cancelNotification = { id ->
                // A toast cannot be withdrawn once shown through the one-shot
                // helper (Hide() would need another process and the toast is
                // already stale). The in-app dialog is the authority; only the
                // tray balloon would linger, and Windows clears those.
                AppLogger.info(TAG, "config change $id resolved; nothing to clear on the desktop")
            }
        }.onFailure {
            AppLogger.warning(TAG, "config confirmation hook not installed: ${it.message}")
        }
    }

    /** Diagnostics line for 桌面设置 (kept here so the file lists all hooks). */
    fun describe(): String = buildString {
        append("instance=").append(SingleInstance.describe())
        append(" · tray=").append(TrayIcon.statusText())
        append(" · toast=").append(if (ToastHelper.isAvailable()) "可用" else "不可用")
    }
}
