package android.view

import android.content.Context
import android.os.IBinder

/**
 * `android.view.Display`, `WindowManager`, `Window`, input devices, keys and the
 * assorted gesture/menu types.
 *
 * The Compose window owns the real surface, so [WindowManager] keeps window state
 * (flags, title, layout params) and never adds views; [Display] reports the AWT
 * screen's pixel size and refresh rate, which is real data on Windows.
 *
 * Accessors are Java-style throughout except [Display.refreshRate], which upstream
 * reads as a property (`display.refreshRate`) — the same synthetic-property form it
 * would get from the Android class.
 */

open class Display(private val awtDevice: java.awt.GraphicsDevice? = null) {

    /** Upstream formats this directly: `"%.0f".format(display.refreshRate)`. */
    val refreshRate: Float = runCatching {
        awtDevice?.displayMode?.refreshRate?.toFloat() ?: 60f
    }.getOrDefault(60f)

    private var rotationValue: Int = ROTATION_0
    private var stateValue: Int = STATE_ON
    private var nameValue: String = "DISPLAY"

    fun getWidth(): Int = size().first
    fun getHeight(): Int = size().second
    fun getRealWidth(): Int = size().first
    fun getRealHeight(): Int = size().second
    fun getMaximumSizeDimension(): Int = maxOf(size().first, size().second)
    fun getDisplayId(): Int = DEFAULT_DISPLAY
    fun getRotation(): Int = rotationValue
    fun getState(): Int = stateValue
    fun getName(): String = nameValue
    fun isValid(): Boolean = true
    fun isHdr(): Boolean = false

    fun getSize(size: android.graphics.Point) {
        val (w, h) = size()
        size.x = w
        size.y = h
    }

    fun getRealSize(size: android.graphics.Point) = getSize(size)

    private fun size(): Pair<Int, Int> = runCatching {
        val mode = awtDevice?.displayMode
        (mode?.width ?: 1280) to (mode?.height ?: 800)
    }.getOrDefault(1280 to 800)

    companion object {
        const val DEFAULT_DISPLAY = 0
        const val STATE_UNKNOWN = 0
        const val STATE_OFF = 1
        const val STATE_ON = 2
        const val STATE_DOZE = 3
        const val STATE_DOZE_SUSPEND = 4
        const val STATE_VR = 5
        const val STATE_ON_SUSPEND = 6
        const val ROTATION_0 = 0
        const val ROTATION_90 = 1
        const val ROTATION_180 = 2
        const val ROTATION_270 = 3

        @JvmStatic
        fun getDefaultDisplay(): Display = Display()
    }
}

/** `android.view.WindowManager`: parameters are recorded, no window is added. */
open class WindowManager {

    private val views = mutableListOf<View>()

    val defaultDisplay: Display get() = Display()

    open fun addView(view: View, params: LayoutParams?) {
        views += view
        view.windowToken = TOKEN
    }

    open fun addView(view: View) = addView(view, null)

    open fun updateViewLayout(view: View, params: LayoutParams?) {}
    open fun removeView(view: View) { views -= view }
    open fun removeViewImmediate(view: View) = removeView(view)
    fun getViews(): List<View> = views.toList()

    /** `WindowManager.LayoutParams`: only the flags upstream sets are modelled. */
    open class LayoutParams(var width: Int = MATCH_PARENT, var height: Int = MATCH_PARENT) {
        var x: Int = 0
        var y: Int = 0
        var gravity: Int = 0
        var flags: Int = 0
        var type: Int = TYPE_APPLICATION
        var alpha: Float = 1f
        var dimAmount: Float = 0f
        var softInputMode: Int = 0
        var format: Int = 0
        var screenBrightness: Float = -1f
        var title: CharSequence? = null
        var token: IBinder? = null

        open fun copy(): LayoutParams = LayoutParams(width, height).also {
            it.flags = flags
            it.gravity = gravity
            it.type = type
        }

