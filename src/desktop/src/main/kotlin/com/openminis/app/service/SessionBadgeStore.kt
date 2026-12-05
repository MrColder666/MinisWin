package com.openminis.app.service

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Per-session corner badge (today: "this turn was paused"), shown on the session
 * row and on its group tile.
 *
 * Pure bookkeeping — a queue per session plus the time each state was entered —
 * so the Android implementation is reproduced as-is, including its persistence
 * format (SharedPreferences, v2 `id=STATE:millis,…` with a v1 fallback) and the
 * "re-stamp only on a genuine re-entry" rule that keeps an old pause from
 * looking fresh forever. Nothing here touches an Android-only API, so the
 * behaviour is identical on the desktop.
 */
object SessionBadgeStore {

    private const val TAG = "SessionBadgeStore"
    private const val PREFS = "session_badge_store"
    /** v1: `id1=PAUSED,ICLOUD_SYNCING;id2=PAUSED` — read once, never written. */
    private const val KEY = "badge_state_by_session"
    /** v2: `id1=PAUSED:1723449600000;id2=PAUSED:0` (`0` = unknown age). */
    private const val KEY_V2 = "badge_state_by_session_v2"
    private const val NO_STAMP = 0L

    enum class SessionBadgeState {
        /** Background-interrupted while a stream was active; until the user re-opens the chat. */
        PAUSED,
        /** Reserved for a sync-status badge. Not produced yet. */
        ICLOUD_SYNCING,
    }

    @Volatile private var prefs: SharedPreferences? = null

    private val _byId = MutableStateFlow<Map<String, List<SessionBadgeState>>>(emptyMap())
    /** sessionId → queue, head = what the cell renders. */
    val byId: StateFlow<Map<String, List<SessionBadgeState>>> = _byId.asStateFlow()

    /** sessionId → state → epoch millis of the last genuine entry into that state. */
    @Volatile
    private var stamps: Map<String, Map<SessionBadgeState, Long>> = emptyMap()

    private val _revision = MutableStateFlow(0L)
    /** Bumped on stamp-only changes, which [byId] would conflate away. */
    val revision: StateFlow<Long> = _revision.asStateFlow()

