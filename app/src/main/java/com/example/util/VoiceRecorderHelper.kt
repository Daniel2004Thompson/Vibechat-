package com.example.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Production-grade voice note recorder & player modeled after WhatsApp/Telegram:
 * - AAC (.m4a) recording with Pause / Resume & accurate elapsed timer
 * - Live amplitude sampling for real waveform rendering
 * - Real AudioManager focus handling
 * - Local file, content://, and remote https:// playback via MediaPlayer
 * - Real position polling (zero fake timers), waveform seeking, and 1x / 1.5x / 2x playback speed
 */
class VoiceRecorderHelper(private val context: Context) {

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null

    private var recordTickerJob: Job? = null
    private var playbackTickerJob: Job? = null

    private var mediaRecorder: MediaRecorder? = null
    private var mediaPlayer: MediaPlayer? = null
    private var isPlayerPrepared: Boolean = false
    private var currentOutputFile: File? = null

    private var segmentStartMillis: Long = 0L
    private var accumulatedRecordMs: Long = 0L
    private val recordedAmplitudes = mutableListOf<Float>()

    private var onPlaybackCompleteCallback: (() -> Unit)? = null
    private var onPlaybackErrorCallback: ((String) -> Unit)? = null

    var isRecording: Boolean = false
        private set

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _elapsedSeconds = MutableStateFlow(0)
    val elapsedSeconds: StateFlow<Int> = _elapsedSeconds.asStateFlow()

    companion object {
        const val LIVE_BAR_COUNT = 22
        const val CALM_AMPLITUDE = 0.12f

        /**
         * Maps raw MediaRecorder.maxAmplitude (0..32767) to a smooth normalized waveform level.
         * Silence maps to a calm short bar; real speech lifts bars naturally across [0.12f, 1f].
         */
        fun normalizeAmplitude(rawAmplitude: Int): Float {
            if (rawAmplitude <= 120) return CALM_AMPLITUDE
            val linear = (rawAmplitude.toFloat() / 18000f).coerceIn(0f, 1f)
            return min(1f, max(CALM_AMPLITUDE, sqrt(linear)))
        }

        fun parseWaveformCsv(csv: String): List<Float> =
            csv.split(",")
                .mapNotNull { it.trim().toFloatOrNull() }
                .map { it.coerceIn(0.12f, 1f) }
    }

    private val _liveAmplitude = MutableStateFlow(CALM_AMPLITUDE)
    val liveAmplitude: StateFlow<Float> = _liveAmplitude.asStateFlow()

    private val _liveWaveformBars = MutableStateFlow(List(LIVE_BAR_COUNT) { CALM_AMPLITUDE })
    val liveWaveformBars: StateFlow<List<Float>> = _liveWaveformBars.asStateFlow()

    private val _recordingError = MutableStateFlow<String?>(null)
    val recordingError: StateFlow<String?> = _recordingError.asStateFlow()

    // Playback state driven directly by MediaPlayer
    private val _activePlaybackUri = MutableStateFlow<String?>(null)
    val activePlaybackUri: StateFlow<String?> = _activePlaybackUri.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _playbackProgress = MutableStateFlow(0f)
    val playbackProgress: StateFlow<Float> = _playbackProgress.asStateFlow()

    private val _playbackCurrentSec = MutableStateFlow(0)
    val playbackCurrentSec: StateFlow<Int> = _playbackCurrentSec.asStateFlow()

    private val _playbackDurationSec = MutableStateFlow(0)
    val playbackDurationSec: StateFlow<Int> = _playbackDurationSec.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    fun startRecording(): Boolean {
        stopPlayback()
        stopRecordingCleanup()
        recordTickerJob?.cancel()
        _elapsedSeconds.value = 0
        _liveAmplitude.value = CALM_AMPLITUDE
        _liveWaveformBars.value = List(LIVE_BAR_COUNT) { CALM_AMPLITUDE }
        _isPaused.value = false
        _recordingError.value = null
        accumulatedRecordMs = 0L
        segmentStartMillis = System.currentTimeMillis()
        recordedAmplitudes.clear()

        requestAudioFocus()

        val success = try {
            val outputFile = File(context.cacheDir, "vibechat_voice_${System.currentTimeMillis()}.m4a")
            currentOutputFile = outputFile

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }

            recorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            recorder.setAudioEncodingBitRate(128000)
            recorder.setAudioSamplingRate(44100)
            recorder.setOutputFile(outputFile.absolutePath)
            recorder.prepare()
            recorder.start()

            mediaRecorder = recorder
            isRecording = true
            true
        } catch (e: Exception) {
            _recordingError.value = "Microphone unavailable: ${e.localizedMessage ?: "cannot start recording"}"
            currentOutputFile?.delete()
            currentOutputFile = null
            isRecording = false
            abandonAudioFocus()
            false
        }

        if (success) {
            startRecordTicker()
        }

