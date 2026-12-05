package android.widget

import android.content.Context
import android.view.Gravity
import android.view.View

/**
 * `android.widget.Toast` on the desktop.
 *
 * Windows has no floating toast window owned by the framework, so a shown Toast
 * is handed to [ToastSink] — the desktop shell installs a handler that renders a
 * Compose snackbar/toast overlay. Without a sink it falls back to the console, so
 * ported code that toasts still runs headless (tests, CLI).
 */
class Toast private constructor(private val context: Context) {

    var duration: Int = LENGTH_SHORT
        private set

    var text: CharSequence? = null
        private set

    var gravity: Int = Gravity.BOTTOM
        private set

    var xOffset: Int = 0
        private set

    var yOffset: Int = 0
        private set

    private var customView: View? = null

    fun setDuration(duration: Int) {
        this.duration = duration
    }

    fun setText(text: CharSequence?) {
        this.text = text
    }

    fun setView(view: View?) {
        customView = view
    }

    fun setGravity(gravity: Int, xOffset: Int, yOffset: Int) {
        this.gravity = gravity
        this.xOffset = xOffset
        this.yOffset = yOffset
    }

    fun getGravity(): Int = gravity
    fun getXOffset(): Int = xOffset
    fun getYOffset(): Int = yOffset
    fun getView(): View? = customView
    fun getDuration(): Int = duration

    fun show() {
        val sink = ToastSink.handler
        if (sink != null) {
            runCatching { sink(this) }
        } else {
            println("[toast] ${text ?: ""}")
        }
    }

    fun cancel() {}

    companion object {
        const val LENGTH_SHORT = 0
        const val LENGTH_LONG = 1

        @JvmStatic
        fun makeText(context: Context, text: CharSequence, duration: Int): Toast =
            Toast(context).apply {
                this.text = text
                this.duration = duration
            }

        @JvmStatic
        fun makeText(context: Context, resId: Int, duration: Int): Toast =
            makeText(context, context.getString(resId), duration)
    }
}

/**
 * Where shown toasts go. The desktop shell assigns [handler] once when the main
 * window exists; leaving it null keeps ported code runnable without a UI.
 */
object ToastSink {
    var handler: ((Toast) -> Unit)? = null
}
