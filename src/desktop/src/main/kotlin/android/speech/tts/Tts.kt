package android.speech.tts

import android.content.Context
import java.util.Locale

/**
 * `android.speech.tts.*`: text to speech.
 *
 * Windows has SAPI voices, but reaching them needs a native bridge this build does
 * not ship; the ported app's own TTS path (the `speak` platform tool) is used
 * instead. The shim therefore initialises successfully — so callers do not fall into
 * their "engine missing" error branch — and reports "done" for every utterance.
 */
open class TextToSpeech(context: Context?, listener: OnInitListener?) {

    fun interface OnInitListener {
        fun onInit(status: Int)
    }

    fun interface OnUtteranceCompletedListener {
        fun onUtteranceCompleted(utteranceId: String?)
    }

    private val progress = mutableListOf<UtteranceProgressListener>()

    open fun setOnUtteranceProgressListener(listener: UtteranceProgressListener?) {
        progress.clear()
        listener?.let { progress += it }
    }

    open fun setOnUtteranceCompletedListener(listener: OnUtteranceCompletedListener?) {}

    open fun speak(text: String?, queueMode: Int, params: Map<String, String>?, utteranceId: String?): Int {
        progress.toList().forEach {
            runCatching { it.onStart(utteranceId ?: "") }
            runCatching { it.onDone(utteranceId ?: "") }
        }
        return SUCCESS
    }

    open fun speak(text: CharSequence?, queueMode: Int, params: Map<String, String>?, utteranceId: String?): Int =
        speak(text?.toString(), queueMode, params, utteranceId)

    open fun stop(): Int = SUCCESS
    open fun shutdown() {}
    open fun isSpeaking(): Boolean = false
    open fun setLanguage(locale: Locale?): Int = LANG_AVAILABLE
    open fun getLanguage(): Locale = Locale.getDefault()
    open fun isLanguageAvailable(locale: Locale?): Int = LANG_AVAILABLE
    open fun setSpeechRate(rate: Float): Int = SUCCESS
    open fun getSpeechRate(): Float = 1f
    open fun setPitch(pitch: Float): Int = SUCCESS
    open fun getPitch(): Float = 1f
    open fun setEngineByPackageName(enginePackageName: String?): Int = SUCCESS
    open fun getDefaultEngine(): String? = "com.openminis.desktop.tts"
    open fun getVoices(): Set<Voice> = emptySet()
    open fun setVoice(voice: Voice?): Int = SUCCESS
    open fun getVoice(): Voice? = null
    open fun synthesizeToFile(text: String?, params: Map<String, String>?, file: java.io.File?): Int = ERROR

    companion object {
        const val SUCCESS = 0
        const val ERROR = -1
        const val QUEUE_FLUSH = 0
        const val QUEUE_ADD = 1
        const val LANG_AVAILABLE = 0
        const val LANG_COUNTRY_AVAILABLE = 1
        const val LANG_COUNTRY_VAR_AVAILABLE = 2
        const val LANG_MISSING_DATA = -1
        const val LANG_NOT_SUPPORTED = -2
        const val ENGINE_PACKAGE = "engine"
        const val KEY_PARAM_UTTERANCE_ID = "utteranceId"
        const val KEY_PARAM_STREAM = "streamType"
        const val KEY_PARAM_VOLUME = "volume"
        const val KEY_PARAM_PITCH = "pitch"
        const val KEY_PARAM_RATE = "rate"
    }
}

/** `UtteranceProgressListener`. */
abstract class UtteranceProgressListener {
    abstract fun onStart(utteranceId: String?)
    abstract fun onDone(utteranceId: String?)
    abstract fun onError(utteranceId: String?)
    open fun onError(utteranceId: String?, errorCode: Int) = onError(utteranceId)
    open fun onStop(utteranceId: String?, interrupted: Boolean) {}
    open fun onBeginSynthesis(utteranceId: String?, sampleRateInHz: Int, audioFormat: Int, channelCount: Int) {}
    open fun onAudioAvailable(utteranceId: String?, audio: ByteArray?) {}
    open fun onRangeStart(utteranceId: String?, start: Int, end: Int, frame: Int) {}
}

/** `Voice` — a TTS voice description. */
class Voice(
    private val name: String,
    private val locale: Locale,
    private val quality: Int = QUALITY_NORMAL,
    private val latency: Int = LATENCY_NORMAL,
) {
    fun getName(): String = name
    fun getLocale(): Locale = locale
    fun getQuality(): Int = quality
    fun getLatency(): Int = latency
    fun isNetworkConnectionRequired(): Boolean = false
    fun getFeatures(): Set<String> = emptySet()
    override fun toString(): String = "Voice($name, $locale)"

    companion object {
        const val QUALITY_VERY_LOW = 100
        const val QUALITY_LOW = 200
        const val QUALITY_NORMAL = 300
        const val QUALITY_HIGH = 400
        const val QUALITY_VERY_HIGH = 500
        const val LATENCY_VERY_LOW = 100
        const val LATENCY_LOW = 200
        const val LATENCY_NORMAL = 300
        const val LATENCY_HIGH = 400
        const val LATENCY_VERY_HIGH = 500
    }
}
