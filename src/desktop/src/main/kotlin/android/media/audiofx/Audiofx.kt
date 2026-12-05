package android.media.audiofx

/**
 * `android.media.audiofx.LoudnessEnhancer`: upstream nudges playback volume for quiet
 * recordings. Windows applies gain in the port's own player, so the effect object keeps
 * its target gain and reports itself as enabled without touching a session.
 */
open class LoudnessEnhancer(audioSession: Int) {

    private var targetGain = 0
    private var enabledFlag = false

    @get:JvmName("loudnessIsEnabled")
    @set:JvmName("loudnessSetIsEnabled")
    open var isEnabled: Boolean
        get() = enabledFlag
        set(value) { enabledFlag = value }

    /** Upstream writes `enhancer.enabled = true`; Android's setter is `setEnabled`. */
    @get:JvmName("loudnessEnabled")
    @set:JvmName("loudnessSetEnabled")
    open var enabled: Boolean
        get() = enabledFlag
        set(value) { enabledFlag = value }

    open fun setTargetGain(targetGainMb: Int): Int {
        targetGain = targetGainMb
        return SUCCESS
    }

    open fun getTargetGain(): Int = targetGain
    open fun getEnabled(): Boolean = enabledFlag

    open fun setEnabled(enabled: Boolean) {
        enabledFlag = enabled
    }

    open fun getRoundedStrength(): Short = 0
    open fun release() {}

    class OnParameterChangeListener

    companion object {
        const val SUCCESS = 0
        const val ERROR = -1
        const val ERROR_BAD_VALUE = -2
        const val ERROR_INVALID_OPERATION = -3
        const val PARAM_TARGET_GAIN_MB = 0
    }
}
