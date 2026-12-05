package android.view

import android.content.Context
import android.os.IBinder

/**
 * `android.view.View` and `ViewGroup` on the desktop.
 *
 * There is no Android view tree on Windows: the UI is Compose, and the only
 * framework views upstream still constructs are `WebView` containers that Compose
 * then hosts. So these classes carry the state those call sites read and write —
 * visibility, size, layout params, listeners, the window token — and never draw.
 * Anything that would need a real measure/layout pass is a no-op.
 *
 * Style note: everything is a Java-style accessor pair (`setAlpha`/`getAlpha`), never
 * a Kotlin property, because a `var alpha` would generate the same JVM signatures and
 * clash. The two exceptions are [View.context], [View.parent] and [View.windowToken],
 * which upstream reads as properties and which have no accessor pair.
 */
/** What a parent needs to know about a child; the desktop tree is flat. */
interface ViewParent {
    fun requestLayout()
}

open class View(val context: Context) {

    fun interface OnClickListener {
        fun onClick(v: View)
    }

    fun interface OnLongClickListener {
        fun onLongClick(v: View): Boolean
    }

    fun interface OnTouchListener {
        fun onTouch(v: View, event: MotionEvent): Boolean
    }

    interface OnAttachStateChangeListener {
        fun onViewAttachedToWindow(v: View) {}
        fun onViewDetachedFromWindow(v: View) {}
    }

    private var visibilityValue: Int = VISIBLE
    private var enabledValue: Boolean = true
    private var clickableValue: Boolean = false
    private var focusableValue: Boolean = false
    private var selectedValue: Boolean = false
    private var alphaValue: Float = 1f
    private var translationXValue: Float = 0f
    private var translationYValue: Float = 0f
    private var scaleXValue: Float = 1f
    private var scaleYValue: Float = 1f
    private var rotationValue: Float = 0f
    private var backgroundValue: Int = 0
    private var contentDescriptionValue: CharSequence? = null
    private var tagValue: Any? = null
    private var layoutParamsValue: ViewGroup.LayoutParams =
        ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    var windowToken: IBinder? = null

    var parent: android.view.ViewParent? = null
        private set

    private var widthPx: Int = 0
    private var heightPx: Int = 0
    private var idValue: Int = NO_ID
    private val attachListeners = mutableListOf<OnAttachStateChangeListener>()

    private var onClickListener: OnClickListener? = null
    private var onLongClickListener: OnLongClickListener? = null
    private var onTouchListener: OnTouchListener? = null

    open var id: Int
        get() = idValue
        set(value) { idValue = value }

    open fun getVisibility(): Int = visibilityValue
    open fun setVisibility(visibility: Int) { visibilityValue = visibility }
    open fun isShown(): Boolean = visibilityValue == VISIBLE

    open fun setBackgroundColor(color: Int) { backgroundValue = color }
    open fun getBackgroundColor(): Int = backgroundValue
    open fun setBackgroundResource(resId: Int) {}
    open fun setBackground(background: android.graphics.drawable.Drawable?) {}
    open fun setPadding(left: Int, top: Int, right: Int, bottom: Int) {}
    open fun setPaddingRelative(start: Int, top: Int, end: Int, bottom: Int) {}
    open fun setContentDescription(contentDescription: CharSequence?) {
        contentDescriptionValue = contentDescription
    }

    open fun getContentDescription(): CharSequence? = contentDescriptionValue
    open fun setTag(tag: Any?) { tagValue = tag }
    // Android's Java accessors read as properties from Kotlin (`view.tag = x`); a
    // Kotlin getTag()/setTag() pair is not synthesised into one, so they are declared
    // as properties here. The keyed overloads stay as functions.
    open var tag: Any?
        get() = tagValue
        set(value) { tagValue = value }
    open fun setTag(key: Int, tag: Any?) { tagValue = tag }
    open fun getTag(key: Int): Any? = tagValue

    open var layoutParams: ViewGroup.LayoutParams
        get() = layoutParamsValue
        set(value) { layoutParamsValue = value }

    private fun setLayoutParamsInternal(params: ViewGroup.LayoutParams?) {
        layoutParamsValue = params
            ?: ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }


