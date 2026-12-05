package com.openminis.app.offload

import android.content.Context
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Manages offload permissions for privacy-sensitive agent tools.
 *
 * Ported from upstream `offload/OffloadPermissionManager` with the storage layer
 * swapped: upstream persists levels in SharedPreferences, the desktop build keeps
 * them in memory (per process), which is what a single-user desktop session needs
 * and keeps this unit free of Android storage.
 *
 * Everything else is the upstream contract the UI drives:
 *  - [toolRegistry] declares each tool's category + default level;
 *  - [getLevel] / [setLevel] / [resetAll] back the Permissions settings screen;
 *  - [checkPermission] suspends on [pendingRequest] until the user answers
 *    ([respondToRequest]), bounded by [DECISION_TIMEOUT_MS];
 *  - [requestAndroidPermission] / [requestSettingsGate] let the chat screen drive
 *    the system-permission and "go to settings" flows, bounded by their own timeouts.
 */
object OffloadPermissionManager {

    enum class PermissionLevel {
        BYPASS,      // Always allowed
        ASK_ONCE,    // Ask once per session
        NOT_ALLOWED, // Always denied
    }

    data class PermissionRequest(
        val toolName: String,
        val toolTitle: String,
        val description: String,
        val sessionId: String,
    )

    enum class PermissionCategory(val displayName: String) {
        PRIVACY("Privacy"),
        MEDIA("Media"),
        SYSTEM("System"),

        /** Privileged automation CLIs (Shizuku binder / Accessibility service). */
        INTEGRATIONS("Integrations"),
    }

    data class ToolPermissionInfo(
        val toolName: String,
        val displayName: String,
        val category: PermissionCategory,
        val defaultLevel: PermissionLevel,
        /**
         * Mirrors iOS `OffloadCommandInfo.showInSettings`. When false the tool is
         * registered (so the dialog/check pipeline recognises its name) but hidden
         * from the Permissions settings page.
         */
        val showInSettings: Boolean = true,
    )

    /**
     * Registry of all tools and their permission categories. Defaults are BYPASS
     * across the board to mirror iOS — the user opted into running an agent app,
     * so background access is permitted unless they downgrade an entry. Tools
     * omitted from this registry fall through to BYPASS via [getLevel].
     */
    val toolRegistry: List<ToolPermissionInfo> = listOf(
        // Privacy — user-configurable, visible in Settings.
        ToolPermissionInfo("calendar", "Calendar", PermissionCategory.PRIVACY, PermissionLevel.BYPASS),
        ToolPermissionInfo("location", "Location", PermissionCategory.PRIVACY, PermissionLevel.BYPASS),
        ToolPermissionInfo("clipboard", "Clipboard", PermissionCategory.PRIVACY, PermissionLevel.BYPASS),
        ToolPermissionInfo("contacts", "Contacts", PermissionCategory.PRIVACY, PermissionLevel.BYPASS),
        ToolPermissionInfo("photos", "Photos", PermissionCategory.PRIVACY, PermissionLevel.BYPASS),
        // Media — no personal data, hidden from Settings.
        ToolPermissionInfo("speak", "Text-to-Speech", PermissionCategory.MEDIA, PermissionLevel.BYPASS, showInSettings = false),
        ToolPermissionInfo("media_player", "Media Player", PermissionCategory.MEDIA, PermissionLevel.BYPASS, showInSettings = false),
        ToolPermissionInfo("speech_recognition", "Speech Recognition", PermissionCategory.MEDIA, PermissionLevel.BYPASS, showInSettings = false),
        // System — no personal data, hidden from Settings.
        ToolPermissionInfo("alarm", "Alarms & Timers", PermissionCategory.SYSTEM, PermissionLevel.BYPASS, showInSettings = false),
        ToolPermissionInfo("weather", "Weather", PermissionCategory.SYSTEM, PermissionLevel.BYPASS, showInSettings = false),
        ToolPermissionInfo("notification", "Notifications", PermissionCategory.SYSTEM, PermissionLevel.BYPASS, showInSettings = false),
        ToolPermissionInfo("device_info", "Device Info", PermissionCategory.SYSTEM, PermissionLevel.BYPASS, showInSettings = false),
        // Integrations — opt-in by default: these tools drive other apps and read
        // on-screen content, so the safe posture is NOT_ALLOWED until the user
        // picks otherwise.
        ToolPermissionInfo("a11y_cli", "android-a11y-cli", PermissionCategory.INTEGRATIONS, PermissionLevel.NOT_ALLOWED),
        ToolPermissionInfo("shizuku_cli", "android-shizuku-cli", PermissionCategory.INTEGRATIONS, PermissionLevel.NOT_ALLOWED),
    )

