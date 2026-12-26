package com.cisey.alarm

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/**
 * Zero-asset synthesized fallback tone (880 Hz / 660 Hz alarm pulse) using AudioTrack MODE_STATIC.
 * Guarantees audible ringing even if the device has no configured or readable default ringtone.
 */
internal class SynthesizedAlarmTone(private val audioAttributes: AudioAttributes) {
    private var track: AudioTrack? = null

    fun start(initialVolume: Float): Boolean {
        stop()
        val samples = generateLoopSamples()
        val bufferBytes = samples.size * 2
        var candidate: AudioTrack? = null
        return try {
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()
            val audioTrack = AudioTrack(
                audioAttributes,
                format,
                bufferBytes,
                AudioTrack.MODE_STATIC,
                AudioManager.AUDIO_SESSION_ID_GENERATE
            )
            candidate = audioTrack
            val written = audioTrack.write(samples, 0, samples.size)
            if (written != samples.size || audioTrack.setLoopPoints(0, samples.size, -1) != AudioTrack.SUCCESS ||
                audioTrack.setVolume(initialVolume.coerceIn(0f, 1f)) != AudioTrack.SUCCESS) return false
            audioTrack.play()
            track = audioTrack
            candidate = null
            true
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: IllegalStateException) {
            false
        } catch (_: UnsupportedOperationException) {
            false
        } finally {
            candidate?.release()
        }
    }

    fun setVolume(volume: Float) {
        try {
            track?.setVolume(volume.coerceIn(0f, 1f))
        } catch (_: IllegalStateException) {
            // Track already stopped/released.
        }
    }

    fun stop() {
        val current = track ?: return
        track = null
        try {
            if (current.playState == AudioTrack.PLAYSTATE_PLAYING) {
                current.stop()
            }
        } catch (_: IllegalStateException) {
            // Ignore already stopped state.
        } finally {
            current.release()
        }
    }

    private fun generateLoopSamples(): ShortArray {
        val samples = ShortArray(SAMPLE_RATE)
        val fadeSamples = 160
        for (i in samples.indices) {
            val pulseIndex = i / (SAMPLE_RATE / 4) // 4 quarter-second segments
            val localIndex = i % (SAMPLE_RATE / 4)
            val segmentLen = SAMPLE_RATE / 4
            val active = pulseIndex == 0 || pulseIndex == 1 || pulseIndex == 2
            if (!active) {
                samples[i] = 0
                continue
            }
            val freq = if (pulseIndex == 1) 660.0 else 880.0
            val envelope = when {
                localIndex < fadeSamples -> localIndex.toDouble() / fadeSamples
                localIndex > segmentLen - fadeSamples -> (segmentLen - localIndex).toDouble() / fadeSamples
                else -> 1.0
            }
            val value = sin(2.0 * PI * freq * i / SAMPLE_RATE) * envelope * AMPLITUDE
            samples[i] = value.toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return samples
    }

    companion object {
        const val SYNTH_URI = "builtin://alarm-pulse"
        private const val SAMPLE_RATE = 8_000
        private const val AMPLITUDE = 22_000.0
    }
}
