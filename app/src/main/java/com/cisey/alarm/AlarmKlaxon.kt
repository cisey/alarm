package com.cisey.alarm

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import java.io.IOException

/**
 * Plays looping USAGE_ALARM audio (with automatic synthesized fallback), vibration, and Gentle Wake.
 * Always called while a foreground service (or visible preview Activity) is active to satisfy
 * Android 15–17 background audio restrictions.
 */
internal class AlarmKlaxon(context: Context) {
    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val alarmAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    private var player: MediaPlayer? = null
    private var synthTone: SynthesizedAlarmTone? = null
    private var focusRequest: AudioFocusRequest? = null
    private var vibrator: Vibrator? = null
    private var rampStartElapsed = 0L
    private var gentleWakeEnabled = false
    private var running = false

    private val rampRunnable = object : Runnable {
        override fun run() {
            if (!running) return
            val elapsed = SystemClock.elapsedRealtime() - rampStartElapsed
            val volume = GentleWakeController.volumeAt(
                elapsedMillis = elapsed,
                rampDurationMillis = GentleWakeController.DEFAULT_RAMP_MILLIS,
                enabled = gentleWakeEnabled
            )
            applyVolume(volume)
            if (elapsed < GentleWakeController.DEFAULT_RAMP_MILLIS) {
                handler.postDelayed(this, GentleWakeController.STEP_INTERVAL_MILLIS)
            }
        }
    }

    fun start(
        ringtoneUri: String?,
        vibrate: Boolean,
        gentleWake: Boolean,
        withVibration: Boolean = vibrate
    ) {
        stop()
        running = true
        gentleWakeEnabled = gentleWake
        rampStartElapsed = SystemClock.elapsedRealtime()
        val initialVolume = GentleWakeController.volumeAt(
            elapsedMillis = 0L,
            rampDurationMillis = GentleWakeController.DEFAULT_RAMP_MILLIS,
            enabled = gentleWake
        )

        if (ringtoneUri != SILENT_URI) {
            requestFocus()
            startAudio(ringtoneUri, initialVolume)
            if (gentleWake) {
                handler.postDelayed(rampRunnable, GentleWakeController.STEP_INTERVAL_MILLIS)
            }
        }
        if (withVibration) {
            startVibration()
        }
    }

    fun stop() {
        running = false
        handler.removeCallbacks(rampRunnable)
        player?.let {
            try {
                if (it.isPlaying) it.stop()
            } catch (_: IllegalStateException) {
                // Player already stopped or in error state.
            } finally {
                it.release()
            }
        }
        player = null
        synthTone?.stop()
        synthTone = null
        vibrator?.let {
            try {
                it.cancel()
            } catch (_: RuntimeException) {
                // Ignore OEM vibrator teardown exceptions.
            }
        }
        vibrator = null
        abandonFocus()
    }

    private fun startAudio(ringtoneUri: String?, initialVolume: Float) {
        if (ringtoneUri == SynthesizedAlarmTone.SYNTH_URI) {
            startFallbackTone(initialVolume)
            return
        }
        val candidates = buildCandidateUris(ringtoneUri)
        for (uri in candidates) {
            if (tryStartMediaPlayer(uri, initialVolume)) return
        }
        startFallbackTone(initialVolume)
    }

    private fun buildCandidateUris(customUri: String?): List<Uri> {
        val list = mutableListOf<Uri>()
        if (!customUri.isNullOrBlank() && customUri != SILENT_URI) {
            list += Uri.parse(customUri)
        }
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)?.let(list::add)
        Settings.System.DEFAULT_ALARM_ALERT_URI?.let(list::add)
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)?.let(list::add)
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)?.let(list::add)
        return list.distinct()
    }

    private fun tryStartMediaPlayer(uri: Uri, initialVolume: Float): Boolean {
        val mediaPlayer = MediaPlayer()
        return try {
            mediaPlayer.setAudioAttributes(alarmAttributes)
            mediaPlayer.setDataSource(appContext, uri)
            mediaPlayer.isLooping = true
            mediaPlayer.setOnErrorListener { failed, _, _ ->
                failed.release()
                if (player === failed) {
                    player = null
                    if (running) {
                        val elapsed = SystemClock.elapsedRealtime() - rampStartElapsed
                        val vol = GentleWakeController.volumeAt(elapsed, enabled = gentleWakeEnabled)
                        startFallbackTone(vol)
                    }
                }
                true
            }
            mediaPlayer.prepare()
            mediaPlayer.setVolume(initialVolume, initialVolume)
            mediaPlayer.start()
            player = mediaPlayer
            true
        } catch (_: IOException) {
            mediaPlayer.release()
            false
        } catch (_: SecurityException) {
            mediaPlayer.release()
            false
        } catch (_: IllegalArgumentException) {
            mediaPlayer.release()
            false
        } catch (_: IllegalStateException) {
            mediaPlayer.release()
            false
        }
    }

    private fun startFallbackTone(initialVolume: Float) {
        val fallback = SynthesizedAlarmTone(alarmAttributes)
        if (fallback.start(initialVolume)) {
            synthTone = fallback
        }
    }

    private fun applyVolume(volume: Float) {
        val clamped = volume.coerceIn(GentleWakeController.MIN_VOLUME, 1.0f)
        try {
            player?.setVolume(clamped, clamped)
        } catch (_: IllegalStateException) {
            // Player already released.
        }
        synthTone?.setVolume(clamped)
    }

    private fun startVibration() {
        val activeVibrator = resolveVibrator() ?: return
        if (!activeVibrator.hasVibrator()) return
        val pattern = longArrayOf(0L, 500L, 500L)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                val effect = VibrationEffect.createWaveform(pattern, 0)
                val vibAttrs = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                activeVibrator.vibrate(effect, vibAttrs)
            } else if (Build.VERSION.SDK_INT >= 26) {
                @Suppress("DEPRECATION") // AudioAttributes overload required on API 26–32.
                activeVibrator.vibrate(VibrationEffect.createWaveform(pattern, 0), alarmAttributes)
            } else {
                @Suppress("DEPRECATION") // Legacy repeating pattern overload required on API 23–25.
                activeVibrator.vibrate(pattern, 0, alarmAttributes)
            }
            vibrator = activeVibrator
        } catch (_: RuntimeException) {
            // Ignore device-specific vibrator errors.
        }
    }

    private fun resolveVibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) {
            appContext.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            appContext.getSystemService(Vibrator::class.java)
        }

    private fun requestFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(alarmAttributes)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            focusRequest = request
            manager.requestAudioFocus(request)
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(
                null,
                AudioManager.STREAM_ALARM,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
            )
        }
    }

    private fun abandonFocus() {
        val manager = audioManager ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            focusRequest?.let { manager.abandonAudioFocusRequest(it) }
            focusRequest = null
        } else {
            @Suppress("DEPRECATION")
            manager.abandonAudioFocus(null)
        }
    }

    companion object {
        const val SILENT_URI = "silent"
    }
}
