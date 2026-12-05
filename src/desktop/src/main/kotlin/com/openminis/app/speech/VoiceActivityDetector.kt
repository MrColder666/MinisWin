package com.openminis.app.speech

import android.content.Context

/**
 * Speech segmentation for the desktop port.
 *
 * On Android this class wraps `RealTimeCutVADLibraryForAndroid` (Silero VAD over
 * ONNX Runtime, a Go/gomobile artifact with no desktop build) and reads an
 * `AudioRecord`. Neither exists on the JVM, so `speech/VoiceActivityDetector.kt`
 * is excluded from the ported set and this file keeps the API the rest of the
 * voice stack calls into: capture never starts, no segment is ever emitted, and
 * [start] reports that the microphone is unavailable instead of failing later.
 */

/** Why a speech segment ended. Mirrors iOS `SegmentEndReason`. */
enum class SegmentEndReason {
    /** VAD saw the configured silence window — the mic should STOP. */
    SILENCE_DETECTED,

    /** Segment hit the length cap — flush it but KEEP recording. */
    MAX_LENGTH_REACHED,

    /** User tapped stop mid-utterance. */
    MANUAL_FLUSH,
}

/** Delegate for [VoiceActivityDetector]. All callbacks arrive off the main thread. */
interface VoiceActivityListener {
    fun onVoiceStart() {}

    /** A segment closed. [wav] is a complete 16 kHz WAV (header included). */
    fun onVoiceEnd(wav: ByteArray, reason: SegmentEndReason, spokenSeconds: Float)

    /** Live level in [0,1] for the waveform. */
    fun onLevel(level: Float) {}

    fun onCaptureError(message: String) {}

    fun onMicInUse(detail: String) {
        onCaptureError(detail)
    }

    fun onSessionLimit(limit: SessionLimit) {}
}

enum class SessionLimit {
    /** No speech for 30 s — a forgotten mic (iOS `idleTimeout`). */
    IDLE,

    /** Backgrounded 15 s mid-capture (iOS `backgroundTimeout`). */
    BACKGROUNDED,

    /** 300 s of continuous capture (iOS `maxTotalRecordingSeconds`). */
    MAX_DURATION,
}

class VoiceActivityDetector(
    private val context: Context,
    private val listener: VoiceActivityListener,
) {

    companion object {
        /** Capture rate; 48 kHz matches iOS. */
        const val SAMPLE_RATE = 48_000

        /** The library always emits 16 kHz mono PCM16 WAV. */
        internal const val WAV_SAMPLE_RATE = 16_000
        internal const val WAV_HEADER_BYTES = 44

        /** Hard ceiling on one continuous capture session. */
        const val MAX_TOTAL_RECORDING_MS = 300_000L
    }

    @Volatile
    var isSpeaking: Boolean = false
        private set

    val isRunning: Boolean
        get() = running

    /** Segment length cap in seconds (Apple's ASR rejects >60 s). */
    @Volatile
    var maxSegmentSeconds: Int = 59

    /** Optional tap on the RAW captured PCM16; never called on the desktop. */
    @Volatile
    var rawAudioSink: ((ByteArray, Int) -> Unit)? = null

    /** Set while the app is backgrounded, so the shorter timeout would apply. */
    @Volatile
    var isBackgrounded: Boolean = false

    @Volatile
    private var running: Boolean = false

    /**
     * Start capture. Returns an error string on failure, null on success.
     * The Windows port has no VAD bridge, so capture never starts.
     */
    fun start(): String? {
        running = false
        isSpeaking = false
        return "Speech detection (VAD) is not available on the Windows port"
    }

    /**
     * Cut the current segment on demand. Nothing is captured, so there is
     * nothing to flush.
     */
    fun flush(): ByteArray? = null

    /** Stop capture and release the microphone. */
    fun stop() {
        running = false
        isSpeaking = false
    }

    /** Stop capture without emitting a final segment. */
    fun cancel() = stop()
}