        companion object {
            const val MATCH_PARENT = -1
            const val FILL_PARENT = -1
            const val WRAP_CONTENT = -2

            const val FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS = 0x80000000.toInt()
            const val FLAG_TRANSLUCENT_STATUS = 0x04000000
            const val FLAG_TRANSLUCENT_NAVIGATION = 0x08000000
            const val FLAG_FULLSCREEN = 0x00000400
            const val FLAG_LAYOUT_NO_LIMITS = 0x00000200
            const val FLAG_LAYOUT_IN_SCREEN = 0x00000100
            const val FLAG_LAYOUT_INSET_DECOR = 0x00010000
            const val FLAG_NOT_FOCUSABLE = 0x00000008
            const val FLAG_NOT_TOUCHABLE = 0x00000010
            const val FLAG_NOT_TOUCH_MODAL = 0x00000020
            const val FLAG_KEEP_SCREEN_ON = 0x00000080
            const val FLAG_SECURE = 0x00002000
            const val FLAG_HARDWARE_ACCELERATED = 0x01000000
            const val FLAG_ALT_FOCUSABLE_IM = 0x00020000
            const val FLAG_DIM_BEHIND = 0x00000002

            const val TYPE_APPLICATION = 2
            const val TYPE_APPLICATION_PANEL = 1000
            const val TYPE_APPLICATION_OVERLAY = 2038
            const val TYPE_PHONE = 2002
            const val TYPE_SYSTEM_ALERT = 2003

            const val SOFT_INPUT_STATE_UNSPECIFIED = 0
            const val SOFT_INPUT_STATE_UNCHANGED = 1
            const val SOFT_INPUT_STATE_HIDDEN = 2
            const val SOFT_INPUT_STATE_ALWAYS_HIDDEN = 3
            const val SOFT_INPUT_STATE_VISIBLE = 4
            const val SOFT_INPUT_STATE_ALWAYS_VISIBLE = 5
            const val SOFT_INPUT_ADJUST_RESIZE = 0x10
            const val SOFT_INPUT_ADJUST_PAN = 0x20
            const val SOFT_INPUT_ADJUST_NOTHING = 0x30
        }
    }

    companion object {
        private val TOKEN: IBinder = object : IBinder {}

        /**
         * Android exposes this on Context; upstream reaches it through
         * `context.getSystemService(WINDOW_SERVICE)`, and the shim Context maps that
         * here.
         */
        const val LAYOUT_INFLATER_SERVICE = "layout_inflater"
    }
}

/**
 * `android.view.Window`: the decoration state a ported screen pokes at (status bar
 * tint, soft-input mode, flags). The Compose window applies what it can at startup;
 * everything else is recorded and ignored.
 */
open class Window {

    private var statusBarColorValue: Int = 0
    private var navigationBarColorValue: Int = 0
    private var flagsValue: Int = 0
    private var softInputModeValue: Int = 0
    private var decorViewValue: View? = null

    val attributes: WindowManager.LayoutParams = WindowManager.LayoutParams()

    open fun addFlags(flags: Int) { flagsValue = flagsValue or flags }
    open fun clearFlags(flags: Int) { flagsValue = flagsValue and flags.inv() }

    open fun setFlags(flags: Int, mask: Int) {
        flagsValue = (flagsValue and mask.inv()) or (flags and mask)
    }

    // Kotlin sees Android's Java getters/setters as `window.statusBarColor`; declaring
    // them as properties keeps that spelling compiling (a Kotlin getStatusBarColor()
    // function is NOT synthesised into a property).
    open var statusBarColor: Int
        get() = statusBarColorValue
        set(value) { statusBarColorValue = value }
    open var navigationBarColor: Int
        get() = navigationBarColorValue
        set(value) { navigationBarColorValue = value }
    open var navigationBarDividerColor: Int = 0
    open fun setSoftInputMode(mode: Int) { softInputModeValue = mode }
    open fun getSoftInputMode(): Int = softInputModeValue
    open fun setBackgroundDrawable(drawable: android.graphics.drawable.Drawable?) {}
    open fun setDimAmount(amount: Float) {}
    open fun setLayout(width: Int, height: Int) {}
    open fun setGravity(gravity: Int) {}
    open fun setDecorFitsSystemWindows(fits: Boolean) {}
    val decorView: View? get() = decorViewValue

