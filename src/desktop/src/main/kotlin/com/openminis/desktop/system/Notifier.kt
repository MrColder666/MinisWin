package com.openminis.desktop.system

import android.app.DesktopNotificationCenter
import com.openminis.app.MinisApp
import com.openminis.app.agent.jobs.AgentJob
import com.openminis.app.agent.jobs.AgentJobRegistry
import com.openminis.app.agent.jobs.AgentJobState
import com.openminis.app.agent.userask.PendingAsk
import com.openminis.app.agent.userask.UserAskCenter
import com.openminis.app.agent.userask.UserAskNotificationPlan
import com.openminis.app.agent.userask.UserAskSettings
import com.openminis.app.agent.userask.UserAskState
import com.openminis.app.config.confirm.ConfigConfirmationGate
import com.openminis.app.config.confirm.PendingConfigChange
import com.openminis.app.logging.AppLogger
import com.openminis.app.service.SessionActivityTracker
import com.openminis.app.service.ToolOutcome
import com.openminis.desktop.platform.AppContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * The four notification events of decision #6, delivered by the path of
 * decision #8, gated by decision #7.
 *
 * ```
 *  ① 等你回答    UserAskCenter.asks            ─┐
 *                ConfigConfirmationGate.pending ├─► Notifier.notify(kind, …)
 *  ② 回合结束    SessionActivityTracker          │        │
 *  ③ 后台任务完成 AgentJobRegistry.completions    │        ├─ 1. WinRT toast (ToastHelper)
 *  ④ 错误失败    (state FAILED / TIMEOUT / …)     │        ├─ 2. tray balloon (TrayIcon)
 *                DesktopNotificationCenter ─────┘        └─ 3. in-app banner (NotificationBanner)
 * ```
 *
 * ### Why these sources and not "one hook in NotificationManager"
 * Upstream posts its background notifications through
 * `androidx.core.app.NotificationManagerCompat`, whose desktop shim used to only
 * log (since v0.8.7 it forwards to [DesktopNotificationCenter] — see item 17 of
 * the P2 batch) — so subscribing to *that* through the framework would still miss
 * the state the click needs. The sources above are the
 * state the notifiers are derived from, which cannot miss an event and carries
 * the session id the click needs. `android.app.NotificationManager` (the shim in
 * `android/app/Notifications.kt`) is hooked as well, for anything that posts
 * there directly; the three channel ids it recognises are upstream's own
 * (`minis_user_ask` / `minis_config_confirm` / `minis_task_completed`).
 *
 * ### Decision #7 (only when the app is not in the foreground)
 * Enforced in [notify] for every source. When an ask or a pending config change
 * arrives while the user is *in* the app, it is remembered and posted the moment
 * the window loses focus ([rescan]), which is what "only when not in the
 * foreground" should feel like — not "silently dropped".
 *
 * ### Never crash the app
 * Every source is a `runCatching`-guarded coroutine on its own scope; delivery is
 * serialised on a single background thread (one PowerShell at a time, no UI
 * blocking), and any failure degrades to the next path in the chain.
 */
object Notifier {

    private const val TAG = "Notifier"

    /** Same ask/session must not toast twice inside this window. */
    private const val DEDUPE_MS = 3_000L

    /** A background-job toast suppresses the turn-end toast for the same chat. */
    private const val JOB_TO_TURN_MS = 90_000L

    /** Faster than this and the "turn" was not worth a notification. */
    private const val MIN_TURN_MS = 3_000L

    private const val BANNER_MS = 8_000L

    enum class Kind(val label: String) {
        USER_ASK("等你回答"),
        TURN_END("回合结束"),
        BACKGROUND_JOB("后台任务完成"),
        FAILURE("错误失败"),
    }

    /** What the user sees, after the fact, in 桌面设置. */
    data class Diagnostics(
        val delivered: Int = 0,
        val balloons: Int = 0,
        val banners: Int = 0,
        val suppressedForeground: Int = 0,
        val suppressedSetting: Int = 0,
        val suppressedDuplicate: Int = 0,
        val lastPath: String = "",
        val lastTitle: String = "",
        val lastToast: ToastHelper.Result? = null,
    )

    /** The in-app banner: the last resort when neither toast nor tray exists. */
    data class Banner(
        val id: Long,
        val kind: Kind,
        val title: String,
        val body: String,
        val sessionId: String?,
    )

