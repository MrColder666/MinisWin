package android.speech

import android.content.Intent

/**
 * `android.speech.RecognitionListener` at the package level.
 *
 * Upstream imports it top-level (as the framework declares it), while the desktop shim
 * had it nested inside [SpeechRecognizer]. Both spellings now resolve; the callbacks are
 * the framework's, in order.
 */
interface RecognitionListener {
    fun onReadyForSpeech(params: android.os.Bundle?)
    fun onBeginningOfSpeech()
    fun onRmsChanged(rmsdB: Float)
    fun onBufferReceived(buffer: ByteArray?)
    fun onEndOfSpeech()
    fun onError(error: Int)
    fun onResults(results: android.os.Bundle?)
    fun onPartialResults(partialResults: android.os.Bundle?)
    fun onEvent(eventType: Int, params: android.os.Bundle?)
    fun onSegmentResults(segmentResults: android.os.Bundle) {}
    fun onEndOfSegmentedSession() {}
}

/**
 * `android.speech.RecognitionService`'s constants. The desktop never binds a recognition
 * service, but the engine inspects the platform's capabilities through these names.
 */
object RecognitionService {
    const val SERVICE_INTERFACE = "android.speech.RecognitionService"

    const val SERVICE_META_DATA = "android.speech"
    const val ACTION_IN_RECOGNITION_SERVICE_DEBUG = "android.speech.action.IN_RECOGNITION_SERVICE_DEBUG"
    const val ACTION_GET_LANGUAGE_DETAILS = "android.speech.action.GET_LANGUAGE_DETAILS"
    const val EXTRA_SUPPORTED_LANGUAGES = "android.speech.extra.SUPPORTED_LANGUAGES"
    const val EXTRA_LANGUAGE_PREFERENCE = "android.speech.extra.LANGUAGE_PREFERENCE"
    const val EXTRA_PARTIAL_RESULTS = "android.speech.extra.PARTIAL_RESULTS"
    const val EXTRA_AUDIO_SOURCE = "android.speech.extra.AUDIO_SOURCE"
    const val EXTRA_AUDIO_SOURCE_CHANNEL_COUNT = "android.speech.extra.AUDIO_SOURCE_CHANNEL_COUNT"
    const val EXTRA_AUDIO_SOURCE_ENCODING = "android.speech.extra.AUDIO_SOURCE_ENCODING"
    const val EXTRA_AUDIO_SOURCE_SAMPLING_RATE = "android.speech.extra.AUDIO_SOURCE_SAMPLING_RATE"
    const val EXTRA_SEGMENTED_SESSION = "android.speech.extra.SEGMENTED_SESSION"
}

/** `RecognizerIntent` extras the engine also reads from the service-info bundle. */
@Suppress("unused")
private val recognitionIntentNames = Intent::class.java.name