    internal fun attachToParent(parent: android.view.ViewParent?) {
        this.parent = parent
        if (parent != null) attachListeners.toList().forEach { runCatching { it.onViewAttachedToWindow(this) } }
        else attachListeners.toList().forEach { runCatching { it.onViewDetachedFromWindow(this) } }
    }

    open fun isAttachedToWindow(): Boolean = parent != null

    open fun addOnAttachStateChangeListener(listener: OnAttachStateChangeListener) { attachListeners += listener }
    open fun removeOnAttachStateChangeListener(listener: OnAttachStateChangeListener) { attachListeners -= listener }

    /**
     * `View.getWidth()`/`getHeight()` — upstream reads them as properties
     * (`LocalView.current.rootView.height`), which is the only spelling left because a
     * property and a same-named function would collide on the JVM.
     */
    val width: Int get() = widthPx
    val height: Int get() = heightPx
    open fun getMeasuredWidth(): Int = widthPx
    open fun getMeasuredHeight(): Int = heightPx
    open fun getLeft(): Int = 0
    open fun getTop(): Int = 0
    open fun getRight(): Int = widthPx
    open fun getBottom(): Int = heightPx

    open fun layout(left: Int, top: Int, right: Int, bottom: Int) {
        widthPx = right - left
        heightPx = bottom - top
    }

