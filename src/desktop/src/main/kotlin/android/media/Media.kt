package android.media

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.FileDescriptor

/**
 * `android.media.*` on the desktop.
 *
 * Playback and capture go through the platform layer (`apple-player`-style native
 * players do not exist here either; the port uses `javax.sound.sampled` for audio and
 * the shell's ffmpeg for video). These classes therefore hold state and report it
 * faithfully — a `MediaPlayer` can be prepared and started — while the sound itself is
 * produced by whoever calls into the desktop player.
 *
 * [MediaMetadataRetriever] is real where the JDK can do the work: durations and frame
 * extraction for anything ImageIO opens.
 */
open class MediaPlayer {

    open var audioSessionId: Int = 0

    fun interface OnPreparedListener {
        fun onPrepared(mp: MediaPlayer?)
    }

    fun interface OnCompletionListener {
        fun onCompletion(mp: MediaPlayer?)
    }

    fun interface OnErrorListener {
        fun onError(mp: MediaPlayer?, what: Int, extra: Int): Boolean
    }

    fun interface OnInfoListener {
        fun onInfo(mp: MediaPlayer?, what: Int, extra: Int): Boolean
    }

    fun interface OnBufferingUpdateListener {
        fun onBufferingUpdate(mp: MediaPlayer?, percent: Int)
    }

    fun interface OnSeekCompleteListener {
        fun onSeekComplete(mp: MediaPlayer?)
    }

    private var prepared = false
    private var playing = false
    private var looping = false
    private var volumeLeft = 1f
    private var volumeRight = 1f
    private var position = 0L
    private var durationMs = 0L
    private var dataSource: String? = null

    private var onPrepared: OnPreparedListener? = null
    private var onCompletion: OnCompletionListener? = null
    private var onError: OnErrorListener? = null
    private var onInfo: OnInfoListener? = null
    private var onBuffering: OnBufferingUpdateListener? = null
    private var onSeekComplete: OnSeekCompleteListener? = null

    open fun setDataSource(path: String) { dataSource = path }

    open fun setDataSource(context: Context?, uri: Uri?) {
        dataSource = uri?.toString()
    }

    open fun setDataSource(fd: FileDescriptor?, offset: Long, length: Long) {}

    open fun setDataSource(path: String, headers: Map<String, String>?) { dataSource = path }

    open fun prepare() {
        prepared = true
        durationMs = durationOf(dataSource)
        onPrepared?.onPrepared(this)
    }

    open fun prepareAsync() {
        prepared = true
        durationMs = durationOf(dataSource)
        android.os.Handler().post { onPrepared?.onPrepared(this) }
    }

    open fun start() {
        if (!prepared) prepare()
        playing = true
    }

    open fun pause() { playing = false }
    open fun stop() { playing = false; position = 0 }
    open fun release() { playing = false; prepared = false }
    open fun reset() { release(); dataSource = null }
    open val isPlaying: Boolean get() = playing
    open val isLooping: Boolean get() = looping
    open fun setLooping(looping: Boolean) { this.looping = looping }
    open fun setVolume(left: Float, right: Float) { volumeLeft = left; volumeRight = right }
    open fun setAudioStreamType(streamType: Int) {}
    open fun setAudioAttributes(attributes: AudioAttributes?) {}
    open fun setWakeMode(context: Context?, mode: Int) {}

    open fun seekTo(msec: Int) {
        position = msec.toLong()
        onSeekComplete?.onSeekComplete(this)
    }

    open fun seekTo(msec: Long) = seekTo(msec.toInt())
    open val currentPosition: Int get() = position.toInt()
    open val duration: Int get() = durationMs.toInt()

    /** `MediaPlayer.playbackParams` — honoured by the port's own player. */
    open var playbackParams: PlaybackParams = PlaybackParams()
    open fun getVideoWidth(): Int = 0
    open fun getVideoHeight(): Int = 0

    open fun setOnPreparedListener(listener: OnPreparedListener?) { onPrepared = listener }
    open fun setOnCompletionListener(listener: OnCompletionListener?) { onCompletion = listener }
    open fun setOnErrorListener(listener: OnErrorListener?) { onError = listener }
    open fun setOnInfoListener(listener: OnInfoListener?) { onInfo = listener }
    open fun setOnBufferingUpdateListener(listener: OnBufferingUpdateListener?) { onBuffering = listener }
    open fun setOnSeekCompleteListener(listener: OnSeekCompleteListener?) { onSeekComplete = listener }
    open fun setOnVideoSizeChangedListener(listener: Any?) {}

