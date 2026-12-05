package android.animation

/**
 * `android.animation.*`: property animators. Compose owns all animation on the port;
 * the ported code that constructs an animator does so for framework-only views (a
 * WebView fade), so these run their listener callbacks immediately and finish, which
 * leaves the caller in its post-animation state instead of hanging.
 */
open class ValueAnimator {

    interface AnimatorUpdateListener {
        fun onAnimationUpdate(animation: ValueAnimator)
    }

    fun interface AnimatorListener {
        fun onAnimationStart(animation: Any?) {}
        fun onAnimationEnd(animation: Any?) {}
        fun onAnimationCancel(animation: Any?) {}
        fun onAnimationRepeat(animation: Any?) {}
    }

    private val updateListeners = mutableListOf<AnimatorUpdateListener>()
    private val listeners = mutableListOf<AnimatorListener>()
    private var durationValue: Long = 300
    private var fraction: Float = 1f
    private var running: Boolean = false

    open fun setDuration(duration: Long): ValueAnimator = apply { durationValue = duration }
    open fun getDuration(): Long = durationValue
    open fun setStartDelay(delay: Long): ValueAnimator = this
    open fun getStartDelay(): Long = 0
    open fun setInterpolator(interpolator: Any?): ValueAnimator = this
    open fun setRepeatCount(count: Int): ValueAnimator = this
    open fun setRepeatMode(mode: Int): ValueAnimator = this
    open fun setEvaluator(evaluator: Any?): ValueAnimator = this
    open fun setFrameDelay(delay: Long) {}
    open fun addUpdateListener(listener: AnimatorUpdateListener): ValueAnimator = apply { updateListeners += listener }

    open fun removeUpdateListener(listener: AnimatorUpdateListener) { updateListeners -= listener }

    open fun removeAllUpdateListeners() { updateListeners.clear() }

    open fun addListener(listener: AnimatorListener): ValueAnimator = apply { listeners += listener }
    open fun removeListener(listener: AnimatorListener) { listeners -= listener }
    open fun removeAllListeners() { listeners.clear() }

    open fun getAnimatedFraction(): Float = fraction
    open fun getAnimatedValue(): Any = fraction

    open fun isRunning(): Boolean = running
    open fun isStarted(): Boolean = running

    open fun start() {
        running = true
        listeners.toList().forEach { runCatching { it.onAnimationStart(this) } }
        updateListeners.toList().forEach { runCatching { it.onAnimationUpdate(this) } }
        fraction = 1f
        running = false
        listeners.toList().forEach { runCatching { it.onAnimationEnd(this) } }
    }

    open fun cancel() {
        running = false
        listeners.toList().forEach { runCatching { it.onAnimationCancel(this) } }
    }

    open fun end() = cancel()
    open fun reverse() {}
    open fun pause() {}
    open fun resume() {}
    open fun clone(): ValueAnimator = ValueAnimator().also { it.durationValue = durationValue }

    companion object {
        const val INFINITE = -1
        const val RESTART = 1
        const val REVERSE = 2

        @JvmStatic
        fun ofFloat(values: FloatArray): ValueAnimator = ValueAnimator()

        @JvmStatic
        fun ofInt(values: IntArray): ValueAnimator = ValueAnimator()

        @JvmStatic
        fun ofArgb(values: IntArray): ValueAnimator = ValueAnimator()

        @JvmStatic
        fun ofObject(evaluator: Any?, values: Array<Any?>): ValueAnimator = ValueAnimator()

        @JvmStatic
        fun areAnimatorsEnabled(): Boolean = false
    }
}

/** `ObjectAnimator`: the target/property pair is recorded, nothing is animated. */
open class ObjectAnimator : ValueAnimator() {

    private var target: Any? = null
    private var propertyName: String? = null

    open fun setTarget(target: Any?): ObjectAnimator = apply { this.target = target }
    open fun getTarget(): Any? = target
    open fun setPropertyName(name: String?) { propertyName = name }
    open fun getPropertyName(): String? = propertyName
    open fun setFloatValues(vararg values: Float): ObjectAnimator = this
    open fun setIntValues(vararg values: Int): ObjectAnimator = this
    open fun setAutoCancel(cancel: Boolean) {}

    companion object {
        @JvmStatic
        fun ofFloat(target: Any?, propertyName: String, vararg values: Float): ObjectAnimator =
            ObjectAnimator().apply {
                setTarget(target)
                setPropertyName(propertyName)
            }

        @JvmStatic
        fun ofInt(target: Any?, propertyName: String, vararg values: Int): ObjectAnimator =
            ObjectAnimator().apply {
                setTarget(target)
                setPropertyName(propertyName)
            }

        @JvmStatic
        fun ofObject(target: Any?, propertyName: String, evaluator: Any?, vararg values: Any?): ObjectAnimator =
            ofFloat(target, propertyName)
    }
}