    open fun measure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        widthPx = MeasureSpec.getSize(widthMeasureSpec)
        heightPx = MeasureSpec.getSize(heightMeasureSpec)
    }

    open fun requestLayout() { parent?.requestLayout() }
    open fun forceLayout() {}
    open fun invalidate() {}
    open fun postInvalidate() {}
    open fun postInvalidateDelayed(delayMilliseconds: Long) {}

    open fun post(action: Runnable): Boolean {
        android.os.Handler().post(action)
        return true
    }

    open fun postDelayed(action: Runnable, delayMillis: Long): Boolean {
        android.os.Handler().postDelayed(action, delayMillis)
        return true
    }

    open fun removeCallbacks(action: Runnable) {}

    open fun setOnClickListener(listener: OnClickListener?) { onClickListener = listener }
    open fun setOnLongClickListener(listener: OnLongClickListener?) { onLongClickListener = listener }
    open fun setOnTouchListener(listener: OnTouchListener?) { onTouchListener = listener }
    open fun hasOnClickListeners(): Boolean = onClickListener != null

    open fun performClick(): Boolean {
        val listener = onClickListener ?: return false
        listener.onClick(this)
        return true
    }

    open fun performLongClick(): Boolean = onLongClickListener?.onLongClick(this) ?: false

    open fun dispatchTouchEvent(event: MotionEvent): Boolean = onTouchListener?.onTouch(this, event) ?: false

    open fun setEnabled(enabled: Boolean) { enabledValue = enabled }
    open fun isEnabled(): Boolean = enabledValue
    open fun setClickable(clickable: Boolean) { clickableValue = clickable }
    open fun setPressed(pressed: Boolean) {}
    var isClickable: Boolean
        get() = clickableValue
        set(value) { clickableValue = value }
    open fun setFocusable(focusable: Boolean) { focusableValue = focusable }
    var isFocusable: Boolean
        get() = focusableValue
        set(value) { focusableValue = value }
    open fun setFocusableInTouchMode(focusable: Boolean) { focusableValue = focusable }
    open fun requestFocus(): Boolean = true
    open fun requestFocus(direction: Int): Boolean = true
    open fun clearFocus() {}
    open fun isFocused(): Boolean = false
    open fun bringToFront() {}
    open fun setSelected(selected: Boolean) { selectedValue = selected }
    open fun isSelected(): Boolean = selectedValue
    open fun setActivated(activated: Boolean) { selectedValue = activated }
    open var alpha: Float
        get() = alphaValue
        set(value) { alphaValue = value }
    open fun setTranslationX(translationX: Float) { translationXValue = translationX }
    open fun getTranslationX(): Float = translationXValue
    open fun setTranslationY(translationY: Float) { translationYValue = translationY }
    open fun getTranslationY(): Float = translationYValue
    open fun setScaleX(scaleX: Float) { scaleXValue = scaleX }
    open fun setScaleY(scaleY: Float) { scaleYValue = scaleY }
    open fun setRotation(rotation: Float) { rotationValue = rotation }
    open fun getRotation(): Float = rotationValue
    open fun setLayerType(layerType: Int, paint: android.graphics.Paint?) {}
    open fun setWillNotDraw(willNotDraw: Boolean) {}
    open fun setOutlineProvider(provider: ViewOutlineProvider?) {}
    open fun setClipToOutline(clipToOutline: Boolean) {}
    open fun setElevation(elevation: Float) {}
    open fun setSystemUiVisibility(visibility: Int) {}
    open fun setFitsSystemWindows(fitSystemWindows: Boolean) {}
    open fun setKeepScreenOn(keepScreenOn: Boolean) {}
    open fun setSoundEffectsEnabled(enabled: Boolean) {}
    open fun setHapticFeedbackEnabled(enabled: Boolean) {}
    open fun performHapticFeedback(feedbackConstant: Int): Boolean = false
    open fun announceForAccessibility(text: CharSequence?) {}
    open fun setAccessibilityDelegate(delegate: Any?) {}
    open fun setImportantForAccessibility(mode: Int) {}
    open fun getContext(): Context = context
    val rootView: View get() = this

    open fun findViewById(id: Int): View? = if (idValue == id) this else null
    open fun setOnKeyListener(listener: Any?) {}
    open fun setOnDragListener(listener: Any?) {}
    open fun setOverScrollMode(mode: Int) {}
    open fun setScrollBarStyle(style: Int) {}
    open fun setVerticalScrollBarEnabled(enabled: Boolean) {}
    open fun setHorizontalScrollBarEnabled(enabled: Boolean) {}
    open fun setLayoutDirection(layoutDirection: Int) {}
    open fun getLayoutDirection(): Int = LAYOUT_DIRECTION_LTR
    open fun setTextDirection(direction: Int) {}

    fun requireContext(): Context = context

    object MeasureSpec {
        const val UNSPECIFIED = 0
        const val EXACTLY = 1 shl 30
        const val AT_MOST = 2 shl 30
        const val MODE_SHIFT = 30
        const val MODE_MASK = 0x3 shl MODE_SHIFT

        @JvmStatic
        fun makeMeasureSpec(size: Int, mode: Int): Int = size + mode

        @JvmStatic
        fun getMode(measureSpec: Int): Int = measureSpec and MODE_MASK

        @JvmStatic
        fun getSize(measureSpec: Int): Int = measureSpec and MODE_MASK.inv()
    }

    companion object {
        const val NO_ID = -1
        const val VISIBLE = 0
        const val INVISIBLE = 4
        const val GONE = 8
        const val LAYOUT_DIRECTION_LTR = 0
        const val LAYOUT_DIRECTION_RTL = 1
        const val LAYOUT_DIRECTION_INHERIT = 2
        const val LAYOUT_DIRECTION_LOCALE = 3
        const val LAYER_TYPE_NONE = 0
        const val LAYER_TYPE_SOFTWARE = 1
        const val LAYER_TYPE_HARDWARE = 2
        const val OVER_SCROLL_ALWAYS = 0
        const val OVER_SCROLL_IF_CONTENT_SCROLLS = 1
        const val OVER_SCROLL_NEVER = 2
        const val SYSTEM_UI_FLAG_VISIBLE = 0
        const val SYSTEM_UI_FLAG_FULLSCREEN = 0x00000004
        const val SYSTEM_UI_FLAG_HIDE_NAVIGATION = 0x00000002
        const val SYSTEM_UI_FLAG_LIGHT_STATUS_BAR = 0x00002000
        const val IMPORTANT_FOR_ACCESSIBILITY_AUTO = 0
        const val IMPORTANT_FOR_ACCESSIBILITY_YES = 1
        const val IMPORTANT_FOR_ACCESSIBILITY_NO = 2
    }
}

/**
 * `android.view.ViewGroup`. Children are held in an ordered list so a ported
 * container can add, remove and count them; there is no measure pass to run.
 */
open class ViewGroup(context: Context) : View(context), android.view.ViewParent {

    private val children = mutableListOf<View>()
    private var clipChildrenValue: Boolean = true
    private var clipToPaddingValue: Boolean = true

    open fun getChildCount(): Int = children.size

    open fun getChildAt(index: Int): View? = children.getOrNull(index)

    open fun addView(child: View) {
        addView(child, -1, child.layoutParams)
    }

    open fun addView(child: View, params: LayoutParams?) {
        addView(child, -1, params)
    }