    /**
     * Stable session id used by offload workers that call [checkPermission] from
     * a worker thread with no chat session: one process-lifetime grant slot.
     */
    const val OFFLOAD_GLOBAL_SESSION_ID = "offload-global"

    /** Overridden levels; anything absent uses the registry default. */
    private val levels = mutableMapOf<String, PermissionLevel>()

    /** Session-scoped grants for ASK_ONCE tools ("Allow in this session"). */
    private val sessionGrants = mutableMapOf<String, MutableSet<String>>()

    /** Session-scoped denials ("Deny in this session"). */
    private val sessionDenials = mutableMapOf<String, MutableSet<String>>()

    private val _pendingRequest = MutableStateFlow<PermissionRequest?>(null)
    val pendingRequest: StateFlow<PermissionRequest?> = _pendingRequest.asStateFlow()

    @Volatile
    private var pendingContinuation: kotlin.coroutines.Continuation<Response>? = null

    /**
     * [GH #453] Longest a caller waits for the user to answer one of the in-app
     * dialogs, and, separately, for its turn when another request is showing.
     * A timed-out call answers like a denial, without recording a session denial.
     */
    const val DECISION_TIMEOUT_MS: Long = 5 * 60_000L

    /** One dialog of each kind at a time; queued callers wait (bounded). */
    private val permissionDialogTurn = Mutex()
    private val settingsGateTurn = Mutex()

    private const val TAG = "OffloadPermission"

    // -- Android-style runtime permission request ----------------------------

    /** Result of a runtime permission or settings-gate flow. */
    enum class AndroidPermissionResult { GRANTED, DENIED, TIMEOUT }

    const val SYSTEM_DIALOG_TIMEOUT_MS: Long = 120_000L
    const val SETTINGS_GATE_TIMEOUT_MS: Long = 120_000L

    data class AndroidPermissionRequest(val permissions: List<String>)

    private val _pendingAndroidPermission = MutableStateFlow<AndroidPermissionRequest?>(null)
    val pendingAndroidPermission: StateFlow<AndroidPermissionRequest?> = _pendingAndroidPermission.asStateFlow()

    private var androidPermissionContinuation: kotlin.coroutines.Continuation<AndroidPermissionResult>? = null

    /**
     * Ask the UI layer to drive the runtime-permission flow for [permissions].
     * Suspends until [respondToAndroidPermission] or [SYSTEM_DIALOG_TIMEOUT_MS].
     */
    suspend fun requestAndroidPermission(permissions: List<String>): AndroidPermissionResult {
        val timed = withTimeoutOrNull(SYSTEM_DIALOG_TIMEOUT_MS) {
            suspendCancellableCoroutine<AndroidPermissionResult> { cont ->
                androidPermissionContinuation = cont
                _pendingAndroidPermission.value = AndroidPermissionRequest(permissions)
                cont.invokeOnCancellation {
                    _pendingAndroidPermission.value = null
                    androidPermissionContinuation = null
                }
            }
        }
        if (timed == null) {
            _pendingAndroidPermission.value = null
            androidPermissionContinuation = null
            return AndroidPermissionResult.TIMEOUT
        }
        return timed
    }

    /** Called from UI after the system permission dialog returns. */
    fun respondToAndroidPermission(result: AndroidPermissionResult) {
        _pendingAndroidPermission.value = null
        androidPermissionContinuation?.resume(result)
        androidPermissionContinuation = null
    }

    /** Overload for callers that only have a granted/denied bool. */
    fun respondToAndroidPermission(granted: Boolean) =
        respondToAndroidPermission(
            if (granted) AndroidPermissionResult.GRANTED else AndroidPermissionResult.DENIED,
        )

    // -- In-app "go to settings" gate ----------------------------------------

    /**
     * Describes a gate the standard dialog cannot resolve: the permission was
     * permanently denied, or the capability needs a trip to a settings page.
     */
    data class SettingsGateRequest(
        /** Stable id for the gate (e.g. "POST_NOTIFICATIONS"). */
        val id: String,
        /** Title shown in the in-app dialog. */
        val title: String,
        /** Body shown in the in-app dialog. */
        val message: String,
        /** Action used to open the appropriate settings page. */
        val settingsAction: String,
        /** Set when the target page is "Application details" (`package:` URI). */
        val requiresPackageUri: Boolean,
        val positiveLabel: String = "Open Settings",
        val negativeLabel: String = "Cancel",
    )

