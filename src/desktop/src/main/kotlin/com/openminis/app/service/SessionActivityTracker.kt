package com.openminis.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Desktop replacement for upstream `service/SessionActivityTracker`.
 *
 * Upstream's job is twofold: publish "which chats are doing work" to the UI, and
 * drive an Android foreground service / floating overlay / notification from the
 * same state. Only the first half exists on Windows, so this is the whole tracker
 * without the service plumbing (no Context, no notification, no overlay tasks):
 *
 *  - [activeSessions]      — at least one `streamJob` is in flight;
 *  - [presentSessions]     — the user is sitting in a chat (upstream T166);
 *  - [scheduledSessions]   — a scheduled task keeps the chat active between fires;
 *  - [processingSessions]  — the union the composer's Stop, the list spinner and
 *    the debug `isRunning` read.
 *
 * All state is in memory and dies with the process, exactly like upstream's flows.
 */
object SessionActivityTracker {

    private const val TAG = "SessionTracker"

    /** Upstream truncates the overlay's reply excerpt to this many characters. */
    private const val REPLY_EXCERPT_MAX = 72

    private val _activeSessions = MutableStateFlow<Set<String>>(emptySet())
    val activeSessions: StateFlow<Set<String>> = _activeSessions.asStateFlow()

    private val _presentSessions = MutableStateFlow<Set<String>>(emptySet())
    val presentSessions: StateFlow<Set<String>> = _presentSessions.asStateFlow()

    private val _scheduledSessions = MutableStateFlow<Set<String>>(emptySet())
    val scheduledSessions: StateFlow<Set<String>> = _scheduledSessions.asStateFlow()

    private val _processingSessions = MutableStateFlow<Set<String>>(emptySet())
    val processingSessions: StateFlow<Set<String>> = _processingSessions.asStateFlow()

    /**
     * "This chat is processing": its own loop is running or one of its scheduled
     * tasks is still due.
     *
     * Upstream also unions `AgentJobRegistry.parentsWithAgentWork` (sub agents
     * working for the chat) through a collector. The registry is consulted
     * lazily here instead, which keeps this unit free of the agent-job layer and
     * cannot go stale.
     */
    fun isProcessing(sessionId: String): Boolean =
        sessionId in _activeSessions.value || sessionId in _scheduledSessions.value ||
            runCatching { com.openminis.app.agent.jobs.AgentJobRegistry.hasAgentWork(sessionId) }
                .getOrDefault(false)

    private fun publishProcessing() {
        _processingSessions.value = _activeSessions.value + _scheduledSessions.value
    }

    // -- Live status published to the UI --------------------------------------

    private val _currentToolStatus = MutableStateFlow("Idle")
    val currentToolStatus: StateFlow<String> = _currentToolStatus.asStateFlow()

    private val _currentToolName = MutableStateFlow<String?>(null)
    val currentToolName: StateFlow<String?> = _currentToolName.asStateFlow()

    private val _currentToolTitle = MutableStateFlow<String?>(null)
    val currentToolTitle: StateFlow<String?> = _currentToolTitle.asStateFlow()

    private val _isToolRunning = MutableStateFlow(false)
    val isToolRunning: StateFlow<Boolean> = _isToolRunning.asStateFlow()

    private val _isThinking = MutableStateFlow(false)
    val isThinking: StateFlow<Boolean> = _isThinking.asStateFlow()

    private val _lastToolOutcome = MutableStateFlow(ToolOutcome.Unknown)
    val lastToolOutcome: StateFlow<ToolOutcome> = _lastToolOutcome.asStateFlow()

    private val _lastToolName = MutableStateFlow<String?>(null)
    val lastToolName: StateFlow<String?> = _lastToolName.asStateFlow()

    private val _lastToolTitle = MutableStateFlow<String?>(null)
    val lastToolTitle: StateFlow<String?> = _lastToolTitle.asStateFlow()

    private val _lastToolStatus = MutableStateFlow<String?>(null)
    val lastToolStatus: StateFlow<String?> = _lastToolStatus.asStateFlow()

    private val _lastReplyExcerpt = MutableStateFlow<String?>(null)
    val lastReplyExcerpt: StateFlow<String?> = _lastReplyExcerpt.asStateFlow()

    private val _currentSessionId = MutableStateFlow<String?>(null)
    val currentSessionId: StateFlow<String?> = _currentSessionId.asStateFlow()

    /** Run-timing stamps used by the (absent) notification timer; kept for parity. */
    private val _lastTaskFinishedAtMs = MutableStateFlow<Long?>(null)
    val lastTaskFinishedAtMs: StateFlow<Long?> = _lastTaskFinishedAtMs.asStateFlow()

    private val _currentRunStartedAtMs = MutableStateFlow<Long?>(null)
    val currentRunStartedAtMs: StateFlow<Long?> = _currentRunStartedAtMs.asStateFlow()