    open fun getDecorView(): View? = decorViewValue
    open fun peekDecorView(): View? = decorViewValue
    open fun setTitle(title: CharSequence?) {}
    open fun setStatusBarContrastEnforced(enforce: Boolean) {}
    open fun setNavigationBarContrastEnforced(enforce: Boolean) {}
}

/** `android.view.Gravity`. */
object Gravity {
    const val NO_GRAVITY = 0x0000
    const val TOP = 0x30
    const val BOTTOM = 0x50
    const val LEFT = 0x03
    const val RIGHT = 0x05
    const val CENTER_VERTICAL = 0x10
    const val CENTER_HORIZONTAL = 0x01
    const val CENTER = 0x11
    const val START = 0x00800003
    const val END = 0x00800005
    const val FILL_VERTICAL = TOP or BOTTOM
    const val FILL_HORIZONTAL = LEFT or RIGHT
    const val FILL = FILL_VERTICAL or FILL_HORIZONTAL

    @JvmStatic
    fun getAbsoluteGravity(gravity: Int, layoutDirection: Int): Int = gravity

    @JvmStatic
    fun isVertical(gravity: Int): Boolean = gravity and FILL_VERTICAL != 0

    @JvmStatic
    fun isHorizontal(gravity: Int): Boolean = gravity and FILL_HORIZONTAL != 0
}

/** `android.view.InputDevice` — what Windows reports for a keyboard/mouse pair. */
class InputDevice private constructor(private val id: Int) {

    private var nameValue: String = "Windows input device"
    private var virtualValue: Boolean = false
    private var externalValue: Boolean = true
    private var sourcesValue: Int = SOURCE_KEYBOARD or SOURCE_MOUSE
    private var keyboardTypeValue: Int = KEYBOARD_TYPE_ALPHABETIC
    private var vendorIdValue: Int = 0
    private var productIdValue: Int = 0

    fun getId(): Int = id
    fun getName(): String = nameValue
    fun getSources(): Int = sourcesValue

    /** Upstream reads these as properties; the getters keep distinct JVM names. */
    @get:JvmName("inputDeviceSources")
    val sources: Int get() = sourcesValue
    fun supportsSource(source: Int): Boolean = sourcesValue and source != 0
    @get:JvmName("inputDeviceIsVirtual")
    val isVirtual: Boolean get() = virtualValue

    @get:JvmName("inputDeviceIsExternal")
    val isExternal: Boolean get() = externalValue
    fun getKeyboardType(): Int = keyboardTypeValue

    @get:JvmName("inputDeviceKeyboardType")
    val keyboardType: Int get() = keyboardTypeValue
    fun getVendorId(): Int = vendorIdValue
    fun getProductId(): Int = productIdValue
    fun getControllerNumber(): Int = id
    fun getDescriptor(): String = "desktop-input-$id"
    fun hasMicrophone(): Boolean = false
    fun getMotionRange(axis: Int): Any? = null

