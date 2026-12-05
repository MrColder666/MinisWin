package android.view

/**
 * `android.view.MotionEvent`.
 *
 * Ported WebView containers call `MotionEvent.obtain(...)` to forward a Compose
 * pointer event into a framework view, so the class has to be constructible and
 * carry real coordinates. Nothing dispatches on it afterwards, but the getters
 * return what was put in, which is what the ported gesture code reads.
 */
class MotionEvent private constructor(
    private var downTimeValue: Long,
    private var eventTimeValue: Long,
    private var actionValue: Int,
    private var metaStateValue: Int,
) {

    private val xs = mutableListOf<Float>()
    private val ys = mutableListOf<Float>()
    private var rawX: Float = 0f
    private var rawY: Float = 0f
    private var pressure: Float = 1f
    private var size: Float = 1f
    private var deviceId: Int = 0
    private var source: Int = InputDevice.SOURCE_TOUCHSCREEN
    private var edgeFlags: Int = 0
    private var pointerIds = mutableListOf(0)
    private var pointerToolTypes = mutableListOf(TOOL_TYPE_FINGER)
    private var precisionX: Float = 1f
    private var precisionY: Float = 1f
    private var buttonState: Int = 0

    fun getDownTime(): Long = downTimeValue
    fun getEventTime(): Long = eventTimeValue
    fun getAction(): Int = actionValue
    fun getActionMasked(): Int = actionValue and ACTION_POINTER_INDEX_MASK.inv()
    fun getActionIndex(): Int = (actionValue and ACTION_POINTER_INDEX_MASK) shr ACTION_POINTER_INDEX_SHIFT
    fun getMetaState(): Int = metaStateValue
    fun getEdgeFlags(): Int = edgeFlags
    fun getDeviceId(): Int = deviceId
    fun setDeviceId(id: Int) { deviceId = id }
    fun getSource(): Int = source
    fun setSource(source: Int) { this.source = source }
    fun getPointerCount(): Int = xs.size.coerceAtLeast(1)
    fun getPointerId(pointerIndex: Int): Int = pointerIds.getOrElse(pointerIndex) { 0 }
    fun getToolType(pointerIndex: Int): Int = pointerToolTypes.getOrElse(pointerIndex) { TOOL_TYPE_FINGER }
    fun getX(): Float = xs.firstOrNull() ?: 0f
    fun getY(): Float = ys.firstOrNull() ?: 0f
    fun getX(pointerIndex: Int): Float = xs.getOrElse(pointerIndex) { 0f }
    fun getY(pointerIndex: Int): Float = ys.getOrElse(pointerIndex) { 0f }
    fun getRawX(): Float = rawX
    fun getRawY(): Float = rawY
    fun getPressure(): Float = pressure
    fun getPressure(pointerIndex: Int): Float = pressure
    fun getSize(): Float = size
    fun getPrecisionX(pointerIndex: Int): Float = precisionX
    fun getPrecisionY(pointerIndex: Int): Float = precisionY
    fun getButtonState(): Int = buttonState

    fun setAction(action: Int) { actionValue = action }
    fun setEdgeFlags(flags: Int) { edgeFlags = flags }

    fun offsetLocation(deltaX: Float, deltaY: Float) {
        for (i in xs.indices) {
            xs[i] += deltaX
            ys[i] += deltaY
        }
    }

    fun setLocation(x: Float, y: Float) {
        if (xs.isEmpty()) {
            xs += x
            ys += y
        } else {
            xs[0] = x
            ys[0] = y
        }
        rawX = x
        rawY = y
    }

    fun transform(matrix: android.graphics.Matrix) {}

    fun recycle() {}

    fun isTouchEvent(): Boolean = source and InputDevice.SOURCE_CLASS_POINTER != 0

    override fun toString(): String = "MotionEvent(action=$actionValue, x=$rawX, y=$rawY)"

    companion object {
        const val ACTION_DOWN = 0
        const val ACTION_UP = 1
        const val ACTION_MOVE = 2
        const val ACTION_CANCEL = 3
        const val ACTION_OUTSIDE = 4
        const val ACTION_POINTER_DOWN = 5
        const val ACTION_POINTER_UP = 6
        const val ACTION_HOVER_MOVE = 7
        const val ACTION_SCROLL = 8
        const val ACTION_HOVER_ENTER = 9
        const val ACTION_HOVER_EXIT = 10
        const val ACTION_POINTER_INDEX_SHIFT = 8
        const val ACTION_POINTER_INDEX_MASK = 0xFF00
        const val ACTION_MASK = 0xFF

        const val TOOL_TYPE_UNKNOWN = 0
        const val TOOL_TYPE_FINGER = 1
        const val TOOL_TYPE_STYLUS = 2
        const val TOOL_TYPE_MOUSE = 3
        const val TOOL_TYPE_ERASER = 4

        const val EDGE_TOP = 0x00000001
        const val EDGE_BOTTOM = 0x00000002
        const val EDGE_LEFT = 0x00000004
        const val EDGE_RIGHT = 0x00000008

        @JvmStatic
        fun obtain(downTime: Long, eventTime: Long, action: Int, x: Float, y: Float, metaState: Int): MotionEvent =
            MotionEvent(downTime, eventTime, action, metaState).apply { setLocation(x, y) }

        @JvmStatic
        fun obtain(
            downTime: Long,
            eventTime: Long,
            action: Int,
            x: Float,
            y: Float,
            pressure: Float,
            size: Float,
            metaState: Int,
            xPrecision: Float,
            yPrecision: Float,
            deviceId: Int,
            edgeFlags: Int,
        ): MotionEvent = MotionEvent(downTime, eventTime, action, metaState).apply {
            setLocation(x, y)
            this.pressure = pressure
            this.size = size
            this.precisionX = xPrecision
            this.precisionY = yPrecision
            this.deviceId = deviceId
            this.edgeFlags = edgeFlags
        }

        @JvmStatic
        fun obtain(event: MotionEvent): MotionEvent =
            MotionEvent(event.downTimeValue, event.eventTimeValue, event.actionValue, event.metaStateValue).apply {
                xs.addAll(event.xs)
                ys.addAll(event.ys)
                setLocation(event.rawX, event.rawY)
            }

        @JvmStatic
        fun obtainNoHistory(event: MotionEvent): MotionEvent? = null

        @JvmStatic
        fun actionToString(action: Int): String = "ACTION_$action"
    }
}
