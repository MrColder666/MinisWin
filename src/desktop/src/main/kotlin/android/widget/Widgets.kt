package android.widget

import android.content.Context
import android.view.View
import android.view.ViewGroup

/**
 * Classic Android widgets. The Windows UI is Compose, so these exist so that
 * ported code which names a widget type (a `WebView` container, a scroll host in
 * a preview screen) still compiles. They carry the small amount of state that
 * ported call sites actually read/write and never draw anything.
 */

open class TextView(context: Context) : View(context) {
    @get:JvmName("jvmText")
    @set:JvmName("jvmSetText")
    var text: CharSequence = ""

    @get:JvmName("jvmTextSize")
    @set:JvmName("jvmSetTextSize")
    var textSize: Float = 14f

    fun setText(text: CharSequence?) {
        this.text = text ?: ""
    }

    fun setText(resId: Int) {
        this.text = context.getString(resId)
    }

    fun getText(): CharSequence = text

    fun setTextSize(size: Float) {
        textSize = size
    }

    /** Row styling: a plain TextView has no gravity/background on the desktop. */
    var gravity: Int = 0

    var background: Any? = null

    fun setGravity(value: Int) {
        gravity = value
    }

    /** `TextView.setTextSize(unit, size)`: units are ignored, sp is assumed. */
    fun setTextSize(unit: Int, size: Float) {
        textSize = if (unit == android.util.TypedValue.COMPLEX_UNIT_PX) size else size
    }

    fun setTextColor(color: Int) {}
    fun setTextIsSelectable(selectable: Boolean) {}
    fun setSingleLine(singleLine: Boolean = true) {}
    fun setMaxLines(maxLines: Int) {}
    fun append(text: CharSequence?) {
        this.text = this.text.toString() + (text ?: "")
    }
}

open class EditText(context: Context) : TextView(context) {
    @get:JvmName("jvmHint")
    @set:JvmName("jvmSetHint")
    var hint: CharSequence = ""
        private set

    fun setHint(hint: CharSequence?) {
        this.hint = hint ?: ""
    }

    fun setSelection(index: Int) {}
    fun getSelectionStart(): Int = text.length
    fun setInputType(type: Int) {}
}

open class CheckBox(context: Context) : TextView(context) {
    // `isChecked` is a property in Kotlin (Android's isChecked()/setChecked() pair is
    // only synthesised for Java classes).
    var isChecked: Boolean = false
}

open class ImageView(context: Context) : View(context) {
    @get:JvmName("jvmScaleType")
    @set:JvmName("jvmSetScaleType")
    var scaleType: Int = 0
        private set

    fun setImageResource(resId: Int) {}
    fun setScaleType(type: Int) {
        scaleType = type
    }
}

open class ScrollView(context: Context) : ViewGroup(context) {
    fun setFillViewport(fill: Boolean) {}
    fun fullScroll(direction: Int): Boolean = false
    fun smoothScrollTo(x: Int, y: Int) {}
    fun getScrollY(): Int = 0
}

open class FrameLayout(context: Context) : ViewGroup(context)

open class LinearLayout(context: Context) : ViewGroup(context) {
    @get:JvmName("jvmOrientation")
    @set:JvmName("jvmSetOrientation")
    var orientation: Int = HORIZONTAL

    fun setOrientation(orientation: Int) {
        this.orientation = orientation
    }

    fun setGravity(gravity: Int) {}
    fun setWeightSum(sum: Float) {}

    companion object {
        const val HORIZONTAL = 0
        const val VERTICAL = 1
    }
}

/** Present in the port list only as a type; no call site reads a clock. */
open class Chronometer(context: Context) : TextView(context) {
    fun setBase(base: Long) {}
    fun start() {}
    fun stop() {}
}