    companion object {
        const val SOURCE_CLASS_BUTTON = 0x00000001
        const val SOURCE_CLASS_POINTER = 0x00000002
        const val SOURCE_CLASS_TRACKBALL = 0x00000004
        const val SOURCE_CLASS_POSITION = 0x00000008
        const val SOURCE_CLASS_JOYSTICK = 0x00000010
        const val SOURCE_UNKNOWN = 0x00000000
        const val SOURCE_KEYBOARD = 0x00000101
        const val SOURCE_DPAD = 0x00000201
        const val SOURCE_GAMEPAD = 0x00000401
        const val SOURCE_TOUCHSCREEN = 0x00001002
        const val SOURCE_MOUSE = 0x00002002
        const val SOURCE_STYLUS = 0x00004002
        const val SOURCE_TRACKBALL = 0x00010004
        const val SOURCE_TOUCHPAD = 0x00100008
        const val SOURCE_JOYSTICK = 0x01000010
        const val SOURCE_HDMI = 0x02000001

        const val KEYBOARD_TYPE_UNDEFINED = -1
        const val KEYBOARD_TYPE_NONE = 0
        const val KEYBOARD_TYPE_NON_ALPHABETIC = 1
        const val KEYBOARD_TYPE_ALPHABETIC = 2

        @JvmStatic
        fun getDeviceIds(): IntArray = intArrayOf(0)

        @JvmStatic
        fun getDevice(id: Int): InputDevice? = if (id == 0) InputDevice(0) else null
    }
}

/** `android.view.KeyEvent`. */
open class KeyEvent(private val actionValue: Int, private val code: Int) {

    open fun getAction(): Int = actionValue
    open fun getKeyCode(): Int = code
    open fun getRepeatCount(): Int = 0
    open fun getEventTime(): Long = System.currentTimeMillis()
    open fun getDownTime(): Long = System.currentTimeMillis()
    open fun getMetaState(): Int = 0
    open fun getDeviceId(): Int = 0
    open fun getSource(): Int = InputDevice.SOURCE_KEYBOARD
    open fun isCtrlPressed(): Boolean = false
    open fun isShiftPressed(): Boolean = false
    open fun isAltPressed(): Boolean = false
    open fun isMetaPressed(): Boolean = false
    open fun isPrintingKey(): Boolean = code in KEYCODE_A..KEYCODE_Z

    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MULTIPLE = 2
        const val META_SHIFT_ON = 0x1
        const val META_ALT_ON = 0x02
        const val META_CTRL_ON = 0x1000
        const val META_META_ON = 0x10000

        const val KEYCODE_UNKNOWN = 0
        const val KEYCODE_HOME = 3
        const val KEYCODE_BACK = 4
        const val KEYCODE_A = 29
        const val KEYCODE_Z = 54
        const val KEYCODE_TAB = 61
        const val KEYCODE_SPACE = 62
        const val KEYCODE_ENTER = 66
        const val KEYCODE_DEL = 67
        const val KEYCODE_MENU = 82
        const val KEYCODE_ESCAPE = 111
        const val KEYCODE_VOLUME_UP = 24
        const val KEYCODE_VOLUME_DOWN = 25

        @JvmStatic
        fun keyCodeToString(keyCode: Int): String = "KEYCODE_$keyCode"
    }
}

/** `android.view.HapticFeedbackConstants` — a desktop has nothing to vibrate. */
object HapticFeedbackConstants {
    const val LONG_PRESS = 0
    const val VIRTUAL_KEY = 1
    const val KEYBOARD_TAP = 3
    const val CLOCK_TICK = 4
    const val CONTEXT_CLICK = 6
    const val TEXT_HANDLE_MOVE = 9
    const val GESTURE_START = 12
    const val GESTURE_END = 13
    const val CONFIRM = 16
    const val REJECT = 17
    const val NO_HAPTICS = -1
}

/** `android.view.FrameMetrics` — frame timing is measured by Compose, not here. */
class FrameMetrics {
    fun getMetric(metricId: Int): Long = 0L

    companion object {
        const val UNKNOWN_DELAY_DURATION = 0
        const val INPUT_HANDLING_DURATION = 1
        const val ANIMATION_DURATION = 2
        const val LAYOUT_MEASURE_DURATION = 3
        const val DRAW_DURATION = 4
        const val SYNC_DURATION = 5
        const val COMMAND_ISSUE_DURATION = 6
        const val SWAP_BUFFERS_DURATION = 7
        const val TOTAL_DURATION = 8
        const val FIRST_DRAW_FRAME = 9
    }
}

/** `android.view.SurfaceView` — the only Surface holder upstream names. */
open class SurfaceView(context: Context) : View(context)

