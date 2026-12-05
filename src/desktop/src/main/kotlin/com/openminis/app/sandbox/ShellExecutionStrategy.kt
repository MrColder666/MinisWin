package com.openminis.app.sandbox

/**
 * Desktop replacement for the upstream execution-strategy switch.
 *
 * Upstream keeps two Android paths (a pooled PRoot shell with in-band
 * `__MINIS_DONE__` markers, and one `/bin/sh -c` process per command) and lets
 * a debug build flip between them. On Windows there is only one possible
 * mechanism — spawn a shell process and read its exit status — so both enum
 * constants exist purely so upstream call sites (`DebugRPCHandler`,
 * `ExecutionCoordinator`) compile, and [DEFAULT] is what actually runs.
 */
internal enum class ShellExecutionStrategy {
    /** Long-lived pooled shell (Android only; accepted and ignored here). */
    WARM_SHELL,

    /** One `/bin/sh -c` per command, completion from the process exit status. */
    FRESH_PROCESS,

    ;

    companion object {
        /**
         * What a desktop build runs: the fresh-process path, which is also the
         * only one the Windows coordinator implements.
         */
        val DEFAULT: ShellExecutionStrategy = FRESH_PROCESS
    }
}
