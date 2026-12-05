package android.view.accessibility

import android.content.Context
import android.view.View

/**
 * `android.view.accessibility.*` on the desktop.
 *
 * Windows exposes UI Automation through Compose's semantics tree, which the port keeps
 * using; these types exist so the ported screens that read "is a screen reader on?"
 * compile and answer honestly: no accessibility service is attached to the shim.
 */
class AccessibilityNodeInfo {

    private val extra = HashMap<String, CharSequence?>()

    @get:JvmName("jvmPackageName")
    @set:JvmName("jvmSetPackageName")
    var packageName: CharSequence? = "com.openminis.app"
    @get:JvmName("jvmClassName")
    @set:JvmName("jvmSetClassName")
    var className: CharSequence? = null
    @get:JvmName("jvmText")
    @set:JvmName("jvmSetText")
    var text: CharSequence? = null
    @get:JvmName("jvmContentDescription")
    @set:JvmName("jvmSetContentDescription")
    var contentDescription: CharSequence? = null
    @get:JvmName("jvmIsClickable")
    @set:JvmName("jvmSetIsClickable")
    var isClickable: Boolean = false
    @get:JvmName("jvmIsScrollable")
    @set:JvmName("jvmSetIsScrollable")
    var isScrollable: Boolean = false
    @get:JvmName("jvmIsEnabled")
    @set:JvmName("jvmSetIsEnabled")
    var isEnabled: Boolean = true
    @get:JvmName("jvmIsVisibleToUser")
    @set:JvmName("jvmSetIsVisibleToUser")
    var isVisibleToUser: Boolean = true

    fun getText(): CharSequence? = text
    fun getContentDescription(): CharSequence? = contentDescription
    fun getPackageName(): CharSequence? = packageName
    fun getClassName(): CharSequence? = className
    fun getViewIdResourceName(): String? = null
    fun isEditable(): Boolean = false
    fun isCheckable(): Boolean = false

    fun performAction(action: Int): Boolean = false
    fun performAction(action: Int, arguments: android.os.Bundle?): Boolean = false
    fun findAccessibilityNodeInfosByText(text: String?): List<AccessibilityNodeInfo> = emptyList()
    fun findAccessibilityNodeInfosByViewId(viewId: String?): List<AccessibilityNodeInfo> = emptyList()
    fun getChildCount(): Int = 0
    fun getChild(index: Int): AccessibilityNodeInfo? = null
    fun getParent(): AccessibilityNodeInfo? = null
    fun refresh(): Boolean = false
    fun recycle() {}
    fun addAction(action: Int) {}
    fun setSource(view: View?, virtualDescendantId: Int) {}
    fun getBoundsInScreen(outBounds: android.graphics.Rect) = outBounds.set(0, 0, 0, 0)
    fun putCharSequence(key: String, value: CharSequence?) { extra[key] = value }
    fun getExtras(): android.os.Bundle = android.os.Bundle()
    override fun toString(): String = "AccessibilityNodeInfo($text)"

    companion object {
        const val ACTION_CLICK = 0x00000010
        const val ACTION_LONG_CLICK = 0x00000020
        const val ACTION_SCROLL_FORWARD = 0x00001000
        const val ACTION_SCROLL_BACKWARD = 0x00002000
        const val ACTION_SET_TEXT = 0x00200000
        const val ACTION_FOCUS = 0x00000001
        const val ACTION_ACCESSIBILITY_FOCUS = 0x00000040
        const val MOVEMENT_GRANULARITY_CHARACTER = 0x00000001
        const val MOVEMENT_GRANULARITY_WORD = 0x00000002
        const val MOVEMENT_GRANULARITY_LINE = 0x00000004
    }
}

/** `AccessibilityManager`: no assistive service is attached to the shim. */
open class AccessibilityManager {

    interface AccessibilityStateChangeListener {
        fun onAccessibilityStateChanged(enabled: Boolean)
    }

    /** Upstream passes a lambda: a one-method interface must be a `fun interface`. */
    fun interface TouchExplorationStateChangeListener {
        fun onTouchExplorationStateChanged(enabled: Boolean)
    }

    open var isEnabled: Boolean = false

    open var isTouchExplorationEnabled: Boolean = false

    open fun isEnabled(): Boolean = isEnabled
    open fun isTouchExplorationEnabled(): Boolean = isTouchExplorationEnabled
    open fun addAccessibilityStateChangeListener(listener: AccessibilityStateChangeListener?): Boolean = true
    open fun removeAccessibilityStateChangeListener(listener: AccessibilityStateChangeListener?) {}
    open fun addTouchExplorationStateChangeListener(listener: TouchExplorationStateChangeListener?): Boolean = true
    open fun removeTouchExplorationStateChangeListener(listener: TouchExplorationStateChangeListener?) {}
    open fun getEnabledAccessibilityServiceList(feedbackTypeFlags: Int): List<Any> = emptyList()
    open fun interrupt() {}
    open fun sendAccessibilityEvent(event: AccessibilityEvent) {}

    companion object {
        const val FLAG_CONTENT_CONTROLS = 0x04
        const val FLAG_CONTENT_TEXT = 0x08
    }
}

/** `AccessibilityEvent`. */
class AccessibilityEvent {

    @get:JvmName("jvmEventType")
    @set:JvmName("jvmSetEventType")
    var eventType: Int = 0
    @get:JvmName("jvmPackageName")
    @set:JvmName("jvmSetPackageName")
    var packageName: CharSequence? = "com.openminis.app"
    @get:JvmName("jvmClassName")
    @set:JvmName("jvmSetClassName")
    var className: CharSequence? = null
    @get:JvmName("jvmContentDescription")
    @set:JvmName("jvmSetContentDescription")
    var contentDescription: CharSequence? = null
    @get:JvmName("jvmText")
    @set:JvmName("jvmSetText")
    var text: List<CharSequence>? = null
    @get:JvmName("jvmIsEnabled")
    @set:JvmName("jvmSetIsEnabled")
    var isEnabled: Boolean = true

    fun getEventType(): Int = eventType
    fun getPackageName(): CharSequence? = packageName
    fun getClassName(): CharSequence? = className
    fun getContentDescription(): CharSequence? = contentDescription
    fun getText(): List<CharSequence> = text ?: emptyList()
    fun getSource(): AccessibilityNodeInfo? = null
    fun recycle() {}

    companion object {
        const val TYPE_VIEW_CLICKED = 0x00000001
        const val TYPE_VIEW_LONG_CLICKED = 0x00000002
        const val TYPE_VIEW_FOCUSED = 0x00000008
        const val TYPE_WINDOW_STATE_CHANGED = 0x00000020
        const val TYPE_WINDOW_CONTENT_CHANGED = 0x00000800
        const val TYPE_ANNOUNCEMENT = 0x00004000
        const val CONTENT_CHANGE_TYPE_SUBTREE = 0x00000001
        const val CONTENT_CHANGE_TYPE_TEXT = 0x00000002
        const val CONTENT_CHANGE_TYPE_CONTENT_DESCRIPTION = 0x00000004

        @JvmStatic
        fun obtain(eventType: Int): AccessibilityEvent = AccessibilityEvent().apply { this.eventType = eventType }
    }
}
