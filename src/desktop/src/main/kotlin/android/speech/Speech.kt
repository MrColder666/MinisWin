package android.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle

/**
 * `android.speech.*`: recognition. Speech on Windows goes through the app's own
 * offload/CLI path (upstream's `SpeechSystem`), which does not need the framework
 * recogniser, so [SpeechRecognizer] reports "unavailable" instead of pretending to
 * listen. Ported code already has that branch — it is the one taken on an Android
 * device without a recognition service.
 */
open class SpeechRecognizer {

    interface RecognitionListener {
        fun onReadyForSpeech(params: Bundle?)
        fun onBeginningOfSpeech()
        fun onRmsChanged(rmsdB: Float)
        fun onBufferReceived(buffer: ByteArray?)
        fun onEndOfSpeech()
        fun onError(error: Int)
        fun onResults(results: Bundle?)
        fun onPartialResults(partialResults: Bundle?)
        fun onEvent(eventType: Int, params: Bundle?)
        fun onSegmentResults(segmentResults: Bundle) {}
        fun onEndOfSegmentedSession() {}
    }

    private val listeners = mutableListOf<android.speech.RecognitionListener>()

    open fun setRecognitionListener(listener: android.speech.RecognitionListener?) {
        listeners.clear()
        listener?.let { listeners += it }
    }

    open fun startListening(listenIntent: Intent?) {}
    open fun stopListening() {}
    open fun cancel() {}
    open fun destroy() { listeners.clear() }
    open fun isRecognitionAvailable(context: Context?): Boolean = false

    companion object {
        const val RESULTS_RECOGNITION = "results_recognition"
        const val CONFIDENCE_SCORES = "confidence_scores"
        const val ERROR_NETWORK_TIMEOUT = 1
        const val ERROR_NETWORK = 2
        const val ERROR_AUDIO = 3
        const val ERROR_SERVER = 4
        const val ERROR_CLIENT = 5
        const val ERROR_SPEECH_TIMEOUT = 6
        const val ERROR_NO_MATCH = 7
        const val ERROR_RECOGNIZER_BUSY = 8
        const val ERROR_INSUFFICIENT_PERMISSIONS = 9
        const val ERROR_TOO_MANY_REQUESTS = 10
        const val ERROR_SERVER_DISCONNECTED = 11
        const val ERROR_LANGUAGE_NOT_SUPPORTED = 12

        const val RECOGNITION_MODE_VOICE_SEARCH = 1
        const val RECOGNITION_MODE_ACTION = 2

        @JvmStatic
        fun isRecognitionAvailable(context: Context?): Boolean = false

        @JvmStatic
        fun createSpeechRecognizer(context: Context?): SpeechRecognizer = SpeechRecognizer()

        @JvmStatic
        fun createOnDeviceSpeechRecognizer(context: Context?): SpeechRecognizer = SpeechRecognizer()
    }
}

/** `RecognizerIntent`. */
object RecognizerIntent {
    const val ACTION_RECOGNIZE_SPEECH = "android.speech.action.RECOGNIZE_SPEECH"
    const val ACTION_VOICE_SEARCH_HANDS_FREE = "android.speech.action.VOICE_SEARCH_HANDS_FREE"
    const val ACTION_WEB_SEARCH = "android.speech.action.WEB_SEARCH"
    const val ACTION_GET_LANGUAGE_DETAILS = "android.speech.action.GET_LANGUAGE_DETAILS"
    const val EXTRA_SUPPORTED_LANGUAGES = "android.speech.extra.SUPPORTED_LANGUAGES"
    const val EXTRA_LANGUAGE_MODEL = "android.speech.extra.LANGUAGE_MODEL"
    const val EXTRA_LANGUAGE = "android.speech.extra.LANGUAGE"
    const val EXTRA_LANGUAGE_PREFERENCE = "android.speech.extra.LANGUAGE_PREFERENCE"
    const val EXTRA_PROMPT = "android.speech.extra.PROMPT"
    const val EXTRA_MAX_RESULTS = "android.speech.extra.MAX_RESULTS"
    const val EXTRA_PARTIAL_RESULTS = "android.speech.extra.PARTIAL_RESULTS"
    const val EXTRA_PREFER_OFFLINE = "android.speech.extra.PREFER_OFFLINE"
    const val EXTRA_CALLING_PACKAGE = "calling_package"
    const val EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS =
        "android.speech.extras.SPEECH_INPUT_MINIMUM_LENGTH_MILLIS"
    const val EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS =
        "android.speech.extras.SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS"
    const val EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS =
        "android.speech.extras.SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS"
    const val LANGUAGE_MODEL_FREE_FORM = "free_form"
    const val LANGUAGE_MODEL_WEB_SEARCH = "web_search"
    const val LANGUAGE_MODEL_COMMAND = "command"
    const val DETAILS_META_DATA = "android.speech.DETAILS"
    const val EXTRA_AUDIO_SOURCE = "android.speech.extra.AUDIO_SOURCE"
    const val EXTRA_AUDIO_SOURCE_ENCODING = "android.speech.extra.AUDIO_SOURCE_ENCODING"
    const val EXTRA_AUDIO_SOURCE_SAMPLING_RATE = "android.speech.extra.AUDIO_SOURCE_SAMPLING_RATE"
    const val EXTRA_AUDIO_SOURCE_CHANNEL_COUNT = "android.speech.extra.AUDIO_SOURCE_CHANNEL_COUNT"
    const val EXTRA_SEGMENTED_SESSION = "android.speech.extra.SEGMENTED_SESSION"
    const val EXTRA_ENABLE_LANGUAGE_SWITCH = "android.speech.extra.ENABLE_LANGUAGE_SWITCH"
    const val EXTRA_MASK_OFFENSIVE_WORDS = "android.speech.extra.MASK_OFFENSIVE_WORDS"
}

/** `RecognitionSupport` / its callback, only ever read for capability reporting. */
class RecognitionSupport(private val installedOnDeviceLanguages: List<String> = emptyList()) {
    fun getInstalledOnDeviceLanguages(): List<String> = installedOnDeviceLanguages
    fun getPendingOnDeviceLanguages(): List<String> = emptyList()
    fun getSupportedOnDeviceLanguages(): List<String> = emptyList()
}

fun interface RecognitionSupportCallback {
    fun onSupportResult(recognitionSupport: RecognitionSupport)
}


