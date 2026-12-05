package com.openminis.app.accessibility

import android.content.Context

/**
 * Desktop replacement for upstream `accessibility/RestrictedSettingsManager`,
 * which works around Android 13's "Restricted setting" block on a sideloaded
 * app's accessibility toggle by asking Shizuku to run `appops set … MANAGE_…`.
 *
 * Windows has no restricted-setting concept and no Shizuku, so the capability is
 * never restricted and the un-block call reports failure (it changed nothing).
 */
object RestrictedSettingsManager {

    /** True when the OS is blocking the accessibility toggle. Always false here. */
    fun isRestricted(context: Context): Boolean = false

    /**
     * Upstream runs the Shizuku appops command. Nothing to lift on Windows:
     * returns false so the UI keeps its "still restricted" wording rather than
     * claiming a change it did not make.
     */
    suspend fun clearWithShizuku(context: Context): Boolean = false

    /** Non-suspending variant kept for older call sites. */
    fun clear(context: Context): Boolean = false
}