/**
 * `android.view.PixelCopy`: copying pixels out of a window is a Compose/Android
 * concern, so every request completes with "source invalid" rather than hanging.
 */
object PixelCopy {

    fun interface OnPixelCopyFinishedListener {
        fun onPixelCopyFinished(copyResult: Int)
    }

    const val SUCCESS = 0
    const val ERROR_UNKNOWN = 1
    const val ERROR_TIMEOUT = 2
    const val ERROR_SOURCE_INVALID = 3
    const val ERROR_SOURCE_NO_DATA = 4
    const val ERROR_DESTINATION_INVALID = 5

    @JvmStatic
    fun request(source: SurfaceView, dest: android.graphics.Bitmap, listener: OnPixelCopyFinishedListener) {
        listener.onPixelCopyFinished(ERROR_SOURCE_INVALID)
    }

    @JvmStatic
    fun request(
        source: SurfaceView,
        srcRect: android.graphics.Rect?,
        dest: android.graphics.Bitmap,
        listener: OnPixelCopyFinishedListener,
    ) {
        listener.onPixelCopyFinished(ERROR_SOURCE_INVALID)
    }

    @JvmStatic
    fun request(window: Window, dest: android.graphics.Bitmap, listener: OnPixelCopyFinishedListener) {
        listener.onPixelCopyFinished(ERROR_SOURCE_INVALID)
    }
}

/** `android.view.GestureDetector`. */
open class GestureDetector(context: Context?, listener: OnGestureListener?) {

    private var longpressEnabled: Boolean = true

    open fun isLongpressEnabled(): Boolean = longpressEnabled

    open fun onTouchEvent(event: MotionEvent): Boolean = false

    open fun setOnDoubleTapListener(listener: OnDoubleTapListener?) {}

    open fun setIsLongpressEnabled(enabled: Boolean) {
        longpressEnabled = enabled
    }

    interface OnGestureListener {
        fun onDown(e: MotionEvent): Boolean
        fun onShowPress(e: MotionEvent) {}
        fun onSingleTapUp(e: MotionEvent): Boolean
        fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean
        fun onLongPress(e: MotionEvent) {}
        fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean
    }

    interface OnDoubleTapListener {
        fun onSingleTapConfirmed(e: MotionEvent): Boolean
        fun onDoubleTap(e: MotionEvent): Boolean
        fun onDoubleTapEvent(e: MotionEvent): Boolean
    }

    class SimpleOnGestureListener : OnGestureListener, OnDoubleTapListener {
        override fun onDown(e: MotionEvent): Boolean = false
        override fun onSingleTapUp(e: MotionEvent): Boolean = false
        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean = false
        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean = false
        override fun onSingleTapConfirmed(e: MotionEvent): Boolean = false
        override fun onDoubleTap(e: MotionEvent): Boolean = false
        override fun onDoubleTapEvent(e: MotionEvent): Boolean = false
    }
}

/** `android.view.Menu` / `MenuItem` / `ActionMode` — the Compose shell owns the toolbar. */
interface Menu {
    fun add(title: CharSequence?): MenuItem
    fun add(groupId: Int, itemId: Int, order: Int, title: CharSequence?): MenuItem
    fun findItem(id: Int): MenuItem?
    fun size(): Int
    fun clear()
    fun removeItem(id: Int)
}

interface MenuItem {
    fun getTitle(): CharSequence?
    fun setTitle(title: CharSequence?): MenuItem
    fun getItemId(): Int
    fun setIcon(resId: Int): MenuItem
    fun setVisible(visible: Boolean): MenuItem
    fun setOnMenuItemClickListener(listener: OnMenuItemClickListener?): MenuItem

    fun interface OnMenuItemClickListener {
        fun onMenuItemClick(item: MenuItem): Boolean
    }
}

interface ActionMode {
    fun finish()
    fun setTitle(title: CharSequence?): ActionMode
    fun getMenu(): Menu?
}
