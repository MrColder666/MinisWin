package android.speech.tts

import android.content.Context
import android.os.Bundle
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

    open fun speak(text: String?, queueMode: Int, params: android.os.Bundle?, utteranceId: String?): Int {
        progress.toList().forEach {
            runCatching { it.onStart(utteranceId ?: "") }
            runCatching { it.onDone(utteranceId ?: "") }
        }
        return SUCCESS
    }

    open fun speak(text: CharSequence?, queueMode: Int, params: android.os.Bundle?, utteranceId: String?): Int =
        speak(text?.toString(), queueMode, params, utteranceId)

    open fun stop(): Int = SUCCESS
    open fun shutdown() {}
    open fun isSpeaking(): Boolean = false
    /**
     * `TextToSpeech.language` — assignable, as on the framework. The setter is
     * renamed on the JVM because the framework ALSO has `setLanguage(locale): Int`
     * (returning availability), and upstream calls that form too.
     */
    @set:JvmName("setLanguageValue")
    open var language: Locale = Locale.getDefault()

    /** `TextToSpeech.setLanguage(locale)` — returns LANG_AVAILABLE or a LANG_* error. */
    open fun setLanguage(locale: Locale?): Int {
        if (locale == null) return LANG_NOT_SUPPORTED
        language = locale
        return LANG_AVAILABLE
    }
    open fun isLanguageAvailable(locale: Locale?): Int = LANG_AVAILABLE
    open fun setSpeechRate(rate: Float): Int = SUCCESS
    open fun getSpeechRate(): Float = 1f
    open fun setPitch(pitch: Float): Int = SUCCESS
    open fun getPitch(): Float = 1f
    open fun setEngineByPackageName(enginePackageName: String?): Int = SUCCESS
    open fun getDefaultEngine(): String? = "com.openminis.desktop.tts"
    open val voices: Set<Voice> get() = emptySet()
    open fun setVoice(voice: Voice?): Int = SUCCESS
    open fun getVoice(): Voice? = null
    open fun synthesizeToFile(text: String?, params: android.os.Bundle?, file: java.io.File?): Int = ERROR
    open fun synthesizeToFile(text: CharSequence?, params: Bundle?, file: java.io.File?, utteranceId: String?): Int = ERROR
    open fun getVoiceName(): String? = null

    /**
     * `TextToSpeech.Engine`: the engine/parameter names. The desktop has no engine
     * package, but callers build their parameter bundles from these names.
     */
    object Engine {
        const val KEY_FEATURE_NOT_INSTALLED = "notInstalled"
        const val KEY_FEATURE_EMBEDDED_SYNTHESIS = "embeddedTts"
        const val KEY_FEATURE_NETWORK_SYNTHESIS = "networkTts"
        const val KEY_PARAM_VOLUME = "volume"
        const val KEY_PARAM_STREAM = "streamType"
        const val KEY_PARAM_UTTERANCE_ID = "utteranceId"
        const val KEY_PARAM_SESSION_ID = "sessionId"
        const val KEY_PARAM_PAN = "pan"
        const val DEFAULT_STREAM = 3
        const val DEFAULT_RATE = 100
        const val ACTION_CHECK_TTS_DATA = "android.speech.tts.engine.CHECK_TTS_DATA"
        const val ACTION_GET_SAMPLE_TEXT = "android.speech.tts.engine.GET_SAMPLE_TEXT"
        const val ACTION_INSTALL_TTS_DATA = "android.speech.tts.engine.INSTALL_TTS_DATA"
        const val ACTION_TTS_QUEUE_PROCESSING_COMPLETED = "android.speech.tts.TTS_QUEUE_PROCESSING_COMPLETED"
        const val EXTRA_VOICE_DATA_ROOT = "dataRoot"
        const val EXTRA_AVAILABLE_VOICES = "availableVoices"
        const val EXTRA_UNAVAILABLE_VOICES = "unavailableVoices"
        const val EXTRA_CHECK_VOICE_DATA_FOR = "checkVoiceDataFor"
        const val EXTRA_VOICE_DATA_FILES = "voiceDataFiles"
        const val EXTRA_VOICE_DATA_FILES_INFO = "voiceDataFilesInfo"
        const val EXTRA_SAMPLE_TEXT = "sampleText"
    }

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
    val name: String,
    val locale: Locale,
    private val quality: Int = QUALITY_NORMAL,
    private val latency: Int = LATENCY_NORMAL,
    val features: Set<String> = emptySet(),
) {
    fun getName(): String = name
    fun getLocale(): Locale = locale
    val qualityValue: Int get() = quality
    fun getQuality(): Int = quality
    fun getLatency(): Int = latency
    val isNetworkConnectionRequired: Boolean get() = false
    fun getFeatures(): Set<String> = features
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