        return success
    }

    fun pauseRecording(): Boolean {
        if (!isRecording || _isPaused.value) return false
        return try {
            mediaRecorder?.pause()
            accumulatedRecordMs += (System.currentTimeMillis() - segmentStartMillis).coerceAtLeast(0L)
            _isPaused.value = true
            _liveAmplitude.value = CALM_AMPLITUDE
            recordTickerJob?.cancel()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun resumeRecording(): Boolean {
        if (!isRecording || !_isPaused.value) return false
        return try {
            mediaRecorder?.resume()
            segmentStartMillis = System.currentTimeMillis()
            _isPaused.value = false
            startRecordTicker()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun startRecordTicker() {
        recordTickerJob?.cancel()
        recordTickerJob = scope.launch {
            while (isRecording && !_isPaused.value) {
                delay(60L)
                val totalMs = accumulatedRecordMs + (System.currentTimeMillis() - segmentStartMillis).coerceAtLeast(0L)
                _elapsedSeconds.value = (totalMs / 1000L).toInt()
                val amp = sampleNormalizedAmplitude()
                _liveAmplitude.value = amp
                val prev = _liveWaveformBars.value
                _liveWaveformBars.value = if (prev.size >= LIVE_BAR_COUNT) {
                    prev.drop(1) + amp
                } else {
                    (List(LIVE_BAR_COUNT - prev.size - 1) { CALM_AMPLITUDE } + prev + amp).takeLast(LIVE_BAR_COUNT)
                }
            }
        }
    }

    fun sampleNormalizedAmplitude(): Float {
        val raw = try {
            mediaRecorder?.maxAmplitude ?: 0
        } catch (_: Exception) {
            0
        }
        val normalized = normalizeAmplitude(raw)
        recordedAmplitudes.add(normalized)
        return normalized
    }

    data class VoiceRecordingResult(
        val filePath: String?,
        val durationSec: Int,
        val waveformCsv: String
    )

    fun stopRecording(): VoiceRecordingResult {
        recordTickerJob?.cancel()
        val totalMs = if (_isPaused.value) {
            accumulatedRecordMs
        } else {
            accumulatedRecordMs + (System.currentTimeMillis() - segmentStartMillis).coerceAtLeast(0L)
        }
        val elapsedSec = max(1, (totalMs / 1000L).toInt())

        try {
            mediaRecorder?.stop()
        } catch (_: Exception) {
        }
        stopRecordingCleanup()
        abandonAudioFocus()
        _elapsedSeconds.value = 0
        _isPaused.value = false

        val sampled = if (recordedAmplitudes.isEmpty()) {
            List(20) { 0.22f }
        } else {
            downsampleWaveform(recordedAmplitudes, 24)
        }
        val csv = sampled.joinToString(",") { String.format(Locale.US, "%.2f", it) }
        val file = currentOutputFile?.takeIf { it.exists() && it.length() > 0L }
        currentOutputFile = null
        return VoiceRecordingResult(
            filePath = file?.absolutePath,
            durationSec = elapsedSec,
            waveformCsv = csv
        )
    }

    fun cancelRecording() {
        recordTickerJob?.cancel()
        try {
            mediaRecorder?.stop()
        } catch (_: Exception) {
        }
        stopRecordingCleanup()
        abandonAudioFocus()
        currentOutputFile?.delete()
        currentOutputFile = null
        _elapsedSeconds.value = 0
        _liveAmplitude.value = CALM_AMPLITUDE
        _liveWaveformBars.value = List(LIVE_BAR_COUNT) { CALM_AMPLITUDE }
        _isPaused.value = false
    }

    fun discardRecordedFile(filePath: String?) {
        if (filePath.isNullOrBlank()) return
        if (_activePlaybackUri.value == filePath) {
            stopPlayback()
        }
        runCatching {
            val file = File(filePath)
            if (file.exists()) file.delete()
        }
    }

    private fun stopRecordingCleanup() {
        try {
            mediaRecorder?.release()
        } catch (_: Exception) {
        }
        mediaRecorder = null
        isRecording = false
    }

    /**
     * Plays or resumes a voice note from a local file path, content:// URI, or remote https:// URL.
     * Never fakes playback: calls [onError] if the source is missing or cannot be decoded.
     */
    fun playAudioFile(
        pathOrUrl: String?,
        onCompletion: () -> Unit = {},
        onError: (String) -> Unit = {}
    ): Boolean {
        if (pathOrUrl.isNullOrBlank()) {
            _playbackError.value = "Audio file is unavailable"
            onError("Audio file is unavailable")
            return false
        }

        // Resume if same URI is currently paused
        if (_activePlaybackUri.value == pathOrUrl && isPlayerPrepared && mediaPlayer != null && !_isPlaying.value) {
            return try {
                requestAudioFocus()
                applySpeed(_playbackSpeed.value)
                mediaPlayer?.start()
                _isPlaying.value = true
                _playbackError.value = null
                startPlaybackTicker()
                true
            } catch (_: Exception) {
                stopPlayback()
                onError("Unable to resume audio")
                false
            }
        }

        stopPlayback()
        _playbackError.value = null
        onPlaybackCompleteCallback = onCompletion
        onPlaybackErrorCallback = onError

        val isRemote = pathOrUrl.startsWith("http://", ignoreCase = true) ||
            pathOrUrl.startsWith("https://", ignoreCase = true)
        val isContentUri = pathOrUrl.startsWith("content://", ignoreCase = true)

        if (!isRemote && !isContentUri) {
            val file = File(pathOrUrl)
            if (!file.exists() || file.length() <= 0L) {
                val msg = "Audio file not found on this device"
                _playbackError.value = msg
                onError(msg)
                return false
            }
        }

        return try {
            requestAudioFocus()
            _activePlaybackUri.value = pathOrUrl
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                when {
                    isRemote -> setDataSource(pathOrUrl)
                    isContentUri -> setDataSource(context, Uri.parse(pathOrUrl))
                    else -> setDataSource(pathOrUrl)
                }
                setOnCompletionListener {
                    scope.launch {
                        playbackTickerJob?.cancel()
                        _isPlaying.value = false
                        _playbackProgress.value = 0f
                        _playbackCurrentSec.value = 0
                        abandonAudioFocus()
                        onPlaybackCompleteCallback?.invoke()
                    }
                }
                setOnErrorListener { _, _, _ ->
                    scope.launch {
                        val msg = "Unable to play voice note"
                        _playbackError.value = msg
                        stopPlayback()
                        onPlaybackErrorCallback?.invoke(msg)
                    }
                    true
                }
                setOnPreparedListener { mp ->
                    scope.launch {
                        isPlayerPrepared = true
                        _playbackDurationSec.value = max(1, (mp.duration / 1000L).toInt())
                        applySpeed(_playbackSpeed.value)
                        mp.start()
                        _isPlaying.value = true
                        startPlaybackTicker()
                    }
                }
            }
            mediaPlayer = player
            if (isRemote) {
                player.prepareAsync()
            } else {
                player.prepare()
            }
            true
        } catch (e: Exception) {
            val msg = "Could not play audio: ${e.localizedMessage ?: "unsupported format"}"
            _playbackError.value = msg
            stopPlayback()
            onError(msg)
            false
        }
    }

    fun pausePlayback() {
        playbackTickerJob?.cancel()
        try {
            if (mediaPlayer?.isPlaying == true) {
                mediaPlayer?.pause()
            }
        } catch (_: Exception) {
        }
        _isPlaying.value = false
        abandonAudioFocus()
    }

    fun seekTo(fraction: Float, targetUri: String? = null) {
        if (targetUri != null && _activePlaybackUri.value != targetUri) return
        val player = mediaPlayer ?: return
        if (!isPlayerPrepared) return
        val dur = player.duration.coerceAtLeast(1)
        val clamped = fraction.coerceIn(0f, 1f)
        val targetMs = (dur * clamped).toInt()
        try {
            player.seekTo(targetMs)
            _playbackProgress.value = clamped
            _playbackCurrentSec.value = (targetMs / 1000L).toInt()
        } catch (_: Exception) {
        }
    }

    fun cyclePlaybackSpeed(): Float {
        val next = when (_playbackSpeed.value) {
            1.0f -> 1.5f
            1.5f -> 2.0f
            else -> 1.0f
        }
        _playbackSpeed.value = next
        if (_isPlaying.value) {
            applySpeed(next)
        }
        return next
    }

    private fun applySpeed(speed: Float) {
        try {
            mediaPlayer?.let { mp ->
                val params = mp.playbackParams
                params.speed = speed
                mp.playbackParams = params
            }
        } catch (_: Exception) {
        }
    }

    private fun startPlaybackTicker() {
        playbackTickerJob?.cancel()
        playbackTickerJob = scope.launch {
            while (_isPlaying.value && mediaPlayer != null) {
                val mp = mediaPlayer ?: break
                val dur = runCatching { mp.duration }.getOrDefault(0)
                val pos = runCatching { mp.currentPosition }.getOrDefault(0)
                if (dur > 0) {
                    _playbackProgress.value = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                    _playbackCurrentSec.value = (pos / 1000L).toInt()
                    _playbackDurationSec.value = max(1, (dur / 1000L).toInt())
                }
                delay(75L)
            }
        }
    }

    fun stopPlayback() {
        playbackTickerJob?.cancel()
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        isPlayerPrepared = false
        _isPlaying.value = false
        _activePlaybackUri.value = null
        _playbackProgress.value = 0f
        _playbackCurrentSec.value = 0
        abandonAudioFocus()
    }

    fun release() {
        cancelRecording()
        stopPlayback()
    }

    private fun requestAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setOnAudioFocusChangeListener { change ->
                        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                            scope.launch {
                                if (_isPlaying.value) pausePlayback()
                            }
                        }
                    }
                    .build()
                audioFocusRequest = req
                am.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonAudioFocus() {
        val am = audioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { am.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        } catch (_: Exception) {
        }
    }

    private fun downsampleWaveform(samples: List<Float>, targetCount: Int): List<Float> {
        if (samples.size <= targetCount) return samples
        val step = samples.size.toFloat() / targetCount
        return List(targetCount) { idx ->
            val pos = (idx * step).toInt().coerceIn(0, samples.lastIndex)
            samples[pos]
        }
    }
}
