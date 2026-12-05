package com.openminis.app.sandbox

/**
 * Admission control for concurrent shell processes.
 *
 * Upstream caps live Minis child processes at [PROCESS_BUDGET] and queues
 * commands behind a FIFO gate, because Android kills an app that forks too
 * much. The Windows build has no such ceiling — commands are ordinary host
 * processes, one per `shell_execute` — so there is nothing to admit and nothing
 * to queue.
 *
 * The values stay for diagnostics and for the load-test RPCs that report and
 * override them (`LoadTestDebugMethods`), and are documented as advisory:
 * reading [processBudget] tells you what the Android build would have allowed,
 * never what Windows enforced.
 */
object GlobalShellThrottle {

    private const val TAG = "GlobalShellThrottle"

    /** The budget the Android build admits up to; reported, never enforced here. */
    const val PROCESS_BUDGET = 16

    /** Assumed process cost of one command on Android (libproot + tracee + sh). */
    const val PROCESSES_PER_COMMAND = 4

    @Volatile
    var processBudget: Int = PROCESS_BUDGET
        private set

    @Volatile
    var runningCount: Int = 0
        private set

    @Volatile
    var waitingCount: Int = 0
        private set

    /**
     * Set the reported budget (null = default), clamped to 4..64 like upstream.
     * Nothing gates on it on Windows, so this only changes what a load-test run
     * echoes back.
     */
    fun debugSetProcessBudget(n: Int?): Int {
        processBudget = (n ?: PROCESS_BUDGET).coerceIn(PROCESSES_PER_COMMAND, 64)
        android.util.Log.i(TAG, "processBudget=$processBudget (reported only; Windows does not gate processes)")
        return processBudget
    }
}