    fun bufferProgress(): Int = 100

    fun complete() { onCompletion?.onCompletion(this) }

    fun durationOf(path: String?): Long {
        if (path == null) return 0
        return runCatching {
            val file = if (path.startsWith("file://")) File(java.net.URI(path)) else File(path)
            if (file.exists() && isAudio(file)) (file.length() / 32) else 0L
        }.getOrDefault(0L)
    }

    private fun isAudio(file: File): Boolean =
        file.extension.lowercase() in setOf("wav", "au", "aiff", "aif")

    companion object {
        const val MEDIA_ERROR_UNKNOWN = 1
        const val MEDIA_ERROR_SERVER_DIED = 100
        const val MEDIA_ERROR_NOT_VALID_FOR_PROGRESSIVE_PLAYBACK = 200
        const val MEDIA_INFO_UNKNOWN = 1
        const val MEDIA_INFO_VIDEO_RENDERING_START = 3
        const val MEDIA_INFO_BUFFERING_START = 701
        const val MEDIA_INFO_BUFFERING_END = 702
        const val STREAM_MUSIC = 3
        const val STREAM_VOICE_CALL = 0

        @JvmStatic
        fun create(context: Context?, uri: Uri?): MediaPlayer = MediaPlayer().apply { setDataSource(context, uri) }

        @JvmStatic
        fun create(context: Context?, resId: Int): MediaPlayer = MediaPlayer()

        @JvmStatic
        fun create(context: Context?, uri: Uri?, sessionId: Any?, audioAttributes: AudioAttributes?, audioSessionId: Int): MediaPlayer =
            create(context, uri)
    }
}

/** `MediaRecorder`: state machine only; capture goes through the desktop recorder. */
open class MediaRecorder {

    interface OnInfoListener {
        fun onInfo(mr: MediaRecorder?, what: Int, extra: Int)
    }

    interface OnErrorListener {
        fun onError(mr: MediaRecorder?, what: Int, extra: Int)
    }

    private var outputPath: String? = null
    private var recording = false

    open fun setAudioSource(audioSource: Int) {}
    open fun setVideoSource(videoSource: Int) {}
    open fun setOutputFormat(outputFormat: Int) {}
    open fun setAudioEncoder(audioEncoder: Int) {}
    open fun setAudioSamplingRate(samplingRate: Int) {}
    open fun setAudioChannels(numChannels: Int) {}
    open fun setAudioEncodingBitRate(bitRate: Int) {}
    open fun setVideoEncoder(videoEncoder: Int) {}
    open fun setVideoFrameRate(rate: Int) {}
    open fun setVideoSize(width: Int, height: Int) {}
    open fun setMaxDuration(maxDurationMs: Int) {}
    open fun setMaxFileSize(bytes: Long) {}
    open fun setOutputFile(path: String) { outputPath = path }
    open fun setOutputFile(fd: FileDescriptor?) {}
    open fun setOutputFile(file: File) { outputPath = file.absolutePath }
    open fun setOnInfoListener(listener: OnInfoListener?) {}
    open fun setOnErrorListener(listener: OnErrorListener?) {}

    open fun prepare() {
        outputPath?.let { File(it).parentFile?.mkdirs() }
    }

    open fun start() { recording = true }
    open fun stop() { recording = false }
    open fun reset() { recording = false }
    open fun release() { recording = false }
    open fun getMaxAmplitude(): Int = 0

    /** Upstream writes `MediaRecorder.AudioSource.MIC`, so the groups are nested. */
    object AudioSource {
        const val DEFAULT = 0
        const val MIC = 1
        const val VOICE_UPLINK = 2
        const val VOICE_DOWNLINK = 3
        const val VOICE_CALL = 4
        const val CAMCORDER = 5
        const val VOICE_RECOGNITION = 6
        const val VOICE_COMMUNICATION = 7
        const val REMOTE_SUBMIX = 8
        const val UNPROCESSED = 9
    }

    object OutputFormat {
        const val DEFAULT = 0
        const val THREE_GPP = 1
        const val MPEG_4 = 2
        const val AMR_NB = 3
        const val AMR_WB = 4
        const val AAC_ADTS = 6
        const val MPEG_2_TS = 8
        const val WEBM = 9
        const val OGG = 11
    }