    private val _cameraSuppressActive = MutableStateFlow(false)
    val cameraSuppressActive: StateFlow<Boolean> = _cameraSuppressActive.asStateFlow()

    /** Upstream hides the floating overlay while the system camera is up. */
    fun setCameraSuppressActive(active: Boolean) {
        _cameraSuppressActive.value = active
    }

    private fun nowMs(): Long = System.nanoTime() / 1_000_000

    // -- Session lifecycle ----------------------------------------------------

    /**
     * Marks [sessionId] as active. [onStop] is the agent loop's cancel callback,
     * captured so [cancelAllActiveStreams] can fan out to every running chat
     * (upstream's notification Stop action; here the desktop Stop-all path).
     */
    fun setActive(sessionId: String, onStop: (() -> Unit)? = null, sessionTitle: String? = null) {
        val wasRunIdle = _activeSessions.value.isEmpty()
        synchronized(pendingErrorFlag) { pendingErrorFlag.remove(sessionId) }
        synchronized(pendingInterruptFlag) { pendingInterruptFlag.remove(sessionId) }
        _activeSessions.value = _activeSessions.value + sessionId
        publishProcessing()
        if (onStop != null) {
            synchronized(streamCancellers) { streamCancellers[sessionId] = onStop }
        }
        _currentSessionId.value = sessionId
        _lastReplyExcerpt.value = null
        _isThinking.value = false
        _lastToolName.value = null
        _lastToolTitle.value = null
        _lastToolStatus.value = null
        if (wasRunIdle) {
            _lastTaskFinishedAtMs.value = null
            _currentRunStartedAtMs.value = nowMs()
        }
        com.openminis.app.logging.AppLogger.debug(
            TAG,
            "Session activated: $sessionId (total: ${_activeSessions.value.size}" +
                (sessionTitle?.let { ", title=$it" } ?: "") + ")",
        )
    }

    /**
     * Marks [sessionId] as inactive. When the last chat stops, the live status
     * resets to Idle and the finish stamp records this run's real duration.
     */
    fun setInactive(sessionId: String) {
        val wasActive = sessionId in _activeSessions.value
        _activeSessions.value = _activeSessions.value - sessionId
        publishProcessing()
        synchronized(streamCancellers) { streamCancellers.remove(sessionId) }
        val wasError = synchronized(pendingErrorFlag) { pendingErrorFlag.remove(sessionId) }
        synchronized(pendingInterruptFlag) { pendingInterruptFlag.remove(sessionId) }
        com.openminis.app.logging.AppLogger.debug(
            TAG,
            "Session deactivated: $sessionId (total: ${_activeSessions.value.size})",
        )
        if (_activeSessions.value.isEmpty()) {
            _currentToolStatus.value = "Idle"
            _currentToolName.value = null
            _currentToolTitle.value = null
            _isToolRunning.value = false
            _isThinking.value = false
            if (wasActive) _lastTaskFinishedAtMs.value = nowMs()
            if (wasError) _lastToolOutcome.value = ToolOutcome.Error
        }
    }

    /**
     * The stream ended in an error. Must be called BEFORE [setInactive]: the flag
     * is consumed there to label the run's outcome.
     */
    fun markStreamError(sessionId: String) {
        synchronized(pendingErrorFlag) { pendingErrorFlag.add(sessionId) }
    }

    /**
     * The run is ending unfinished (resumable, or stopped by the user). Ignored
     * for a session that is no longer active, so a late call from a job that
     * unwinds after Stop cannot leak into the next run.
     */
    fun markStreamInterrupted(sessionId: String) {
        if (sessionId !in _activeSessions.value) return
        synchronized(pendingInterruptFlag) { pendingInterruptFlag.add(sessionId) }
    }

    /** The user is present in a chat (composer mounted, list rendering). Idempotent. */
    fun setPresent(sessionId: String) {
        if (sessionId in _presentSessions.value) return
        _presentSessions.value = _presentSessions.value + sessionId
        com.openminis.app.logging.AppLogger.debug(TAG, "Presence set: $sessionId")
    }

    /** Counterpart of [setPresent]; called when the user leaves the chat route. */
    fun setAbsent(sessionId: String) {
        if (sessionId !in _presentSessions.value) return
        _presentSessions.value = _presentSessions.value - sessionId
        com.openminis.app.logging.AppLogger.debug(TAG, "Presence cleared: $sessionId")
    }

    /** Clear all presence markers (window closed for real, not just minimised). */
    fun clearPresence() {
        if (_presentSessions.value.isEmpty()) return
        _presentSessions.value = emptySet()
    }

