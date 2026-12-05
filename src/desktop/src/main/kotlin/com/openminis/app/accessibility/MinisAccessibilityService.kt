package com.openminis.app.accessibility

/**
 * Desktop replacement for upstream `accessibility/MinisAccessibilityService`
 * (an Android `AccessibilityService` that powers `android-a11y-cli`).
 *
 * Windows has no accessibility-service bridge, so there is never a live instance:
 * [getInstance] returns null and the Settings → System permissions rows render
 * "not connected". The class still exists because those screens build the
 * component id from `MinisAccessibilityService::class.java.name`.
 */
class MinisAccessibilityService {

    companion object {
        @Volatile
        private var instance: MinisAccessibilityService? = null

        /** The live service, or null when accessibility automation is unavailable. */
        @JvmStatic
        fun getInstance(): MinisAccessibilityService? = instance

        /** True when a service instance is bound (always false on Windows). */
        @JvmStatic
        fun isConnected(): Boolean = instance != null
    }
}