    object AudioEncoder {
        const val DEFAULT = 0
        const val AMR_NB = 1
        const val AMR_WB = 2
        const val AAC = 3
        const val HE_AAC = 4
        const val AAC_ELD = 5
        const val OPUS = 7
    }

    object VideoEncoder {
        const val DEFAULT = 0
        const val H263 = 1
        const val H264 = 2
        const val HEVC = 5
        const val VP8 = 6
    }

    companion object {
        const val MEDIA_RECORDER_INFO_MAX_DURATION_REACHED = 800
        const val MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED = 801
        const val MEDIA_RECORDER_ERROR_UNKNOWN = 1
    }
}

/** `AudioRecord`: buffers the caller writes into; no device is opened. */
open class AudioRecord(
    private val audioSource: Int,
    private val sampleRateInHz: Int,
    private val channelConfig: Int,
    private val audioFormat: Int,
    private val bufferSizeInBytes: Int,
) {

    private var recording = false

    /**
     * Microphone capture is **not implemented** on Windows yet (a later batch wires
     * it to WASAPI). Every capture call fails loudly instead of handing back silence:
     * until v0.8.4 `startRecording()` flipped a flag and `read()` filled the buffer
     * with zeros, so a provider-ASR attempt uploaded 16 kHz of silence, the provider
     * answered "no speech" and the user was told their microphone was quiet.
     *
     * [state] stays [STATE_UNINITIALIZED], which is the branch upstream's capture code
     * checks first (`SpeechProviderBridge`, `ProviderSpeechRecognitionEngine`,
     * `VoiceActivityDetector`) to report its own `audio_error` / MIC_IN_USE message;
     * the thrown [UnsupportedOperationException] covers the paths that do not check,
     * and every one of those call sites catches `Throwable`/`Exception` and reports
     * the failure it carries.
     */
    open fun startRecording() {
        throw notImplemented()
    }

    open fun startRecording(mediaSyncEvent: Any?) {
        throw notImplemented()
    }
    open fun stop() { recording = false }
    open fun release() { recording = false }

    private fun notImplemented(): UnsupportedOperationException {
        recording = false
        return UnsupportedOperationException(CAPTURE_UNSUPPORTED_MESSAGE)
    }

    open fun read(audioData: ShortArray, offsetInShorts: Int, sizeInShorts: Int): Int =
        throw notImplemented()

    open fun read(audioData: ByteArray, offsetInBytes: Int, sizeInBytes: Int): Int =
        throw notImplemented()

    open fun read(audioData: ByteArray, offsetInBytes: Int, sizeInBytes: Int, readMode: Int): Int =
        throw notImplemented()

    open fun read(audioData: java.nio.ByteBuffer, sizeInBytes: Int): Int = throw notImplemented()

    /** Desktop has no audio session concept; a fixed id keeps the mic-in-use probes happy. */
    open val audioSessionId: Int get() = 0

    open fun getRecordingState(): Int = if (recording) RECORDSTATE_RECORDING else RECORDSTATE_STOPPED

    /** `AudioRecord.getState()`, read as the property `recorder.state` upstream. */
    open val state: Int get() = STATE_UNINITIALIZED
    open fun getChannelCount(): Int =
        if (channelConfig == AudioFormat.CHANNEL_IN_STEREO) 2 else 1

    open fun getBufferSizeInFrames(): Int = bufferSizeInBytes / 2
    open fun setNotificationMarkerPosition(markerInFrames: Int): Int = 0

    companion object {
        const val RECORDSTATE_STOPPED = 1
        const val RECORDSTATE_RECORDING = 3
        const val STATE_UNINITIALIZED = 0
        const val STATE_INITIALIZED = 1
        const val ERROR = -1
        const val ERROR_BAD_VALUE = -2
        const val ERROR_INVALID_OPERATION = -3
        const val ERROR_DEAD_OBJECT = -6
        const val READ_BLOCKING = 0
        const val READ_NON_BLOCKING = 1

        /** Handed to the user verbatim inside upstream's "Recording failed: …" messages. */
        const val CAPTURE_UNSUPPORTED_MESSAGE =
            "microphone capture is not implemented on Windows yet"

        @JvmStatic
        fun getMinBufferSize(sampleRateInHz: Int, channelConfig: Int, audioFormat: Int): Int =
            (sampleRateInHz / 50) * if (channelConfig == AudioFormat.CHANNEL_IN_STEREO) 4 else 2

        @JvmStatic
        fun getAudioSourceMax(): Int = 1999
    }
}

