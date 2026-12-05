package android.view

/**
 * `android.view.ViewConfiguration` on the desktop. Upstream reads the two gesture
 * timings (long-press and double-tap) to decide whether a tap is a tap; the values
 * are the framework's defaults.
 */
object ViewConfiguration {

    @JvmStatic fun getLongPressTimeout(): Int = 500

    @JvmStatic fun getDoubleTapTimeout(): Int = 300

    @JvmStatic fun getTapTimeout(): Int = 100

    @JvmStatic fun getScrollBarSize(): Int = 8

    @JvmStatic fun getMinimumFlingVelocity(): Int = 50

    @JvmStatic fun getMaximumFlingVelocity(): Int = 8000
}
