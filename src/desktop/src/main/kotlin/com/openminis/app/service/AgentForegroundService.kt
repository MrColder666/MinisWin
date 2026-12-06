package com.openminis.app.service

import android.content.Context

/**
 * "Keep the process alive while an agent turn runs" — the Windows answer.
 *
 * Android needs a foreground service for that: without it, Doze or the
 * low-memory killer can freeze the process mid-stream. A desktop app's process
 * is not reclaimed while its window is open, so there is no service object to
 * start, no notification to post and no notification permission to ask for.
 *
 * [startService] therefore records that agent work is in progress (which the UI
 * reads through [isAlive]) and reports success, because its contract — the
 * process stays up for the turn — genuinely holds here. Nothing else is
 * emulated: [applyOverlayState] documents that there is no floating overlay or
 * status chip on Windows.
 */
object AgentForegroundService {

    private const val TAG = "AgentForegroundService"

    /** True between [startService] and [stopService]: agent work is registered as running. */
    @Volatile
    var isAlive: Boolean = false
        private set

    /** Sessions the caller declared, and the status line it wanted shown. */
    @Volatile
    var sessionCount: Int = 0
        private set

    @Volatile
    var toolStatus: String = ""
        private set

    /**
     * Desktop notification hook — invoked when [stopService] ends the last
     * registered piece of agent work.
     *
     * Upstream's own `SessionActivityTracker` calls [stopService] when the last
     * chat stops; the desktop tracker does not (it owns the same state without
     * the service plumbing), so `Notifier` installs this **in addition to**
     * collecting `SessionActivityTracker.activeSessions`. The two are
     * de-duplicated there, which means the scheduled-run path (which does go
     * through the service contract, see `ScheduledAgentRunner`) still produces a
     * 回合结束 notification even if its tracker transitions are missed.
     */
    @Volatile
    var onWorkFinished: (() -> Unit)? = null

    /**
     * Register background agent work. Returns true: on Windows the process is
     * not at risk of being reclaimed, which is the only thing the caller needs.
     */
    fun startService(context: Context, sessionCount: Int, toolStatus: String): Boolean {
        this.sessionCount = sessionCount
        this.toolStatus = toolStatus
        isAlive = true
        android.util.Log.d(TAG, "agent work registered: sessions=$sessionCount status=$toolStatus (no FGS on desktop)")
        return true
    }

    fun stopService(context: Context) {
        val wasAlive = isAlive
        isAlive = false
        sessionCount = 0
        toolStatus = ""
        if (wasAlive) {
            // Never let a notification hook break the caller's teardown path.
            runCatching { onWorkFinished?.invoke() }
                .onFailure { android.util.Log.w(TAG, "onWorkFinished failed: ${it.message}") }
        }
    }

    /**
     * Floating status overlay / Live Updates chip state.
     *
     * Windows has neither: there is no `TYPE_APPLICATION_OVERLAY` window and no
     * promoted-notification status surface, so this only records the state for
     * diagnostics. It never draws anything, and the Background settings rows
     * that would enable the overlay are reported unsupported by
     * [DynamicIslandSupport].
     */
    fun applyOverlayState(state: OverlayState) {
        android.util.Log.d(TAG, "overlay state=${state.visible} status=${state.status} (no overlay on desktop)")
    }

    data class OverlayState(
        val visible: Boolean = false,
        val status: String = "",
        /** Why the overlay is hidden, e.g. "disabled" — for diagnostics. */
        val reason: String = "",
    )
}