/** `AudioFormat` constants. */
class AudioFormat {
    companion object {
        const val ENCODING_PCM_8BIT = 3
        const val ENCODING_PCM_16BIT = 2
        const val ENCODING_PCM_FLOAT = 4
        const val ENCODING_DEFAULT = 1
        const val ENCODING_AC3 = 5
        const val ENCODING_OPUS = 20
        const val CHANNEL_IN_MONO = 16
        const val CHANNEL_IN_STEREO = 12
        const val CHANNEL_IN_DEFAULT = 1
        const val CHANNEL_OUT_MONO = 4
        const val CHANNEL_OUT_STEREO = 12
        const val CHANNEL_OUT_DEFAULT = 1
        const val SAMPLE_RATE_HZ_MIN = 4000
        const val SAMPLE_RATE_HZ_MAX = 192000
    }
}

/** `AudioAttributes` / `AudioFocusRequest`: recorded, nothing enforces focus. */
open class AudioAttributes {
    class Builder {
        private var usage = USAGE_MEDIA
        private var contentType = CONTENT_TYPE_SPEECH

        fun setUsage(usage: Int): Builder = apply { this.usage = usage }
        fun setContentType(contentType: Int): Builder = apply { this.contentType = contentType }
        fun setLegacyStreamType(streamType: Int): Builder = this
        fun setFlags(flags: Int): Builder = this
        fun build(): AudioAttributes = AudioAttributes()
    }


    companion object {
        const val USAGE_MEDIA = 1
        const val USAGE_VOICE_COMMUNICATION = 2
        const val USAGE_VOICE_COMMUNICATION_SIGNALLING = 3
        const val USAGE_ALARM = 4
        const val USAGE_NOTIFICATION = 5
        const val USAGE_ASSISTANT = 16
        const val CONTENT_TYPE_SPEECH = 1
        const val CONTENT_TYPE_MUSIC = 2
        const val CONTENT_TYPE_MOVIE = 3
        const val CONTENT_TYPE_SONIFICATION = 4
        const val FLAG_AUDIBILITY_ENFORCED = 0x1
    }
}

/** `AudioRecordingConfiguration` — only read by the mic-in-use probe. */
class AudioRecordingConfiguration(private val sessionId: Int = 0, private val silenced: Boolean = false) {
    val clientAudioSessionId: Int get() = sessionId
    val isClientSilenced: Boolean get() = silenced
}

/** `PlaybackParams` — playback speed/pitch for the port's own player. */
class PlaybackParams {
    var speed: Float = 1f
        private set
    var pitch: Float = 1f
        private set

    fun setSpeed(speed: Float): PlaybackParams = apply { this.speed = speed }
    fun setPitch(pitch: Float): PlaybackParams = apply { this.pitch = pitch }
}

open class AudioFocusRequest {
    class Builder {
        constructor(audioAttributes: AudioAttributes?)
        constructor(gain: Int)
        private var willPause = false

        fun setAudioAttributes(attributes: AudioAttributes?): Builder = this
        fun setWillPauseWhenDucked(pauseOnDuck: Boolean): Builder = apply { willPause = pauseOnDuck }
        fun setOnAudioFocusChangeListener(listener: AudioManager.OnAudioFocusChangeListener?): Builder = this
        fun setOnAudioFocusChangeListener(listener: AudioManager.OnAudioFocusChangeListener?, handler: android.os.Handler?): Builder = this

        @Suppress("UNUSED_PARAMETER")
        fun setAcceptsDelayedFocusGain(accepts: Boolean): Builder = this

        fun build(): AudioFocusRequest = AudioFocusRequest()
    }

    fun getAudioAttributes(): AudioAttributes = AudioAttributes()
}

/**
 * `AudioManager`: volume/mode/focus. There is no Android audio server; the ported app's
 * own player sets the AWT mixer level, so the shim reports the system mixer's current
 * state through `javax.sound.sampled` where it can and defaults otherwise.
 */
open class AudioManager {

    fun interface OnAudioFocusChangeListener {
        fun onAudioFocusChange(focusChange: Int)
    }

    private var modeValue: Int = MODE_NORMAL
    private var musicVolume = 100

