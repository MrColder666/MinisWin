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

    /** Tokens seen before the window existed; replayed by [onWindowReady]. */
    private val pendingActivations = mutableListOf<String>()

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
        windowReady = true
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
        val ready = windowReady
        if (!ready && tokens.isNotEmpty()) {
            synchronized(pendingActivations) { pendingActivations += tokens }
            return
        }
        if (tokens.isEmpty()) {
            // A bare second launch: the user just wants the window back.
            WindowController.show()
            return
        }
        tokens.forEach { token ->
            if (!Notifier.handleActivation(token)) {
                AppLogger.info(TAG, "ignored launch argument: ${token.take(40)}")
            }
        }
    }

    private fun flushPendingActivation() {
        if (pendingActivations.isEmpty()) return
        val queued = synchronized(pendingActivations) {
            val copy = pendingActivations.toList()
            pendingActivations.clear()
            copy
        }
        queued.forEach { Notifier.handleActivation(it) }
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
