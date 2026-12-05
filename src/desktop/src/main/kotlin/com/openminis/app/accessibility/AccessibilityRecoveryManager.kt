package com.openminis.app.accessibility

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Desktop replacement for upstream `accessibility/AccessibilityRecoveryManager`,
 * which detects that Android (or an OEM ROM) silently revoked the accessibility
 * grant and repairs `Settings.Secure.enabled_accessibility_services` through
 * Shizuku.
 *
 * None of that exists on Windows: there is no accessibility service to revoke, so
 * the manager reports "never granted, not revoked" and every repair is a no-op
 * that returns false. Keeping the members means the Settings screen compiles and
 * honestly shows the capability as unavailable.
 */
object AccessibilityRecoveryManager {

    /** A pending "your accessibility access was revoked" prompt (never raised here). */
    data class RepairPrompt(
        val shizukuAvailable: Boolean = false,
        val message: String = "",
    )

    private val _pendingPrompt = MutableStateFlow<RepairPrompt?>(null)
    val pendingPrompt: StateFlow<RepairPrompt?> = _pendingPrompt.asStateFlow()

    private val _revoked = MutableStateFlow(false)
    val revoked: StateFlow<Boolean> = _revoked.asStateFlow()

    /** Has the user ever enabled the service? Always false without an Android service. */
    fun hasEverBeenGranted(context: Context): Boolean = false

    fun markGranted(context: Context) {
        // Nothing to record: no accessibility service on this platform.
    }

    /** Always false: nothing can revoke a grant that cannot be made. */
    fun isGrantRevoked(context: Context): Boolean = false

    /** Re-evaluates [revoked]; permanently false on the desktop. */
    fun refreshRevokedState(context: Context) {
        if (_revoked.value) _revoked.value = false
    }

    fun invalidateCache() {
        // No cached Settings.Secure value to drop.
    }

    /**
     * Upstream rewrites the enabled-services list through Shizuku. Shizuku is an
     * Android binder daemon, so there is nothing to run here: reports failure so
     * the caller shows its "repair didn't work" state instead of a false success.
     */
    suspend fun repairWithShizuku(context: Context): Boolean = false

    /** Dismisses a prompt (the desktop never raises one, but the UI calls this). */
    fun clearPrompt() {
        _pendingPrompt.value = null
    }
}