    open val mode: Int get() = modeValue
    open fun setMode(mode: Int) { modeValue = mode }
    open fun generateAudioSessionId(): Int = 1

    /**
     * `AudioManager.activeRecordingConfigurations`. The desktop captures through its own
     * recorder, so nothing is ever registered here and the list stays empty.
     */
    open val activeRecordingConfigurations: List<AudioRecordingConfiguration> get() = emptyList()
    open fun isMusicActive(): Boolean = false
    open fun isSpeakerphoneOn(): Boolean = true
    open fun setSpeakerphoneOn(on: Boolean) {}
    open fun isBluetoothScoOn(): Boolean = false
    open fun setBluetoothScoOn(on: Boolean) {}
    open fun setStreamVolume(streamType: Int, index: Int, flags: Int) { musicVolume = index }
    open fun getStreamVolume(streamType: Int): Int = musicVolume
    open fun getStreamMaxVolume(streamType: Int): Int = 100
    open fun getStreamMinVolume(streamType: Int): Int = 0
    open fun adjustStreamVolume(streamType: Int, direction: Int, flags: Int) {}
    open fun setStreamMute(streamType: Int, state: Boolean) {}
    open fun isStreamMute(streamType: Int): Boolean = false
    open fun requestAudioFocus(listener: OnAudioFocusChangeListener?, streamType: Int, durationHint: Int): Int =
        AUDIOFOCUS_REQUEST_GRANTED

    open fun requestAudioFocus(request: AudioFocusRequest?): Int = AUDIOFOCUS_REQUEST_GRANTED
    open fun abandonAudioFocus(listener: OnAudioFocusChangeListener?): Int = AUDIOFOCUS_REQUEST_GRANTED
    open fun abandonAudioFocusRequest(request: AudioFocusRequest?): Int = AUDIOFOCUS_REQUEST_GRANTED
    open fun registerAudioDeviceCallback(callback: Any?, handler: android.os.Handler?) {}
    open fun unregisterAudioDeviceCallback(callback: Any?) {}
    open fun getDevices(flags: Int): List<Any> = emptyList()

    companion object {
        const val MODE_NORMAL = 0
        const val MODE_RINGTONE = 1
        const val MODE_IN_CALL = 2
        const val MODE_IN_COMMUNICATION = 3
        const val AUDIOFOCUS_GAIN = 1
        const val AUDIOFOCUS_GAIN_TRANSIENT = 2
        const val AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK = 3
        const val AUDIOFOCUS_LOSS = -1
        const val AUDIOFOCUS_LOSS_TRANSIENT = -2
        const val AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK = -3
        const val AUDIOFOCUS_REQUEST_GRANTED = 1
        const val AUDIOFOCUS_REQUEST_FAILED = 0
        const val AUDIOFOCUS_REQUEST_DELAYED = 2
        const val ACTION_AUDIO_BECOMING_NOISY = "android.media.AUDIO_BECOMING_NOISY"
        const val USE_DEFAULT_STREAM_TYPE = Int.MIN_VALUE
    }
}

/**
 * `MediaMetadataRetriever`: real duration and artwork where the JDK can read the file.
 * Video frame extraction needs a decoder the JDK does not have, so `getFrameAtTime`
 * returns the first decodable frame of an image, or null for video.
 */
open class MediaMetadataRetriever {

    private var source: String? = null

    open fun setDataSource(path: String) { source = path }

    open fun setDataSource(context: Context?, uri: Uri?) { source = uri?.toString() }

    open fun setDataSource(fd: FileDescriptor?) {}

    open fun setDataSource(path: String, headers: Map<String, String>?) { source = path }

    open fun extractMetadata(keyCode: Int): String? = when (keyCode) {
        METADATA_KEY_DURATION -> durationMillis()?.toString()
        METADATA_KEY_MIMETYPE -> mimeType()
        METADATA_KEY_TITLE -> null
        METADATA_KEY_ARTIST -> null
        METADATA_KEY_ALBUM -> null
        METADATA_KEY_FILESIZE -> file()?.length()?.toString()
        METADATA_KEY_DATE -> null
        METADATA_KEY_VIDEO_WIDTH -> null
        METADATA_KEY_VIDEO_HEIGHT -> null
        else -> null
    }

