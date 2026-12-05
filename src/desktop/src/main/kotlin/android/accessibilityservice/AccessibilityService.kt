package android.accessibilityservice

/**
 * `android.accessibilityservice.*`: the agent on Android uses an accessibility service to
 * read and drive other apps' UI. Windows has UI Automation but this build does not bind
 * it, so the service exists for source compatibility and never receives an event.
 */
abstract class AccessibilityService {

    open fun onServiceConnected() {}
    open fun onAccessibilityEvent(event: android.view.accessibility.AccessibilityEvent?) {}
    open fun onInterrupt() {}
    open fun onUnbind(intent: android.content.Intent?): Boolean = false
    open fun disableSelf() {}
    open fun getRootInActiveWindow(): android.view.accessibility.AccessibilityNodeInfo? = null
    open fun getRootInActiveWindow(displayId: Int): android.view.accessibility.AccessibilityNodeInfo? = null
    open fun getWindows(): List<WindowHandle> = emptyList()

    open fun performGlobalAction(action: Int): Boolean = false

    class WindowHandle

    companion object {
        const val GLOBAL_ACTION_BACK = 1
        const val GLOBAL_ACTION_HOME = 2
        const val GLOBAL_ACTION_RECENTS = 3
        const val GLOBAL_ACTION_NOTIFICATIONS = 4
        const val GLOBAL_ACTION_QUICK_SETTINGS = 5
        const val GLOBAL_ACTION_POWER_DIALOG = 6
        const val GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN = 7
        const val GLOBAL_ACTION_LOCK_SCREEN = 8
        const val GLOBAL_ACTION_TAKE_SCREENSHOT = 9
        const val SERVICE_INTERFACE = "android.accessibilityservice.AccessibilityService"
        const val SERVICE_META_DATA = "android.accessibilityservice"
    }
}

/** `GestureDescription` — synthetic gestures need the service above, so none run. */
class GestureDescription private constructor(private val durationMillis: Long) {

    class StrokeDescription(
        private val path: android.graphics.Path,
        private val startTime: Long,
        private val duration: Long,
    ) {
        fun getPath(): android.graphics.Path = path
        fun getStartTime(): Long = startTime
        fun getDuration(): Long = duration
    }

    class Builder(private val maxStrokeCount: Int = 10) {
        private val strokes = mutableListOf<StrokeDescription>()

        fun addStroke(stroke: StrokeDescription): Builder = apply { strokes += stroke }
        fun build(): GestureDescription = GestureDescription(0)
        fun getStrokeCount(): Int = strokes.size
    }

    fun getMaxStrokeCount(): Int = 10
    fun getMaxGestureDuration(): Long = durationMillis

    companion object {
        @JvmStatic
        fun getMaxStrokeCount_(): Int = 10
    }
}