    /** What the UI decided after the dialog closed. */
    enum class SettingsGateDecision { OPEN, CANCEL }

    private val _pendingSettingsGate = MutableStateFlow<SettingsGateRequest?>(null)
    val pendingSettingsGate: StateFlow<SettingsGateRequest?> = _pendingSettingsGate.asStateFlow()

    @Volatile
    private var settingsGateContinuation: kotlin.coroutines.Continuation<SettingsGateDecision>? = null
    private val settingsGateLock = Any()

    /** Acquire [turn] within [DECISION_TIMEOUT_MS]; false when the wait ran out. */
    private suspend fun lockWithin(turn: Mutex): Boolean =
        withTimeoutOrNull(DECISION_TIMEOUT_MS) { turn.lock(); true } == true

    private fun timedOut(what: String) {
        runCatching {
            com.openminis.app.logging.AppLogger.warning(
                TAG,
                "[GH453] $what within ${DECISION_TIMEOUT_MS / 1000}s; answering as not granted",
            )
        }
    }

    /**
     * Show an in-app dialog explaining why a settings trip is needed, then (if the
     * user accepts) poll [check] for up to [SETTINGS_GATE_TIMEOUT_MS].
     *
     * @return GRANTED when [check] succeeds, DENIED when the user cancels,
     * TIMEOUT when the user accepts but never completes the grant.
     */
    suspend fun requestSettingsGate(
        request: SettingsGateRequest,
        check: () -> Boolean,
    ): AndroidPermissionResult {
        if (!lockWithin(settingsGateTurn)) {
            timedOut("settings gate '${request.id}': no turn")
            return AndroidPermissionResult.TIMEOUT
        }
        // Held through the trip below, so a queued request for the same
        // capability sees the grant instead of a second dialog.
        try {
            if (check()) return AndroidPermissionResult.GRANTED
            return settingsGateLocked(request, check)
        } finally {
            settingsGateTurn.unlock()
        }
    }

    private suspend fun settingsGateLocked(
        request: SettingsGateRequest,
        check: () -> Boolean,
    ): AndroidPermissionResult {
        val decision = withTimeoutOrNull(DECISION_TIMEOUT_MS) {
            suspendCancellableCoroutine<SettingsGateDecision> { cont ->
                synchronized(settingsGateLock) {
                    settingsGateContinuation = cont
                    _pendingSettingsGate.value = request
                }
                cont.invokeOnCancellation {
                    synchronized(settingsGateLock) {
                        if (_pendingSettingsGate.value === request) _pendingSettingsGate.value = null
                        settingsGateContinuation = null
                    }
                }
            }
        }
        if (decision == null) {
            timedOut("settings gate '${request.id}': not answered")
            return AndroidPermissionResult.TIMEOUT
        }
        if (decision == SettingsGateDecision.CANCEL) return AndroidPermissionResult.DENIED

        val granted = withTimeoutOrNull(SETTINGS_GATE_TIMEOUT_MS) {
            while (true) {
                if (check()) return@withTimeoutOrNull true
                delay(500L)
            }
            @Suppress("UNREACHABLE_CODE") false
        }
        return if (granted == true) AndroidPermissionResult.GRANTED else AndroidPermissionResult.TIMEOUT
    }

    /**
     * Poll [check] every [intervalMs] for up to [timeoutMs] after a DENIED result
     * from [requestAndroidPermission]. Catches the grant-propagation race: the
     * dialog returned before the OS fully committed the grant.
     */
    suspend fun pollForPermissionGrant(
        check: () -> Boolean,
        timeoutMs: Long = 5_000L,
        intervalMs: Long = 500L,
    ): Boolean {
        val granted = withTimeoutOrNull(timeoutMs) {
            while (true) {
                if (check()) return@withTimeoutOrNull true
                delay(intervalMs)
            }
            @Suppress("UNREACHABLE_CODE") false
        }
        return granted == true
    }

    /**
     * Called from UI after the in-app settings dialog for [request] closes.
     * Returns false, and does nothing, when [request] is no longer pending (its
     * answer must never resume a different gate's continuation).
     */
    fun respondToSettingsGate(request: SettingsGateRequest, decision: SettingsGateDecision): Boolean {
        val cont = synchronized(settingsGateLock) {
            if (_pendingSettingsGate.value !== request) return false
            _pendingSettingsGate.value = null
            settingsGateContinuation.also { settingsGateContinuation = null }
        }
        cont?.resume(decision)
        return true
    }