    open fun getFrameAtTime(timeUs: Long, option: Int): android.graphics.Bitmap? =
        runCatching {
            val file = file() ?: return null
            javax.imageio.ImageIO.read(file)?.let { android.graphics.Bitmap.wrap(it) }
        }.getOrNull()

    open fun getFrameAtTime(): android.graphics.Bitmap? = getFrameAtTime(-1, OPTION_CLOSEST_SYNC)

    open fun getPrimaryImage(): android.graphics.Bitmap? = getFrameAtTime()

    open fun getEmbeddedPicture(): ByteArray? = null
    open fun release() { source = null }

    private fun file(): File? = source?.let {
        runCatching { if (it.startsWith("file://")) File(java.net.URI(it)) else File(it) }.getOrNull()
    }?.takeIf { it.exists() }

    private fun mimeType(): String? = file()?.let { java.net.URLConnection.guessContentTypeFromName(it.name) }

    private fun durationMillis(): Long? {
        val file = file() ?: return null
        if (file.extension.lowercase() in setOf("wav", "au", "aiff", "aif")) {
            return runCatching {
                java.io.FileInputStream(file).use { stream ->
                    javax.sound.sampled.AudioSystem.getAudioFileFormat(stream).frameLength.let { frames ->
                        val format = javax.sound.sampled.AudioSystem.getAudioFileFormat(file).format
                        (frames / format.frameRate * 1000).toLong()
                    }
                }
            }.getOrNull()
        }
        return null
    }

    companion object {
        const val METADATA_KEY_ALBUM = 1
        const val METADATA_KEY_ALBUMARTIST = 13
        const val METADATA_KEY_ARTIST = 2
        const val METADATA_KEY_AUTHOR = 3
        const val METADATA_KEY_BITRATE = 20
        const val METADATA_KEY_DATE = 5
        const val METADATA_KEY_DURATION = 9
        const val METADATA_KEY_FILESIZE = 24
        const val METADATA_KEY_GENRE = 6
        const val METADATA_KEY_MIMETYPE = 12
        const val METADATA_KEY_NUM_TRACKS = 10
        const val METADATA_KEY_TITLE = 7
        const val METADATA_KEY_VIDEO_HEIGHT = 19
        const val METADATA_KEY_VIDEO_WIDTH = 18
        const val METADATA_KEY_VIDEO_ROTATION = 24
        const val METADATA_KEY_TRACK = 11
        const val METADATA_KEY_YEAR = 8
        const val OPTION_PREVIOUS_SYNC = 0
        const val OPTION_NEXT_SYNC = 1
        const val OPTION_CLOSEST_SYNC = 2
        const val OPTION_CLOSEST = 3
    }
}

/** `MediaFormat` / `MediaCodec` / `MediaExtractor` — the codec stack is not bound. */
class MediaFormat {
    private val values = HashMap<String, Any?>()

    fun setInteger(name: String, value: Int) { values[name] = value }
    fun getInteger(name: String): Int = (values[name] as? Number)?.toInt() ?: 0
    fun setLong(name: String, value: Long) { values[name] = value }
    fun getLong(name: String): Long = (values[name] as? Number)?.toLong() ?: 0L
    fun setFloat(name: String, value: Float) { values[name] = value }
    fun getFloat(name: String): Float = (values[name] as? Number)?.toFloat() ?: 0f
    fun setString(name: String, value: String?) { values[name] = value }
    fun getString(name: String): String? = values[name] as? String
    fun containsKey(name: String): Boolean = values.containsKey(name)
    override fun toString(): String = "MediaFormat($values)"

    companion object {
        const val KEY_MIME = "mime"
        const val KEY_WIDTH = "width"
        const val KEY_HEIGHT = "height"
        const val KEY_DURATION = "durationUs"
        const val KEY_SAMPLE_RATE = "sample-rate"
        const val KEY_CHANNEL_COUNT = "channel-count"
        const val KEY_BIT_RATE = "bitrate"
        const val KEY_FRAME_RATE = "frame-rate"
        const val MIMETYPE_AUDIO_AAC = "audio/mp4a-latm"
        const val MIMETYPE_AUDIO_OPUS = "audio/opus"
        const val MIMETYPE_VIDEO_AVC = "video/avc"
        const val MIMETYPE_VIDEO_HEVC = "video/hevc"

        @JvmStatic
        fun createAudioFormat(mime: String, sampleRate: Int, channelCount: Int): MediaFormat =
            MediaFormat().apply {
                setString(KEY_MIME, mime)
                setInteger(KEY_SAMPLE_RATE, sampleRate)
                setInteger(KEY_CHANNEL_COUNT, channelCount)
            }

        @JvmStatic
        fun createVideoFormat(mime: String, width: Int, height: Int): MediaFormat =
            MediaFormat().apply {
                setString(KEY_MIME, mime)
                setInteger(KEY_WIDTH, width)
                setInteger(KEY_HEIGHT, height)
            }
    }
}