    /** Invoke every registered stream-cancel callback (snapshot first). */
    fun cancelAllActiveStreams() {
        val snapshot = synchronized(streamCancellers) { streamCancellers.values.toList() }
        for (cancel in snapshot) {
            runCatching { cancel() }
        }
    }

    fun isActive(sessionId: String): Boolean = sessionId in _activeSessions.value

    /**
     * True while any chat is working or the user is in one. Upstream gates the
     * foreground service on this; the desktop uses it for keep-awake/diagnostics.
     */
    fun shouldRunServiceNow(): Boolean =
        _activeSessions.value.isNotEmpty() || _presentSessions.value.isNotEmpty() ||
            _scheduledSessions.value.isNotEmpty()

    /** Chats a scheduled task keeps active between its fires. */
    fun setScheduledSessions(sessions: Set<String>) {
        if (_scheduledSessions.value == sessions) return
        _scheduledSessions.value = sessions
        publishProcessing()
    }

    // -- Tool / thinking status ----------------------------------------------

    /** Legacy variant: leaves name / running flag untouched. */
    fun updateToolStatus(status: String) {
        _currentToolStatus.value = status
    }

    fun updateToolStatus(status: String, toolName: String?, isRunning: Boolean) {
        updateToolStatus(status, toolName, isRunning, toolTitle = null)
    }

    /** Rich update that also carries the model-supplied `tool_title`. */
    fun updateToolStatus(status: String, toolName: String?, isRunning: Boolean, toolTitle: String?) {
        _currentToolStatus.value = status
        _currentToolName.value = toolName
        _currentToolTitle.value = toolTitle?.takeIf { it.isNotBlank() }
        _isToolRunning.value = isRunning
        // A tool call ends the thinking stretch even if reasoning resumes later.
        if (isRunning) _isThinking.value = false
        // Starting a new tool clears the previous outcome so it cannot leak.
        if (isRunning) _lastToolOutcome.value = ToolOutcome.Unknown
    }

    /**
     * How many tool calls are in flight right now. A turn can start several at
     * once (upstream T-android-concurrent-tools), so [clearToolRunning] must only
     * blank the overlay when the LAST one finishes. AtomicInteger: callers run on
     * different IO threads.
     */
    private val inFlightTools = java.util.concurrent.atomic.AtomicInteger(0)

    fun toolStarted() {
        inFlightTools.incrementAndGet()
    }

    fun toolFinished() {
        if (inFlightTools.decrementAndGet() < 0) inFlightTools.set(0)
    }

    /** Thinking-phase edge; called at token rate, only real transitions publish. */
    fun setThinking(thinking: Boolean) {
        if (_isThinking.value == thinking) return
        _isThinking.value = thinking
    }

    fun clearToolRunning(outcome: ToolOutcome = ToolOutcome.Unknown) {
        // Only the LAST of a concurrent batch clears the live status.
        if (inFlightTools.get() > 1) return
        if (!_isToolRunning.value && _currentToolName.value == null) return
        _lastToolName.value = _currentToolName.value
        _lastToolTitle.value = _currentToolTitle.value
        _lastToolStatus.value = _currentToolStatus.value
            ?.takeIf { it.isNotBlank() && !it.equals("Idle", ignoreCase = true) }
        _currentToolName.value = null
        _currentToolTitle.value = null
        _isToolRunning.value = false
        _lastToolOutcome.value = outcome
    }

    /**
     * Publish the assistant's most recent reply for [sessionId], collapsed to one
     * line and truncated to [REPLY_EXCERPT_MAX]. No-op for blank text, so no
     * empty bubble is ever rendered.
     */
    fun publishLastReply(sessionId: String, fullText: String?) {
        val collapsed = fullText
            ?.lineSequence()
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.joinToString(" ")
            ?.takeIf { it.isNotBlank() } ?: return
        val excerpt = if (collapsed.length > REPLY_EXCERPT_MAX) {
            collapsed.substring(0, REPLY_EXCERPT_MAX).trimEnd() + "…"
        } else {
            collapsed
        }
        _currentSessionId.value = sessionId
        _lastReplyExcerpt.value = excerpt
    }

    /**
     * Upstream binds the Android notification layer here. There is no
     * notification layer on Windows, so this exists only so the same call sites
     * compile; the tracker stays a pure state holder.
     */
    fun init(context: android.content.Context) {
        // No foreground service / notifier to wire up on Windows.
    }

    // -- Internal bookkeeping -------------------------------------------------

    /** Per-session stream-cancel callbacks, registered by [setActive]. */
    private val streamCancellers = mutableMapOf<String, () -> Unit>()

    /** Sessions whose run ends in an error (consumed by [setInactive]). */
    private val pendingErrorFlag = mutableSetOf<String>()

    /** Sessions whose run ends unfinished (consumed by [setInactive]). */
    private val pendingInterruptFlag = mutableSetOf<String>()
}