    // -- "Have we asked before?" bookkeeping ---------------------------------

    /** Permissions this process has already requested (upstream: SharedPreferences). */
    private val askedPermissions = mutableSetOf<String>()

    fun hasAskedForPermission(context: Context, permission: String): Boolean =
        synchronized(askedPermissions) { permission in askedPermissions }

    fun markPermissionAsked(context: Context, permission: String) {
        synchronized(askedPermissions) { askedPermissions.add(permission) }
    }

    /** Upstream loads its SharedPreferences here; the desktop keeps state in memory. */
    fun init(context: Context) {
        // Nothing to load: levels and grants live in this object for the session.
    }

    fun getLevel(toolName: String): PermissionLevel {
        val info = toolRegistry.find { it.toolName == toolName }
            ?: return PermissionLevel.BYPASS // Unknown tools are bypassed
        return levels[toolName] ?: info.defaultLevel
    }

    fun setLevel(toolName: String, level: PermissionLevel) {
        levels[toolName] = level
    }

    fun resetAll() {
        levels.clear()
    }

    /** Dialog response shape (see [Response]). */
    enum class Response { ALLOW_SESSION, ALLOW_ONCE, DENY_SESSION }

    /**
     * Check permission for a tool in the given session. For ASK_ONCE this
     * suspends until the user answers via the dialog. @return true if allowed.
     */
    suspend fun checkPermission(toolName: String, toolTitle: String, sessionId: String): Boolean {
        return when (getLevel(toolName)) {
            PermissionLevel.BYPASS -> true
            PermissionLevel.NOT_ALLOWED -> false
            PermissionLevel.ASK_ONCE -> {
                // A prior "Deny in this session" short-circuits before any dialog
                // so the agent cannot keep nagging the user.
                synchronized(sessionGrants) {
                    if (toolName in sessionDenials.getOrPut(sessionId) { mutableSetOf() }) return false
                    if (toolName in sessionGrants.getOrPut(sessionId) { mutableSetOf() }) return true
                }

                val info = toolRegistry.find { it.toolName == toolName }
                if (!lockWithin(permissionDialogTurn)) {
                    timedOut("permission dialog for '$toolName': no turn")
                    return false
                }
                try {
                    // A dialog answered while this call queued may already have
                    // decided for it.
                    synchronized(sessionGrants) {
                        if (toolName in sessionDenials.getOrPut(sessionId) { mutableSetOf() }) return false
                        if (toolName in sessionGrants.getOrPut(sessionId) { mutableSetOf() }) return true
                    }
                    val response = withTimeoutOrNull(DECISION_TIMEOUT_MS) {
                        suspendCancellableCoroutine<Response> { cont ->
                            pendingContinuation = cont
                            _pendingRequest.value = PermissionRequest(
                                toolName = toolName,
                                toolTitle = toolTitle,
                                description = "Allow ${info?.displayName ?: toolName} access?",
                                sessionId = sessionId,
                            )
                            cont.invokeOnCancellation {
                                _pendingRequest.value = null
                                pendingContinuation = null
                            }
                        }
                    }
                    when (response) {
                        null -> {
                            timedOut("permission dialog for '$toolName': not answered")
                            false
                        }
                        Response.ALLOW_SESSION -> {
                            synchronized(sessionGrants) {
                                sessionGrants.getOrPut(sessionId) { mutableSetOf() }.add(toolName)
                            }
                            true
                        }
                        Response.ALLOW_ONCE -> true // no caching; the next call re-prompts
                        Response.DENY_SESSION -> {
                            synchronized(sessionGrants) {
                                sessionDenials.getOrPut(sessionId) { mutableSetOf() }.add(toolName)
                            }
                            false
                        }
                    }
                } finally {
                    permissionDialogTurn.unlock()
                }
            }
        }
    }

    /** Called from UI when the user responds to the permission dialog. */
    fun respondToRequest(response: Response) {
        _pendingRequest.value = null
        pendingContinuation?.resume(response)
        pendingContinuation = null
    }

    /** Clear session grants AND denials (call when a session ends). */
    fun clearSessionGrants(sessionId: String) {
        synchronized(sessionGrants) {
            sessionGrants.remove(sessionId)
            sessionDenials.remove(sessionId)
        }
    }
}
