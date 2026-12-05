package com.openminis.app.service

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.LinkedList
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume

/**
 * Limits concurrent agent loop sessions to [maxConcurrent]; excess sessions wait
 * in a FIFO queue until a slot frees up.
 *
 * Ported from upstream `service/SessionConcurrencyManager` with the Android timer
 * swapped for [nowMs]. The admission logic is kept verbatim, because the bugs its
 * comments describe (two turns taking the last slot, a release waking a waiter
 * that should not be woken) are race conditions, not Android behaviour:
 *
 *  - check-and-take happens under the same lock as every other write;
 *  - a release only wakes the next waiter when a slot is actually free;
 *  - a cancelled waiter removes itself from the queue.
 *
 * Sub agent (helper) child sessions never take a slot here: their loop skips
 * `acquireSlot`, and they are capped per parent by `AgentJobRegistry`.
 */
object SessionConcurrencyManager {

    /** [T-new-limits] Agent loop sessions running at once, global. */
    const val MAX_CONCURRENT = 6

    /**
     * [T-loadtest-limits] The cap admission actually uses: [MAX_CONCURRENT],
     * unless a DEV_TOOLS build overrides it ([debugSetMaxConcurrent]). In memory
     * only, so every process start is back on the default.
     */
    @Volatile
    var maxConcurrent: Int = MAX_CONCURRENT
        private set

    /**
     * [T-loadtest-limits] DEV_TOOLS only: set the cap (null = default), clamped
     * to 1..32. Returns the cap in effect. Desktop builds are release builds
     * ([com.openminis.app.BuildConfig.DEV_TOOLS] is false), so this is a no-op
     * that still reports the live value — the debug RPC stays callable.
     */
    fun debugSetMaxConcurrent(n: Int?): Int {
        if (!com.openminis.app.BuildConfig.DEV_TOOLS) return maxConcurrent
        maxConcurrent = (n ?: MAX_CONCURRENT).coerceIn(1, 32)
        while (true) {
            val next = synchronized(this) {
                if (_runningSessions.value.size < maxConcurrent) waitQueue.pollFirst() else null
            } ?: break
            _suspendedSessions.value = _suspendedSessions.value - next.sessionId
            _runningSessions.value = _runningSessions.value + next.sessionId
            next.continuation.resume(Unit)
        }
        return maxConcurrent
    }

    /** [T-STALL-DIAG] Heartbeat cadence while a turn is blocked on a slot. */
    private const val SLOT_WAIT_WARN_MS = 10_000L

    private val _runningSessions = MutableStateFlow<Set<String>>(emptySet())
    val runningSessions: StateFlow<Set<String>> = _runningSessions.asStateFlow()

    private val _suspendedSessions = MutableStateFlow<List<String>>(emptyList())
    val suspendedSessions: StateFlow<List<String>> = _suspendedSessions.asStateFlow()

    private data class Waiter(val sessionId: String, val continuation: Continuation<Unit>)
    private val waitQueue = LinkedList<Waiter>()

    private fun nowMs(): Long = System.nanoTime() / 1_000_000

    suspend fun acquireSlot(sessionId: String) {
        // Check-and-take under the lock: two turns starting at once would
        // otherwise both see "a slot is free" and both take it.
        val fast = synchronized(this) {
            if (_runningSessions.value.size < maxConcurrent) {
                _runningSessions.value = _runningSessions.value + sessionId
                true
            } else {
                false
            }
        }
        if (fast) return

        // Slow path: every slot is taken, so this turn suspends with no timeout.
        // Emit a heartbeat while it waits so a log distinguishes real queueing
        // from leaked slots (a streamJob killed before its `finally`).
        val holdersAtWait = _runningSessions.value.toList()
        val waitStartMs = nowMs()
        com.openminis.app.logging.AppLogger.info(
            "SessionConcurrency",
            "[T-STALL-DIAG] slot WAIT-BEGIN sid=$sessionId running=${holdersAtWait.size}/$maxConcurrent " +
                "holders=${holdersAtWait.joinToString(",")} queueDepth=${_suspendedSessions.value.size}",
        )
        val watchdog = CoroutineScope(Dispatchers.IO).launch {
            var waited = 0L
            while (true) {
                delay(SLOT_WAIT_WARN_MS)
                waited += SLOT_WAIT_WARN_MS
                com.openminis.app.logging.AppLogger.warning(
                    "SessionConcurrency",
                    "[T-STALL-DIAG] slot STILL-WAITING sid=$sessionId waitedMs=$waited " +
                        "holders=${_runningSessions.value.joinToString(",")} " +
                        "queueDepth=${_suspendedSessions.value.size}",
                )
            }
        }

        synchronized(this) { _suspendedSessions.value = _suspendedSessions.value + sessionId }
        try {
            suspendCancellableCoroutine { cont ->
                // Re-check under the queue's lock: a release landing between the
                // fast-path check and this point found no waiter to wake.
                val admitted = synchronized(this@SessionConcurrencyManager) {
                    if (_runningSessions.value.size < maxConcurrent) {
                        _runningSessions.value = _runningSessions.value + sessionId
                        _suspendedSessions.value = _suspendedSessions.value - sessionId
                        true
                    } else {
                        waitQueue.add(Waiter(sessionId, cont))
                        false
                    }
                }
                if (admitted) {
                    cont.resume(Unit)
                    return@suspendCancellableCoroutine
                }
                cont.invokeOnCancellation {
                    synchronized(this@SessionConcurrencyManager) {
                        waitQueue.removeAll { it.sessionId == sessionId }
                        _suspendedSessions.value = _suspendedSessions.value - sessionId
                    }
                }
            }
        } finally {
            watchdog.cancel()
            com.openminis.app.logging.AppLogger.debug(
                "SessionConcurrency",
                "[T-STALL-DIAG] slot WAIT-END sid=$sessionId waitedMs=${nowMs() - waitStartMs}",
            )
        }
    }

    /**
     * [T-STALL-DIAG] Snapshot for the send path to log BEFORE it tries to
     * acquire, so a turn that never reaches "slot acquired" still leaves a
     * record of what the manager looked like.
     */
    fun diagSnapshot(): String =
        "running=${_runningSessions.value.size}/$maxConcurrent " +
            "holders=${_runningSessions.value.joinToString(",")} " +
            "suspended=${_suspendedSessions.value.joinToString(",")}"

    @Synchronized
    fun releaseSlot(sessionId: String) {
        _runningSessions.value = _runningSessions.value - sessionId
        // Wake the next waiter only when a slot is actually free: a release that
        // held nothing (a turn cancelled while still waiting runs its `finally`
        // release too) must not admit one turn more than the cap.
        val next = synchronized(this) {
            if (_runningSessions.value.size < maxConcurrent) waitQueue.pollFirst() else null
        }
        if (next != null) {
            _suspendedSessions.value = _suspendedSessions.value - next.sessionId
            _runningSessions.value = _runningSessions.value + next.sessionId
            next.continuation.resume(Unit)
        }
    }

    fun isSuspended(sessionId: String): Boolean = sessionId in _suspendedSessions.value
}
