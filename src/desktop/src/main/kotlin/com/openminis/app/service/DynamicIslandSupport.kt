package com.openminis.app.service

import android.content.Context

/**
 * Android 16 "Live Updates" (the promoted status chip the app calls the dynamic
 * island) — never available on Windows.
 *
 * The capability is a combination of Android version, the per-app Live Updates
 * permission, and `NotificationManager.canPostPromotedNotifications()`. A
 * desktop window has no status chip and no promoted notification surface, so
 * this answers false and the settings rows that depend on it are rendered as
 * unsupported (ConfigBuiltins and BackgroundSettingsScreen both ask here).
 */
object DynamicIslandSupport {

    /** Always false: Windows has no promoted status surface. */
    fun isDynamicIslandCapable(context: Context): Boolean = false

    /** So the status UI is never active either, whatever the stored toggle says. */
    fun isDynamicIslandActive(context: Context, userEnabled: Boolean): Boolean = false

    /** No cached probe to drop; kept so the settings toggle can invalidate. */
    fun invalidateCapabilityCache() {
        // Deliberately empty — there is no probe result to cache.
    }
}