    open fun addView(child: View, index: Int) {
        addView(child, index, child.layoutParams)
    }

    open fun addView(child: View, width: Int, height: Int) {
        addView(child, -1, LayoutParams(width, height))
    }

    open fun addView(child: View, index: Int, params: LayoutParams?) {
        child.layoutParams = params ?: LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        if (index < 0 || index >= children.size) children += child else children.add(index, child)
        child.attachToParent(this)
    }

    open fun removeView(child: View?) {
        if (child != null && children.remove(child)) child.attachToParent(null)
    }

    open fun removeViewAt(index: Int) {
        children.removeAt(index).attachToParent(null)
    }

    open fun removeViewInLayout(child: View?) = removeView(child)

    open fun removeAllViews() {
        children.forEach { it.attachToParent(null) }
        children.clear()
    }

    open fun indexOfChild(child: View?): Int = if (child == null) -1 else children.indexOf(child)

    fun getChildren(): List<View> = children.toList()

    open fun setClipChildren(clipChildren: Boolean) { clipChildrenValue = clipChildren }
    open fun setClipToPadding(clipToPadding: Boolean) { clipToPaddingValue = clipToPadding }
    open fun setDescendantFocusability(focusability: Int) {}
    open fun setMotionEventSplittingEnabled(enabled: Boolean) {}
    open fun setTransitionGroup(isTransitionGroup: Boolean) {}
    open fun shouldDelayChildPressedState(): Boolean = false
    open fun dispatchDetachedFromWindow() {}

    override fun findViewById(id: Int): View? =
        super.findViewById(id) ?: children.firstNotNullOfOrNull { it.findViewById(id) }

    override fun requestLayout() {
        super.requestLayout()
        children.forEach { runCatching { it.requestLayout() } }
    }

    open fun generateLayoutParams(attrs: android.util.AttributeSet?): LayoutParams =
        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    open fun generateDefaultLayoutParams(): LayoutParams =
        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)

    open fun checkLayoutParams(params: LayoutParams?): Boolean = params != null

    open fun setLayoutTransition(transition: Any?) {}

    open fun setOnHierarchyChangeListener(listener: OnHierarchyChangeListener?) {}

    interface OnHierarchyChangeListener {
        fun onChildViewAdded(parent: View?, child: View?)
        fun onChildViewRemoved(parent: View?, child: View?)
    }

    /** `ViewGroup.LayoutParams` — the desktop keeps `MATCH_PARENT`/`WRAP_CONTENT`. */
    open class LayoutParams(var width: Int, var height: Int) {
        var gravity: Int = 0
        var layoutAnimationParameters: Any? = null

        open fun setMargins(left: Int, top: Int, right: Int, bottom: Int) {}
        open fun resolveLayoutDirection(layoutDirection: Int) {}

        companion object {
            const val MATCH_PARENT = -1
            const val FILL_PARENT = -1
            const val WRAP_CONTENT = -2
        }
    }

    open class MarginLayoutParams(width: Int, height: Int) : LayoutParams(width, height) {
        var leftMargin: Int = 0
        var topMargin: Int = 0
        var rightMargin: Int = 0
        var bottomMargin: Int = 0
        @get:JvmName("jvmMarginStart")
        @set:JvmName("jvmSetMarginStart")
        var marginStart: Int = 0
        @get:JvmName("jvmMarginEnd")
        @set:JvmName("jvmSetMarginEnd")
        var marginEnd: Int = 0

        override fun setMargins(left: Int, top: Int, right: Int, bottom: Int) {
            leftMargin = left
            topMargin = top
            rightMargin = right
            bottomMargin = bottom
        }

        open fun setMarginStart(start: Int) { marginStart = start }
        open fun setMarginEnd(end: Int) { marginEnd = end }
        fun getMarginStart(): Int = marginStart
        fun getMarginEnd(): Int = marginEnd
    }
}

/** `android.view.ViewOutlineProvider` — no outline pass exists on the desktop. */
abstract class ViewOutlineProvider {
    abstract fun getOutline(view: View, outline: android.graphics.Outline)

    companion object {
        @JvmField
        val BACKGROUND: ViewOutlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {}
        }

        @JvmField
        val BOUNDS: ViewOutlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {}
        }

        @JvmField
        val PADDED_BOUNDS: ViewOutlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {}
        }
    }
}
