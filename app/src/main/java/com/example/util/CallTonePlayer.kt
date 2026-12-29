package com.example.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays real, looping outgoing ringback tones and incoming call ringtones (+ vibration).
 * - Outgoing ringback uses USAGE_VOICE_COMMUNICATION so it routes via speaker/earpiece
 *   alongside the active call audio session.
 * - Incoming ringtone uses the device's default TYPE_RINGTONE with looping enabled and
 *   a synthesized chime fallback if no system ringtone is available.
 */
class CallTonePlayer(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    @Volatile
    private var incomingRingtone: Ringtone? = null

    @Volatile
    private var activeAudioTrack: AudioTrack? = null

    @Volatile
    private var vibrator: Vibrator? = null

    @Volatile
    private var isRingbackActive = false

    @Volatile
    private var isIncomingActive = false

    @Synchronized
    fun startOutgoingRingback() {
        stopAll()
        isRingbackActive = true
        try {
            val pcm = generateRingbackPcm(SAMPLE_RATE_HZ)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            val bufferBytes = pcm.size * 2
            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(pcm, 0, pcm.size)
            track.setLoopPoints(0, pcm.size, -1)
            track.play()
            activeAudioTrack = track
        } catch (_: Throwable) {
            isRingbackActive = false
            releaseTrack()
        }
    }

    @Synchronized
    fun startIncomingRingtone(vibrate: Boolean = true) {
        stopAll()
        isIncomingActive = true

        var startedSystemRingtone = false
        try {
            val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            if (uri != null) {
                val rt = RingtoneManager.getRingtone(appContext, uri)
                if (rt != null) {
                    rt.audioAttributes = AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        rt.isLooping = true
                    }
                    rt.play()
                    if (rt.isPlaying) {
                        incomingRingtone = rt
                        startedSystemRingtone = true
                    }
                }
            }
        } catch (_: Throwable) {
        }

        if (!startedSystemRingtone) {
            playFallbackIncomingChime()
        }

        if (vibrate && shouldVibrateForIncomingCall()) {
            startVibration()
        }
    }

    private fun playFallbackIncomingChime() {
        try {
            val pcm = generateIncomingChimePcm(SAMPLE_RATE_HZ)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE_HZ)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            val track = AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(format)
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()

            track.write(pcm, 0, pcm.size)
            track.setLoopPoints(0, pcm.size, -1)
            track.play()
            activeAudioTrack = track
        } catch (_: Throwable) {
            releaseTrack()
        }
    }

    private fun shouldVibrateForIncomingCall(): Boolean {
        val mode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        return mode != AudioManager.RINGER_MODE_SILENT
    }

    private fun startVibration() {
        try {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val vm = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
                vm?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return

            if (!vib.hasVibrator()) return
            val pattern = longArrayOf(0L, 500L, 900L)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
            } else {
                @Suppress("DEPRECATION")
                vib.vibrate(pattern, 0)
            }
            vibrator = vib
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun stopAll() {
        isRingbackActive = false
        isIncomingActive = false
        try {
            incomingRingtone?.stop()
        } catch (_: Throwable) {
        }
        incomingRingtone = null
        releaseTrack()
        try {
            vibrator?.cancel()
        } catch (_: Throwable) {
        }
        vibrator = null
    }

    fun isRinging(): Boolean = isRingbackActive || isIncomingActive

    private fun releaseTrack() {
        val track = activeAudioTrack
        activeAudioTrack = null
        if (track != null) {
            try {
                track.pause()
                track.flush()
                track.stop()
            } catch (_: Throwable) {
            }
            try {
                track.release()
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        const val SAMPLE_RATE_HZ = 16_000

        /**
         * Classic dual-frequency VoIP ringback tone (440 Hz + 480 Hz):
         * 1.5s gentle tone ON with 25ms fade in/out, followed by 2.5s silence.
         */
        fun generateRingbackPcm(sampleRateHz: Int = SAMPLE_RATE_HZ): ShortArray {
            val toneSamples = (sampleRateHz * 1.5f).toInt()
            val silenceSamples = (sampleRateHz * 2.5f).toInt()
            val totalSamples = toneSamples + silenceSamples
            val fadeSamples = (sampleRateHz * 0.025f).toInt().coerceAtLeast(1)
            val pcm = ShortArray(totalSamples)

            val twoPi = 2.0 * PI
            val ampPerTone = 0.20 * Short.MAX_VALUE // Combined peak ~0.40 of full scale
            for (i in 0 until toneSamples) {
                val env = when {
                    i < fadeSamples -> i.toDouble() / fadeSamples
                    i > toneSamples - fadeSamples -> (toneSamples - i).toDouble() / fadeSamples
                    else -> 1.0
                }
                val t = i.toDouble() / sampleRateHz
                val sample = (sin(twoPi * 440.0 * t) + sin(twoPi * 480.0 * t)) * ampPerTone * env
                pcm[i] = sample.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
            return pcm
        }

        /**
         * Fallback incoming ring chime (double soft chord pulse: 0.4s on, 0.2s off, 0.4s on, 1.8s off).
         */
        fun generateIncomingChimePcm(sampleRateHz: Int = SAMPLE_RATE_HZ): ShortArray {
            val pulseSamples = (sampleRateHz * 0.4f).toInt()
            val gapSamples = (sampleRateHz * 0.2f).toInt()
            val tailSilenceSamples = (sampleRateHz * 1.8f).toInt()
            val totalSamples = pulseSamples + gapSamples + pulseSamples + tailSilenceSamples
            val fadeSamples = (sampleRateHz * 0.02f).toInt().coerceAtLeast(1)
            val pcm = ShortArray(totalSamples)

            val twoPi = 2.0 * PI
            val ampPerTone = 0.14 * Short.MAX_VALUE
            fun fillPulse(startIdx: Int) {
                for (i in 0 until pulseSamples) {
                    val env = when {
                        i < fadeSamples -> i.toDouble() / fadeSamples
                        i > pulseSamples - fadeSamples -> (pulseSamples - i).toDouble() / fadeSamples
                        else -> 1.0
                    }
                    val t = i.toDouble() / sampleRateHz
                    val wave = sin(twoPi * 523.25 * t) + sin(twoPi * 659.25 * t) + sin(twoPi * 783.99 * t)
                    pcm[startIdx + i] = (wave * ampPerTone * env)
                        .toInt()
                        .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                        .toShort()
                }
            }

            fillPulse(0)
            fillPulse(pulseSamples + gapSamples)
            return pcm
        }
    }
}