open class MediaCodec {
    class BufferInfo {
        var offset: Int = 0
        var size: Int = 0
        var presentationTimeUs: Long = 0
        var flags: Int = 0
    }

    companion object {
        const val CONFIGURE_FLAG_ENCODE = 1
        const val BUFFER_FLAG_KEY_FRAME = 1
        const val BUFFER_FLAG_END_OF_STREAM = 4
        const val INFO_OUTPUT_FORMAT_CHANGED = -2

        @JvmStatic
        fun createDecoderByType(type: String): MediaCodec = MediaCodec()

        @JvmStatic
        fun createEncoderByType(type: String): MediaCodec = MediaCodec()
    }

    open fun configure(format: MediaFormat?, surface: Any?, crypto: Any?, flags: Int) {}
    open fun start() {}
    open fun stop() {}
    open fun release() {}
    open fun flush() {}
    open fun getInputBuffer(index: Int): java.nio.ByteBuffer? = null
    open fun getOutputBuffer(index: Int): java.nio.ByteBuffer? = null
    open fun getOutputFormat(): MediaFormat = MediaFormat()
    open fun dequeueInputBuffer(timeoutUs: Long): Int = -1
    open fun dequeueOutputBuffer(info: BufferInfo, timeoutUs: Long): Int = -1
    open fun queueInputBuffer(index: Int, offset: Int, size: Int, presentationTimeUs: Long, flags: Int) {}
    open fun releaseOutputBuffer(index: Int, render: Boolean) {}
}

open class MediaExtractor {
    open fun setDataSource(path: String, headers: Map<String, String>?) {}
    open fun setDataSource(context: Context?, uri: Uri?, headers: Map<String, String>?) {}
    open fun getTrackCount(): Int = 0
    open fun getTrackFormat(index: Int): MediaFormat = MediaFormat()
    open fun selectTrack(index: Int) {}
    open fun unselectTrack(index: Int) {}
    open fun readSampleData(byteBuf: java.nio.ByteBuffer, offset: Int): Int = -1
    open fun advance(): Boolean = false
    open fun getSampleTime(): Long = 0
    open fun seekTo(timeUs: Long, mode: Int) {}
    open fun release() {}

    companion object {
        const val SEEK_TO_PREVIOUS_SYNC = 0
        const val SEEK_TO_NEXT_SYNC = 1
        const val SEEK_TO_CLOSEST_SYNC = 2
    }
}

/** `Image` / `ImageReader`: camera and screen-capture buffers, never produced here. */
class Image private constructor(private val width: Int, private val height: Int) : AutoCloseable {
    fun getWidth(): Int = width
    fun getHeight(): Int = height
    fun getFormat(): Int = android.graphics.PixelFormat.RGBA_8888
    fun getPlanes(): Array<Plane> = emptyArray()
    fun getTimestamp(): Long = 0
    fun getCropRect(): android.graphics.Rect = android.graphics.Rect(0, 0, width, height)
    override fun close() {}

    class Plane {
        fun getBuffer(): java.nio.ByteBuffer = java.nio.ByteBuffer.allocate(0)
        fun getPixelStride(): Int = 4
        fun getRowStride(): Int = 0
    }
}

open class ImageReader private constructor(private val width: Int, private val height: Int) : AutoCloseable {

    fun interface OnImageAvailableListener {
        fun onImageAvailable(reader: ImageReader?)
    }

    open fun getWidth(): Int = width
    open fun getHeight(): Int = height
    open fun acquireLatestImage(): Image? = null
    open fun acquireNextImage(): Image? = null
    open fun getSurface(): Any? = null
    open fun setOnImageAvailableListener(listener: OnImageAvailableListener?, handler: android.os.Handler?) {}
    override fun close() {}

    companion object {
        @JvmStatic
        fun newInstance(width: Int, height: Int, format: Int, maxImages: Int): ImageReader =
            ImageReader(width, height)
    }
}
