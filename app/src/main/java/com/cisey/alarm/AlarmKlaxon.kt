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
import java.util.concurrent.Future
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException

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
    private var generation = 0
    private var prepareJob: Future<*>? = null
    private var prepareTimeout: Runnable? = null
    private var warning: () -> Unit = {}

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
        withVibration: Boolean = vibrate,
        onAudioWarning: () -> Unit = {}
    ) {
        stop()
        running = true
        gentleWakeEnabled = gentleWake
        rampStartElapsed = SystemClock.elapsedRealtime()
        warning = onAudioWarning
        // Vibration and controls begin immediately even if the selected provider stalls.
        if (withVibration) startVibration()
        if (ringtoneUri != SILENT_URI) {
            if (!requestFocus()) warning()
            startAudio(ringtoneUri)
            if (gentleWake) handler.postDelayed(rampRunnable, GentleWakeController.STEP_INTERVAL_MILLIS)
        }
    }

    fun stop() {
        running = false
        generation++
        prepareTimeout?.let(handler::removeCallbacks)
        prepareTimeout = null
        prepareJob?.cancel(true)
        prepareJob = null
        warning = {}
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

    private fun currentVolume(): Float = GentleWakeController.volumeAt(
        SystemClock.elapsedRealtime() - rampStartElapsed, enabled = gentleWakeEnabled
    )

    private fun startAudio(ringtoneUri: String?) {
        if (ringtoneUri == SynthesizedAlarmTone.SYNTH_URI) {
            startFallbackTone(currentVolume())
            return
        }
        val ticket = generation
        // Provider lookup, setDataSource, and prepare may all block. Use a bounded
        // daemon pool; a timed-out provider cannot block the UI or grow unbounded threads.
        val timeout = Runnable {
            if (running && generation == ticket && player == null) {
                generation++ // invalidate a late completion from the worker
                prepareJob?.cancel(true)
                prepareJob = null
                prepareTimeout = null
                startFallbackTone(currentVolume())
            }
        }
        prepareTimeout = timeout
        handler.postDelayed(timeout, PREPARE_TIMEOUT_MILLIS)
        try {
            prepareJob = AUDIO_WORKERS.submit {
                var prepared: MediaPlayer? = null
                try {
                    for (uri in buildCandidateUris(ringtoneUri)) {
                        if (Thread.currentThread().isInterrupted) break
                        prepared = prepareMediaPlayer(uri)
                        if (prepared != null) break
                    }
                } catch (_: RuntimeException) {
                    // Device/provider failure: use the local fallback.
                }
                val result = prepared
                handler.post {
                    if (!running || generation != ticket) {
                        result?.release()
                    } else {
                        handler.removeCallbacks(timeout)
                        prepareTimeout = null
                        prepareJob = null
                        if (result == null) startFallbackTone(currentVolume())
                        else activatePlayer(result)
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            handler.removeCallbacks(timeout)
            prepareTimeout = null
            startFallbackTone(currentVolume())
        }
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

    private fun prepareMediaPlayer(uri: Uri): MediaPlayer? {
        val mediaPlayer = MediaPlayer()
        return try {
            mediaPlayer.setAudioAttributes(alarmAttributes)
            mediaPlayer.setDataSource(appContext, uri)
            mediaPlayer.isLooping = true
            mediaPlayer.prepare()
            mediaPlayer
        } catch (_: IOException) {
            mediaPlayer.release()
            null
        } catch (_: RuntimeException) {
            mediaPlayer.release()
            null
        }
    }

    private fun activatePlayer(mediaPlayer: MediaPlayer) {
        try {
            mediaPlayer.setOnErrorListener { failed, _, _ ->
                if (player === failed) {
                    player = null
                    failed.release()
                    if (running) startFallbackTone(currentVolume())
                }
                true
            }
            val volume = currentVolume()
            mediaPlayer.setVolume(volume, volume)
            player = mediaPlayer
            mediaPlayer.start()
        } catch (_: RuntimeException) {
            player = null
            mediaPlayer.release()
            if (running) startFallbackTone(currentVolume())
        }
    }

    private fun startFallbackTone(initialVolume: Float) {
        val fallback = SynthesizedAlarmTone(alarmAttributes)
        if (fallback.start(initialVolume)) {
            synthTone = fallback
        } else {
            fallback.stop()
            warning()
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

    private fun requestFocus(): Boolean {
        val manager = audioManager ?: return false
        if (Build.VERSION.SDK_INT >= 26) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(alarmAttributes)
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener { }
                .build()
            focusRequest = request
            return manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            return manager.requestAudioFocus(
                null,
                AudioManager.STREAM_ALARM,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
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
        const val SILENT_URI = AlarmEntry.SILENT_URI
        private const val PREPARE_TIMEOUT_MILLIS = 3_000L
        private val AUDIO_WORKERS = ThreadPoolExecutor(
            0, 2, 30L, TimeUnit.SECONDS, SynchronousQueue()
        ) { task -> Thread(task, "alarm-audio-prepare").apply { isDaemon = true } }
    }
}
