package com.openminis.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Chats with a reply the user has not seen (the row's red dot).
 *
 * Platform-neutral bookkeeping, so the Android implementation is reproduced
 * unchanged: in memory only, never persisted, cleared when the chat is on
 * screen. Kept apart from [SessionBadgeStore], whose queue head is the corner
 * badge and which *is* persisted.
 */
object SessionUnreadStore {

    private val _ids = MutableStateFlow<Set<String>>(emptySet())

    /** Session ids carrying the unread dot. */
    val ids: StateFlow<Set<String>> = _ids.asStateFlow()

    /**
     * Chat screens in the foreground, each reporting the id it shows. A supplier
     * rather than a fixed id: a draft chat gets its real id with the first
     * message.
     */
    private val viewers = LinkedHashMap<Any, () -> String>()

    /** True while a chat screen shows [sessionId]. */
    fun isViewing(sessionId: String): Boolean = synchronized(this) {
        viewers.values.any { it() == sessionId }
    }

    /** A chat screen came to the foreground: it is being read, so it is not unread. */
    fun startViewing(token: Any, sessionId: () -> String) {
        synchronized(this) { viewers[token] = sessionId }
        markRead(sessionId())
    }

    fun stopViewing(token: Any) {
        synchronized(this) { viewers.remove(token) }
    }

    /** A turn of [sessionId] ended with a reply while the user was not looking. */
    fun markUnread(sessionId: String) {
        if (sessionId.isEmpty() || isViewing(sessionId)) return
        update { it + sessionId }
    }

    fun markRead(sessionId: String) {
        if (sessionId.isEmpty()) return
        update { it - sessionId }
    }

    private inline fun update(f: (Set<String>) -> Set<String>) {
        synchronized(this) {
            val next = f(_ids.value)
            if (next != _ids.value) _ids.value = next
        }
    }
}
