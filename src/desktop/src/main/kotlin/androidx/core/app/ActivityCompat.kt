package androidx.core.app

import android.app.Notification

/**
 * `androidx.core.app.ActivityCompat` / `androidx.core.app.ServiceCompat` on the
 * desktop.
 *
 * Permissions are always granted here, so there is no rationale to show and no
 * foreground service to start; both exist so the upstream permission-gate and
 * keep-alive code paths compile and fall through.
 */
object ActivityCompat {

    @JvmStatic
    fun shouldShowRequestPermissionRationale(activity: Any?, permission: String): Boolean = false

    @JvmStatic
    fun requestPermissions(activity: Any?, permissions: Array<String>, requestCode: Int) {
        // Runtime permissions do not exist on the desktop.
    }

    @JvmStatic
    fun invalidateOptionsMenu(activity: Any?) {
        // No options menu.
    }

    @JvmStatic
    fun recreate(activity: Any?) {
        // Nothing to recreate.
    }
}

object ServiceCompat {

    const val STOP_FOREGROUND_REMOVE = 1
    const val STOP_FOREGROUND_DETACH = 2

    @JvmStatic
    fun startForeground(
        service: Any?,
        id: Int,
        notification: Notification,
        foregroundServiceType: Int,
    ) {
        // No services, no notification, no foreground state.
    }

    @JvmStatic
    fun stopForeground(service: Any?, flags: Int) {
        // No foreground state to drop.
    }
}
