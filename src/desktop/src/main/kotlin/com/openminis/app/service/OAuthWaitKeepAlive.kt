package com.openminis.app.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keeps the process awake while a browser OAuth redirect is pending.
 *
 * Upstream starts a foreground service so Android cannot freeze the callback
 * server while the user is in their browser. On Windows the app keeps running
 * while its window is open and the callback server is a real socket, so no
 * service is needed — but the flow accounting is kept, because the auth screens
 * use it to decide whether a wait is still in progress and the log lines are how
 * a stuck login is diagnosed.
 */
object OAuthWaitKeepAlive {

    private const val TAG = "OAuthWait"

    private val lock = Any()
    private var seq = 0L
    private val flows = LinkedHashMap<String, String>()

    private val _active = MutableStateFlow(0)
    /** Number of OAuth waits currently in flight. */
    val active: StateFlow<Int> = _active.asStateFlow()

    /** Register a wait and return its id (pass it to [end]). */
    fun begin(reason: String): String {
        val id: String
        val count: Int
        synchronized(lock) {
            id = "w${++seq}"
            flows[id] = reason
            count = flows.size
            _active.value = count
        }
        android.util.Log.i(TAG, "start reason=$reason id=$id active=$count (no keep-alive service needed)")
        return id
    }

    /** Release a wait. Unknown ids are ignored so a double-end cannot underflow. */
    fun end(id: String, reason: String) {
        val count: Int
        synchronized(lock) {
            if (flows.remove(id) == null) return
            count = flows.size
            _active.value = count
        }
        android.util.Log.i(TAG, "stop reason=$reason id=$id active=$count")
    }
}