    private val _banner = MutableStateFlow<Banner?>(null)
    val banner: StateFlow<Banner?> = _banner.asStateFlow()

    private val _diagnostics = MutableStateFlow(Diagnostics())
    val diagnostics: StateFlow<Diagnostics> = _diagnostics.asStateFlow()

    private val bannerSeq = AtomicLong()

    /** Sources: default pool, one collector each. */
    /**
     * The notification pump. v0.8.3: an unhandled failure here is no longer
     * dropped after one stderr line — [CrashHandler]'s app-wide handler records
     * it in `logs\crash-<date>.log`.
     */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CrashHandler.handler("notifier"))

    /**
     * Delivery: one thread, so two notifications can never race two
     * `powershell.exe` starts and a slow helper delays other work instead of
     * spawning threads.
     */
    private val deliveryExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "minis-notify").apply { isDaemon = true }
    }
    private val deliveryScope = CoroutineScope(SupervisorJob() + deliveryExecutor.asCoroutineDispatcher())

    private val lock = Any()

    /**
     * True only once **every** subscription below succeeded (audit A P2-15).
     *
     * The old code set this before it subscribed, so a failure half-way through
     * left a permanently half-installed notifier that could never be retried:
     * `install()` returned early on the next call and the missing sources stayed
     * missing for the life of the process.
     */
    private var installed = false

    /** Sources that are already subscribed — a retry must not double-subscribe. */
    private val installedSources = HashSet<String>()

    /** One automatic retry; a second failure is reported, not retried forever. */
    private var retryScheduled = false

    /** `kind|session|tag` → last delivery attempt. */
    private val recent = HashMap<String, Long>()

    /** Ask questions / config changes already announced (they can be re-scanned). */
    private val announcedAsks = HashMap<String, Long>()
    private val announcedConfig = HashMap<String, Long>()

    /** Last background-job toast per session, to mute the matching turn-end. */
    private val jobToasts = HashMap<String, Long>()

    private val turnStarted = HashMap<String, Long>()

    private var previousActive: Set<String> = emptySet()

    // -- Installation ----------------------------------------------------------

    /**
     * Idempotent; called once from `main()` (see `SystemIntegration`), and again
     * from the automatic retry if a source failed to subscribe.
     *
     * [installed] flips to true only after the last `collectSource`/listener in
     * this method has been registered, and each source is recorded in
     * [installedSources] so a retry resumes where the previous attempt stopped
     * instead of subscribing the working sources twice.
     */
    fun install() {
        synchronized(lock) {
            if (installed) return
        }
        AppLogger.info(TAG, "installing notification sources")
        var failures = 0

        /** Registers one source; a failure is counted and can be retried later. */
        fun subscribe(name: String, block: () -> Unit) {
            synchronized(lock) {
                if (name in installedSources) return
            }
            runCatching(block)
                .onSuccess {
                    synchronized(lock) { installedSources += name }
                    AppLogger.info(TAG, "source '$name' subscribed")
                }
                .onFailure {
                    failures++
                    AppLogger.warning(TAG, "source '$name' could not be subscribed: ${it.message}")
                    CrashHandler.record(it, origin = "notifier[$name]", fatal = false)
                }
        }

        subscribe("user-ask") {
            collectSource("user-ask") {
                UserAskCenter.asks.collect { asks ->
                    for (ask in asks.values) {
                        if (ask.state != UserAskState.PENDING) {
                            forgetAsk(ask.requestId)
                            continue
                        }
                        announceAsk(ask)
                    }
                }
            }
        }

        subscribe("config-confirm") {
            collectSource("config-confirm") {
                ConfigConfirmationGate.pending.collect { change ->
                    if (change != null) announceConfig(change)
                }
            }
        }

        subscribe("activity") {
            collectSource("activity") {
                SessionActivityTracker.activeSessions.collect { now ->
                    val ended = previousActive - now
                    for (sessionId in ended) {
                        val startedAt = turnStarted.remove(sessionId)
                        val duration = if (startedAt == null) Long.MAX_VALUE else System.currentTimeMillis() - startedAt
                        if (duration >= MIN_TURN_MS) onTurnEnded(sessionId)
                    }
                    for (sessionId in now - previousActive) turnStarted[sessionId] = System.currentTimeMillis()
                    previousActive = now
                }
            }
        }

        subscribe("agent-jobs") {
            collectSource("agent-jobs") {
                AgentJobRegistry.completions.collect { completion ->
                    val job = runCatching { AgentJobRegistry.jobs.value[completion.jobId] }.getOrNull()
                    when (completion.state) {
                        AgentJobState.DONE -> onJobFinished(job)
                        AgentJobState.FAILED, AgentJobState.TIMEOUT -> onJobFailed(job, completion.state)
                        else -> Unit
                    }
                }
            }
        }

        subscribe("notification-center") {
            // Whatever still posts through android.app.NotificationManager (and,
            // since v0.8.7, through NotificationManagerCompat — see
            // androidx/core/app/NotificationManagerCompat, which now forwards
            // here instead of only logging).
            DesktopNotificationCenter.addItemListener { item ->
                val kind = classify(item)
                val sessionId = item.sessionId
                notify(
                    kind = kind,
                    title = item.title?.toString()?.takeIf { it.isNotBlank() } ?: kind.label,
                    body = item.text?.toString().orEmpty(),
                    sessionId = sessionId,
                    tag = item.tag,
                )
            }
        }

        subscribe("foreground") {
            // #7 in the other direction: post what arrived while the user was reading.
            collectSource("foreground") {
                ForegroundState.changes.collect { foreground ->
                    if (!foreground) rescan()
                }
            }
        }

        subscribe("work-finished") {
            // A run that ends through the service contract (a scheduled task does)
            // also counts as a finished turn; the dedupe window folds it into the
            // tracker's own 回合结束 for the same session.
            com.openminis.app.service.AgentForegroundService.onWorkFinished = {
                val sessionId = runCatching { SessionActivityTracker.currentSessionId.value }.getOrNull()
                if (sessionId != null) onTurnEnded(sessionId)
            }
        }

        // Only now is the notifier complete: every source above either subscribed
        // or was counted as a failure.
        val complete = synchronized(lock) {
            if (failures == 0) installed = true
            installed
        }
        if (complete) {
            AppLogger.info(TAG, "all ${installedSources.size} notification source(s) installed")
        } else {
            AppLogger.warning(
                TAG,
                "$failures notification source(s) failed to subscribe; install() will be retried",
            )
            scheduleInstallRetry()
        }
    }

    /**
     * One retry, 3 s later — long enough for whatever was still starting (the app
     * object, the database, the coroutine dispatcher) to be ready. A second
     * failure is logged and left alone: retrying forever would spam the log and
     * cannot fix a missing class.
     */
    private fun scheduleInstallRetry() {
        synchronized(lock) {
            if (retryScheduled) return
            retryScheduled = true
        }
        scope.launch {
            delay(3_000)
            AppLogger.info(TAG, "retrying notification source installation")
            runCatching { install() }.onFailure {
                AppLogger.warning(TAG, "notifier retry failed: ${it.message}")
            }
        }
    }

    private fun collectSource(name: String, block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }.onFailure {
                AppLogger.warning(TAG, "source '$name' ended: ${it.message}")
            }
        }
    }

    // -- Event adapters --------------------------------------------------------

    private fun announceAsk(ask: PendingAsk) {
        val index = ask.currentIndex.coerceAtLeast(0)
        if (index >= ask.questions.size) return
        val key = "${ask.requestId}#$index"
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val seen = announcedAsks[key]
            if (seen != null && now - seen < JOB_TO_TURN_MS * 10) return
        }
        // The upstream per-tool switch ("在后台提醒") still wins: turning it off
        // in Agent tools means no toast from the desktop either.
        val upstreamEnabled = runCatching { UserAskSettings.notifyInBackground(AppContext) }.getOrDefault(true)
        if (!upstreamEnabled) {
            AppLogger.info(TAG, "ask ${ask.requestId.take(8)}: 后台提醒 is off in agent tool settings")
            return
        }
        val body = runCatching { UserAskNotificationPlan.body(ask, index) }.getOrDefault("")
        val title = ask.sessionTitle?.takeIf { it.isNotBlank() } ?: Kind.USER_ASK.label
        val accepted = notify(
            kind = Kind.USER_ASK,
            title = title,
            body = body.ifBlank { "有一个问题在等你回答。" },
            sessionId = ask.sessionId,
            tag = "ask-${ask.requestId.take(8)}",
        )
        // Only remember the ones actually sent: a question that arrived while the
        // window was in front is re-tried on the background transition (rescan).
        if (accepted) synchronized(lock) { announcedAsks[key] = now }
    }

    private fun forgetAsk(requestId: String) {
        synchronized(lock) {
            announcedAsks.keys.removeAll { it.startsWith("$requestId#") }
        }
    }

    private fun announceConfig(change: PendingConfigChange) {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val seen = announcedConfig[change.id]
            if (seen != null && now - seen < JOB_TO_TURN_MS * 10) return
        }
        val caption = change.caption?.trim().orEmpty()
        val body = caption.ifBlank {
            if (change.items.size > 1) "有 ${change.items.size} 项配置改动等待你确认。" else "有一项配置改动等待你确认。"
        }
        val accepted = notify(
            kind = Kind.USER_ASK,
            title = "需要你拍板",
            body = body,
            sessionId = null,
            tag = "config-${change.id.take(8)}",
        )
        if (accepted) synchronized(lock) { announcedConfig[change.id] = now }
    }

    /**
     * Upstream's `ConfigConfirmationGate.backgroundNotifier` — the "a
     * `minis-config` change is waiting for approval" path. Installed by
     * [SystemIntegration]; returns true when the change was handed to the
     * delivery chain so the gate's own once-per-id bookkeeping stays correct.
     */
    fun onPendingConfigChange(change: PendingConfigChange): Boolean {
        if (!DesktopSettings.current().allows(Kind.USER_ASK)) return false
        announceConfig(change)
        return true
    }

    private fun onTurnEnded(sessionId: String) {
        if (sessionId.startsWith("__new__")) return
        val failed = runCatching {
            SessionActivityTracker.lastToolOutcome.value == ToolOutcome.Error
        }.getOrDefault(false)
        deliveryScope.launch {
            val title = sessionTitle(sessionId)
            val excerpt = runCatching { SessionActivityTracker.lastReplyExcerpt.value }.getOrNull()
            if (failed) {
                notify(
                    kind = Kind.FAILURE,
                    title = title ?: Kind.FAILURE.label,
                    body = "这一回合以错误结束。打开对话查看详情。",
                    sessionId = sessionId,
                    tag = "turn-$sessionId",
                )
            } else {
                notify(
                    kind = Kind.TURN_END,
                    title = title ?: Kind.TURN_END.label,
                    body = excerpt?.takeIf { it.isNotBlank() } ?: "回复已完成。",
                    sessionId = sessionId,
                    tag = "turn-$sessionId",
                )
            }
        }
    }

    private fun onJobFinished(job: AgentJob?) {
        val sessionId = jobSessionId(job)
        markJobToast(sessionId)
        notify(
            kind = Kind.BACKGROUND_JOB,
            title = job?.title?.takeIf { it.isNotBlank() } ?: "后台任务完成",
            body = "后台任务已完成。",
            sessionId = sessionId,
            tag = "job-${job?.id?.take(8) ?: "x"}",
        )
    }

    private fun onJobFailed(job: AgentJob?, state: AgentJobState) {
        val sessionId = jobSessionId(job)
        markJobToast(sessionId)
        notify(
            kind = Kind.FAILURE,
            title = job?.title?.takeIf { it.isNotBlank() } ?: "后台任务失败",
            body = when (state) {
                AgentJobState.TIMEOUT -> "后台任务超时被中断。"
                else -> "后台任务以失败结束。"
            },
            sessionId = sessionId,
            tag = "jobfail-${job?.id?.take(8) ?: "x"}",
        )
    }

    private fun jobSessionId(job: AgentJob?): String? =
        job?.runSessionId ?: job?.target?.parentSessionIdOrNull

    private fun markJobToast(sessionId: String?) {
        if (sessionId == null) return
        synchronized(lock) { jobToasts[sessionId] = System.currentTimeMillis() }
    }

    private fun classify(item: DesktopNotificationCenter.Item): Kind = when {
        item.channelId == "minis_user_ask" || item.tag?.startsWith("user-ask-") == true -> Kind.USER_ASK
        item.channelId == "minis_config_confirm" -> Kind.USER_ASK
        item.channelId == "minis_task_completed" -> Kind.BACKGROUND_JOB
        else -> Kind.BACKGROUND_JOB
    }

    /**
     * The app just went to the background: post the questions / approvals that
     * arrived while it was in the foreground (and were therefore suppressed).
     */
    private fun rescan() {
        launch("rescan") {
            runCatching {
                for (ask in UserAskCenter.asks.value.values) {
                    if (ask.state == UserAskState.PENDING) announceAsk(ask)
                }
            }
            runCatching {
                ConfigConfirmationGate.pending.value?.let { announceConfig(it) }
            }
        }
    }

    private fun launch(what: String, block: suspend () -> Unit) {
        scope.launch {
            runCatching { block() }.onFailure { AppLogger.warning(TAG, "$what failed: ${it.message}") }
        }
    }

    // -- Delivery --------------------------------------------------------------

    /**
     * The one entry point every source uses. Returns **true when the notice was
     * accepted for delivery** (false when a setting, the foreground gate or the
     * de-dupe window suppressed it) — the ask/config adapters use that to decide
     * whether to remember it as announced, so a suppressed question is retried
     * on the next background transition.
     *
     * [force] bypasses the settings/foreground gates and is used only by the
     * "测试通知" button.
     */
    fun notify(
        kind: Kind,
        title: String,
        body: String,
        sessionId: String?,
        tag: String? = null,
        force: Boolean = false,
    ): Boolean {
        val config = DesktopSettings.current()
        if (!force) {
            if (!config.allows(kind)) {
                bump { it.copy(suppressedSetting = it.suppressedSetting + 1) }
                return false
            }
            if (config.notifyOnlyWhenAway && ForegroundState.isForeground()) {
                // Expected and frequent: the user is looking at the app.
                bump { it.copy(suppressedForeground = it.suppressedForeground + 1) }
                return false
            }
        }
        val safeTitle = title.trim().ifBlank { kind.label }.take(120)
        val safeBody = body.trim().take(600)
        val key = "$kind|${sessionId ?: ""}|${tag ?: safeTitle}"
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val last = recent[key]
            if (!force && last != null && now - last < DEDUPE_MS) {
                bump { it.copy(suppressedDuplicate = it.suppressedDuplicate + 1) }
                return false
            }
            if (kind == Kind.TURN_END && sessionId != null) {
                val job = jobToasts[sessionId]
                if (job != null && now - job < JOB_TO_TURN_MS) {
                    bump { it.copy(suppressedDuplicate = it.suppressedDuplicate + 1) }
                    return false
                }
            }
            recent[key] = now
            // Keep the bookkeeping maps from growing without bound in a
            // long-running process (a tray app can live for weeks).
            if (recent.size > 400) {
                val cutoff = now - 10 * 60_000L
                recent.entries.removeAll { it.value < cutoff }
            }
        }
        deliveryScope.launch { deliver(kind, safeTitle, safeBody, sessionId, tag) }
        return true
    }

    private fun deliver(kind: Kind, title: String, body: String, sessionId: String?, tag: String?) {
        val config = DesktopSettings.current()

        // 1. WinRT toast + AUMID shortcut
        if (config.toastEnabled && ToastHelper.isAvailable()) {
            val result = ToastHelper.postBlocking(
                ToastHelper.Toast(
                    title = title,
                    body = body,
                    launch = openArgument(sessionId),
                    tag = toastTag(kind, sessionId),
                    buttons = buttons(sessionId),
                ),
            )
            if (result.posted) {
                bump {
                    it.copy(
                        delivered = it.delivered + 1,
                        lastPath = "toast",
                        lastTitle = title,
                        lastToast = result,
                    )
                }
                AppLogger.info(TAG, "[$kind] toast: $title")
                return
            }
            AppLogger.info(TAG, "[$kind] toast unavailable (${result.outcome}: ${result.detail}) -> tray balloon")
            bump { it.copy(lastToast = result) }
        } else if (!config.toastEnabled) {
            AppLogger.info(TAG, "[$kind] toast disabled in 桌面设置 -> tray balloon")
        }

        // 2. tray balloon (AWT)
        if (TrayIcon.showBalloon(title, body, kind)) {
            bump { it.copy(delivered = it.delivered + 1, balloons = it.balloons + 1, lastPath = "balloon", lastTitle = title) }
            return
        }

        // 3. in-app banner
        showBanner(kind, title, body, sessionId)
        bump { it.copy(delivered = it.delivered + 1, banners = it.banners + 1, lastPath = "banner", lastTitle = title) }
    }

    private fun bump(transform: (Diagnostics) -> Diagnostics) {
        _diagnostics.value = transform(_diagnostics.value)
    }

    /** The in-app banner, also used directly when the window is hidden to the tray. */
    fun showBanner(kind: Kind, title: String, body: String, sessionId: String?) {
        val banner = Banner(bannerSeq.incrementAndGet(), kind, title, body, sessionId)
        _banner.value = banner
        scope.launch {
            delay(BANNER_MS)
            if (_banner.value?.id == banner.id) _banner.value = null
        }
    }

    fun dismissBanner() {
        _banner.value = null
    }

    /**
     * Toast argument grammar. It travels as a *command-line argument*: when the
     * app is already running Windows has no way to wake it (an unpackaged app has
     * no COM activator), so clicking a toast starts a second process with this
     * string, and `SingleInstance` forwards it to the running one.
     */
    fun openArgument(sessionId: String?): String =
        if (sessionId.isNullOrBlank()) "minis:show" else "minis:open/$sessionId"

    fun ignoreArgument(sessionId: String?): String =
        if (sessionId.isNullOrBlank()) "minis:dismiss" else "minis:ignore/$sessionId"

    private fun buttons(sessionId: String?): List<ToastHelper.Button> = listOf(
        ToastHelper.Button("前往对话", openArgument(sessionId)),
        ToastHelper.Button("忽略", ignoreArgument(sessionId)),
    )

    /** `tag` must be ≤16 alphanumerics for the Windows toast API. */
    private fun toastTag(kind: Kind, sessionId: String?): String {
        val prefix = when (kind) {
            Kind.USER_ASK -> "a"
            Kind.TURN_END -> "t"
            Kind.BACKGROUND_JOB -> "j"
            Kind.FAILURE -> "f"
        }
        val hash = (sessionId ?: kind.name).hashCode().toUInt().toString(36)
        return prefix + hash
    }

    // -- Activation ------------------------------------------------------------

    /**
     * Handle one activation token (from the launch arguments of this process or
     * forwarded by a second instance). Returns true when it was understood.
     *
     * Tokens:
     *  - `minis:open/<sessionId>`  → raise the window and open that conversation
     *  - `minis:ignore/<sessionId>`→ the toast's 忽略 button: nothing to do
     *  - `minis:show`              → raise the window
     *  - `minis:settings`          → open 桌面设置
     */
    fun handleActivation(raw: String): Boolean {
        val token = raw.trim().trim('"')
        if (!token.startsWith("minis:")) return false
        AppLogger.info(TAG, "activation: $token")
        return when {
            token.startsWith("minis:open/") -> {
                val sessionId = token.removePrefix("minis:open/").trim('/').trim()
                WindowController.show()
                if (sessionId.isNotEmpty()) WindowController.openSession(sessionId)
                true
            }
            token.startsWith("minis:ignore/") -> {
                AppLogger.info(TAG, "toast dismissed for ${token.removePrefix("minis:ignore/")}")
                true
            }
            token == "minis:dismiss" -> true
            token == "minis:show" -> {
                WindowController.show()
                true
            }
            token == "minis:settings" || token == "minis:desktop-settings" -> {
                DesktopSettingsWindow.open()
                true
            }
            else -> false
        }
    }

    /** "测试通知" in 桌面设置, so the whole chain can be checked on a real machine. */
    fun test() {
        notify(
            kind = Kind.BACKGROUND_JOB,
            title = "Minis 测试通知",
            body = "如果你看到这条，WinRT toast（或它的回退路径）是通的。",
            sessionId = null,
            tag = "selftest",
            force = true,
        )
    }

    // -- Small helpers ---------------------------------------------------------

    private suspend fun sessionTitle(sessionId: String): String? = withTimeoutOrNull(1_500) {
        runCatching {
            MinisApp.chatRepository.dao.getSession(sessionId)?.title?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }
}