    /** Load persisted badges once. Idempotent. */
    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = p
        val (restored, restoredStamps) = loadFromDisk(p)
        synchronized(this) {
            _byId.value = restored
            stamps = restoredStamps
        }
        android.util.Log.d(TAG, "init: restored ${restored.size} sessions, ${restoredStamps.size} stamped")
    }

    /** Head of the queue, or null when empty. */
    fun headFor(sessionId: String): SessionBadgeState? = _byId.value[sessionId]?.firstOrNull()

    /**
     * Push [state] to the head of [sessionId]'s queue.
     *
     * [restamp] is true for a genuine new entry into the state (an interruption
     * that just happened) and false when the state was merely re-detected — the
     * second case keeps the existing timestamp so an old pause cannot be made to
     * look recent by opening the chat.
     */
    fun push(sessionId: String, state: SessionBadgeState, restamp: Boolean = true) {
        mutate { current ->
            val q = current[sessionId].orEmpty()
            val existing = stamps[sessionId]?.get(state)
            if (restamp || existing == null) putStamp(sessionId, state, System.currentTimeMillis())
            if (q.firstOrNull() == state) {
                // Queue unchanged, but a stamp may have been written: hand back a
                // copy so `mutate` persists it ([revision] carries the emission).
                return@mutate if (restamp || existing == null) HashMap(current) else current
            }
            val deduped = q.filter { it != state }
            current + (sessionId to (listOf(state) + deduped))
        }
    }

    /** Remove [state] from [sessionId]'s queue; drop the key when it empties. */
    fun remove(sessionId: String, state: SessionBadgeState) {
        mutate { current ->
            val q = current[sessionId] ?: return@mutate current
            val updated = q.filter { it != state }
            dropStamp(sessionId, state)
            if (updated.isEmpty()) current - sessionId else current + (sessionId to updated)
        }
    }

    /** Drop everything for [sessionId] (session deletion). */
    fun clear(sessionId: String) {
        mutate { current ->
            if (!current.containsKey(sessionId)) return@mutate current
            if (sessionId in stamps) {
                stamps = stamps - sessionId
                _revision.value += 1
            }
            current - sessionId
        }
    }

    /**
     * Session ids whose badge was entered within [windowMillis] — the group-card
     * freshness filter. A badge with no recorded time (imported from v1) counts as
     * stale; session rows still render it unfiltered.
     */
    fun freshCornerBadgeSessionIds(windowMillis: Long): Set<String> {
        val cutoff = System.currentTimeMillis() - windowMillis
        val states = _byId.value
        val ts = stamps
        if (states.isEmpty()) return emptySet()
        val out = HashSet<String>()
        for ((sid, queue) in states) {
            val perState = ts[sid] ?: continue
            if (queue.any { st -> (perState[st] ?: Long.MIN_VALUE) >= cutoff }) out.add(sid)
        }
        return out
    }

    /**
     * Align [SessionBadgeState.PAUSED] with the authoritative set of interrupted
     * sessions at launch, so a force-quit while running still shows its badge and
     * a chat that is no longer interrupted loses a stale one. Restoring a marker
     * is not a new entry, so an existing stamp is preserved.
     */
    fun reconcileInterruptedSessions(interruptedIds: Set<String>) {
        mutate { current ->
            val next = current.toMutableMap()
            for (sid in interruptedIds) {
                val q = next[sid].orEmpty()
                if (!q.contains(SessionBadgeState.PAUSED)) {
                    next[sid] = listOf(SessionBadgeState.PAUSED) + q
                    if (stamps[sid]?.get(SessionBadgeState.PAUSED) == null) {
                        putStamp(sid, SessionBadgeState.PAUSED, System.currentTimeMillis())
                    }
                }
            }
            for (sid in next.keys.toList()) {
                val q = next[sid] ?: continue
                if (q.contains(SessionBadgeState.PAUSED) && sid !in interruptedIds) {
                    val updated = q.filter { it != SessionBadgeState.PAUSED }
                    dropStamp(sid, SessionBadgeState.PAUSED)
                    if (updated.isEmpty()) next.remove(sid) else next[sid] = updated
                }
            }
            next
        }
    }

    // ── internals ───────────────────────────────────────────────────────────

    private fun putStamp(sessionId: String, state: SessionBadgeState, at: Long) {
        val perState = stamps[sessionId].orEmpty() + (state to at)
        stamps = stamps + (sessionId to perState)
        _revision.value += 1
    }

    private fun dropStamp(sessionId: String, state: SessionBadgeState) {
        val perState = stamps[sessionId] ?: return
        if (state !in perState) return
        val updated = perState - state
        stamps = if (updated.isEmpty()) stamps - sessionId else stamps + (sessionId to updated)
        _revision.value += 1
    }

    private fun mutate(block: (Map<String, List<SessionBadgeState>>) -> Map<String, List<SessionBadgeState>>) {
        synchronized(this) {
            val prev = _byId.value
            val next = block(prev)
            // Identity means "nothing changed", stamps included.
            if (next === prev) return
            _byId.value = next
            prefs?.let { persistToDisk(it, next) }
        }
    }

    private fun persistToDisk(p: SharedPreferences, map: Map<String, List<SessionBadgeState>>) {
        val ts = stamps
        val encoded = map.entries.joinToString(";") { (id, q) ->
            val perState = ts[id]
            "$id=" + q.joinToString(",") { "${it.name}:${perState?.get(it) ?: NO_STAMP}" }
        }
        runCatching { p.edit().putString(KEY_V2, encoded).apply() }
            .onFailure { android.util.Log.w(TAG, "persist failed: ${it.message}") }
    }

    private fun loadFromDisk(
        p: SharedPreferences,
    ): Pair<Map<String, List<SessionBadgeState>>, Map<String, Map<SessionBadgeState, Long>>> {
        val rawV2 = runCatching { p.getString(KEY_V2, null) }.getOrNull()
        if (!rawV2.isNullOrBlank()) return decodeV2(rawV2)
        val rawV1 = runCatching { p.getString(KEY, null) }.getOrNull()
        if (rawV1.isNullOrBlank()) return emptyMap<String, List<SessionBadgeState>>() to emptyMap()
        return decodeV1(rawV1) to emptyMap()
    }

    private fun decodeV2(
        raw: String,
    ): Pair<Map<String, List<SessionBadgeState>>, Map<String, Map<SessionBadgeState, Long>>> {
        val queues = LinkedHashMap<String, List<SessionBadgeState>>()
        val ts = LinkedHashMap<String, Map<SessionBadgeState, Long>>()
        for (entry in raw.split(';')) {
            val eq = entry.indexOf('=')
            if (eq <= 0 || eq == entry.lastIndex) continue
            val id = entry.substring(0, eq)
            val q = mutableListOf<SessionBadgeState>()
            val perState = LinkedHashMap<SessionBadgeState, Long>()
            for (token in entry.substring(eq + 1).split(',')) {
                val colon = token.lastIndexOf(':')
                val name = if (colon > 0) token.substring(0, colon) else token
                val state = runCatching { SessionBadgeState.valueOf(name) }.getOrNull() ?: continue
                q.add(state)
                val at = if (colon > 0) token.substring(colon + 1).toLongOrNull() ?: NO_STAMP else NO_STAMP
                if (at != NO_STAMP) perState[state] = at
            }
            if (q.isEmpty()) continue
            queues[id] = q
            if (perState.isNotEmpty()) ts[id] = perState
        }
        return queues to ts
    }

    private fun decodeV1(raw: String): Map<String, List<SessionBadgeState>> =
        raw.split(';').mapNotNull { entry ->
            val eq = entry.indexOf('=')
            if (eq <= 0 || eq == entry.lastIndex) return@mapNotNull null
            val id = entry.substring(0, eq)
            val q = entry.substring(eq + 1)
                .split(',')
                .mapNotNull { name -> runCatching { SessionBadgeState.valueOf(name) }.getOrNull() }
            if (q.isEmpty()) null else id to q
        }.toMap()
}
