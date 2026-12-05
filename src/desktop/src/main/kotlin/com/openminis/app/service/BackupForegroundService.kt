package com.openminis.app.service

import android.content.Context

/**
 * Keeps the process alive for the duration of a backup run on Android.
 *
 * A backup here is ordinary file I/O in a running desktop app, so there is no
 * service to start and nothing that can freeze the run: [start] records the
 * request and returns. The run's progress/stop state stays in
 * `BackupRunController`, which needs nothing from this object.
 */
object BackupForegroundService {

    @Volatile
    var isRunning: Boolean = false
        private set

    fun start(context: Context) {
        isRunning = true
        android.util.Log.d("BackupForegroundService", "backup run started (no FGS on desktop)")
    }

    fun stop(context: Context) {
        isRunning = false
    }
}
