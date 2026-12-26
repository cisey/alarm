package com.cisey.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.net.Uri
import android.widget.Toast

/**
 * Foreground mediaPlayback service that holds the ringing alarm lifecycle, plays USAGE_ALARM audio
 * and vibration via AlarmKlaxon, posts the full-screen alarm notification, and auto-silences after
 * AlarmWakeLock.MAX_RING_MILLIS.
 */
class AlarmRingingService : Service() {
    private lateinit var notifications: NotificationManager
    private lateinit var klaxon: AlarmKlaxon
    private val handler = Handler(Looper.getMainLooper())
    private var ownedSessionToken: String? = null

    private val autoSilenceRunnable = Runnable {
        val current = RingingStateRegistry.current
        if (current != null) {
            val coordinator = AlarmSystem.coordinator(this)
            if (coordinator.isRingingSession(current.sessionToken)) {
                coordinator.dismissRinging(current.sessionToken, notifyStopService = false)
                postMissedNotification(current.label)
                stopRinging()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        notifications = getSystemService(NotificationManager::class.java)
        klaxon = AlarmKlaxon(this)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val coordinator = AlarmSystem.coordinator(this)
        val token = intent?.getStringExtra(EXTRA_SESSION)
        when (intent?.action) {
            ACTION_DISMISS, ACTION_SNOOZE -> {
                // A delayed PendingIntent from any earlier session must be inert.
                if (token != null && RingingStateRegistry.current?.sessionToken == token && coordinator.isRingingSession(token)) {
                    val success = if (intent.action == ACTION_DISMISS) coordinator.dismissRinging(token, notifyStopService = false)
                        else coordinator.snoozeRinging(token, notifyStopService = false)
                    if (success) stopRinging()
                    else RingingStateRegistry.current?.let { info ->
                        try {
                            notifications.notify(RINGING_NOTIFICATION_ID, buildRingingNotification(info, actionFailed = true))
                        } catch (_: SecurityException) { /* Permission revoked. */ }
                        Toast.makeText(this, R.string.ringing_action_failed, Toast.LENGTH_LONG).show()
                    }
                } else if (RingingStateRegistry.current == null) {
                    stopSelfResult(startId)
                }
            }
            ACTION_START -> {
                if (token != null && coordinator.isRingingSession(token)) {
                    val alarmId = intent.getLongExtra(EXTRA_ALARM_ID, 0L)
                    val label = intent.getStringExtra(EXTRA_LABEL).orEmpty()
                    val ringtoneUri = intent.getStringExtra(EXTRA_RINGTONE_URI)
                    val vibrate = intent.getBooleanExtra(EXTRA_VIBRATE, true)
                    val gentleWake = intent.getBooleanExtra(EXTRA_GENTLE_WAKE, true)
                    val snoozeMinutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, AlarmEntry.DEFAULT_SNOOZE_MINUTES)
                    val count = intent.getIntExtra(EXTRA_MEMBER_COUNT, 1)
                    try {
                        startRinging(alarmId, label, ringtoneUri, vibrate, gentleWake, snoozeMinutes, token, count)
                    } catch (_: SecurityException) {
                        coordinator.dismissRinging(token, notifyStopService = false)
                        postMissedNotification(label)
                        stopRinging()
                    } catch (_: IllegalStateException) {
                        coordinator.dismissRinging(token, notifyStopService = false)
                        postMissedNotification(label)
                        stopRinging()
                    }
                } else if (RingingStateRegistry.current == null) {
                    stopSelfResult(startId)
                }
            }
            else -> if (RingingStateRegistry.current == null) stopSelfResult(startId)
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoSilenceRunnable)
        klaxon.stop()
        if (RingingStateRegistry.current?.sessionToken == ownedSessionToken) RingingStateRegistry.update(null)
        if (AlarmSystem.clearRingingSession(ownedSessionToken)) AlarmWakeLock.release()
        super.onDestroy()
    }

    private fun startRinging(
        alarmId: Long,
        label: String,
        ringtoneUri: String?,
        vibrate: Boolean,
        gentleWake: Boolean,
        snoozeMinutes: Int,
        sessionToken: String,
        memberCount: Int
    ) {
        ownedSessionToken = sessionToken
        AlarmWakeLock.acquire(this)
        ensureChannels()
        val info = ActiveRingInfo(alarmId, label, snoozeMinutes, gentleWake, vibrate, sessionToken, memberCount)
        RingingStateRegistry.update(info)

        val notification = buildRingingNotification(info)
        // Promote to foreground BEFORE starting audio to comply with Android 15–17 audio rules.
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                RINGING_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(RINGING_NOTIFICATION_ID, notification)
        }

        handler.removeCallbacks(autoSilenceRunnable)
        handler.postDelayed(autoSilenceRunnable, AlarmWakeLock.MAX_RING_MILLIS)
        klaxon.start(ringtoneUri = ringtoneUri, vibrate = vibrate, gentleWake = gentleWake,
            onAudioWarning = {
                if (RingingStateRegistry.current?.sessionToken == sessionToken) {
                    try {
                        notifications.notify(RINGING_NOTIFICATION_ID, buildRingingNotification(info, audioWarning = true))
                    } catch (_: SecurityException) { /* Permission revoked. */ }
                }
            })
    }

    private fun stopRinging() {
        handler.removeCallbacks(autoSilenceRunnable)
        klaxon.stop()
        if (RingingStateRegistry.current?.sessionToken == ownedSessionToken) RingingStateRegistry.update(null)
        val releaseLock = AlarmSystem.clearRingingSession(ownedSessionToken)
        if (Build.VERSION.SDK_INT >= 24) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        if (releaseLock) AlarmWakeLock.release()
        stopSelf()
    }

    private fun ensureChannels() {
        if (Build.VERSION.SDK_INT < 26) return
        if (notifications.getNotificationChannel(CHANNEL_RINGING) == null) {
            notifications.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_RINGING,
                    getString(R.string.channel_ringing_name),
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    // AlarmKlaxon manages looping USAGE_ALARM audio and vibration directly.
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
            )
        }
        if (notifications.getNotificationChannel(CHANNEL_MISSED) == null) {
            notifications.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_MISSED,
                    getString(R.string.channel_missed_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
    }

    @Suppress("DEPRECATION") // Non-channel Notification.Builder + priority required on API 23–25.
    private fun buildRingingNotification(info: ActiveRingInfo, audioWarning: Boolean = false, actionFailed: Boolean = false): Notification {
        val alertIntent = Intent(this, AlarmAlertActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
        val fullScreenPi = PendingIntent.getActivity(
            this,
            REQ_FULL_SCREEN,
            alertIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val dismissPi = PendingIntent.getService(
            this,
            REQ_DISMISS,
            ringActionIntent(this, ACTION_DISMISS, info.sessionToken),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val snoozePi = PendingIntent.getService(
            this,
            REQ_SNOOZE,
            ringActionIntent(this, ACTION_SNOOZE, info.sessionToken),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (info.label.isNotBlank()) info.label else getString(R.string.alarm_ringing_title)
        val body = if (actionFailed) {
            getString(R.string.ringing_action_failed)
        } else if (audioWarning) {
            getString(R.string.audio_warning)
        } else if (info.gentleWake) {
            getString(R.string.alarm_ringing_gentle_body)
        } else {
            getString(R.string.alarm_ringing_body)
        }
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_RINGING)
        } else {
            Notification.Builder(this).setPriority(Notification.PRIORITY_MAX)
        }
        val snoozeAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_alarm),
            if (info.memberCount > 1) getString(R.string.snooze_all) else getString(R.string.snooze_minutes, info.snoozeMinutes),
            snoozePi
        ).build()
        val dismissAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_alarm),
            getString(R.string.dismiss),
            dismissPi
        ).build()
        return builder
            .setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setCategory(Notification.CATEGORY_ALARM)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setContentIntent(fullScreenPi)
            .setFullScreenIntent(fullScreenPi, true)
            .addAction(snoozeAction)
            .addAction(dismissAction)
            .build()
    }

    @Suppress("DEPRECATION") // Non-channel Notification.Builder required on API 23–25.
    private fun postMissedNotification(label: String) {
        val openPi = PendingIntent.getActivity(
            this,
            REQ_OPEN_MAIN,
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_MISSED)
        } else {
            Notification.Builder(this).setPriority(Notification.PRIORITY_DEFAULT)
        }
        val text = if (label.isNotBlank()) {
            getString(R.string.alarm_silenced_label, label)
        } else {
            getString(R.string.alarm_silenced_body)
        }
        try {
            notifications.notify(
                MISSED_NOTIFICATION_ID,
                builder
                    .setSmallIcon(R.drawable.ic_alarm)
                    .setContentTitle(getString(R.string.alarm_silenced_title))
                    .setContentText(text)
                    .setCategory(Notification.CATEGORY_ALARM)
                    .setAutoCancel(true)
                    .setContentIntent(openPi)
                    .build()
            )
        } catch (_: SecurityException) {
            // POST_NOTIFICATIONS revoked during ringing.
        }
    }

    companion object {
        const val CHANNEL_RINGING = "alarm_ringing"
        const val CHANNEL_MISSED = "alarm_missed"
        const val ACTION_START = "com.cisey.alarm.action.RING_START"
        const val ACTION_DISMISS = "com.cisey.alarm.action.RING_DISMISS"
        const val ACTION_SNOOZE = "com.cisey.alarm.action.RING_SNOOZE"
        private const val EXTRA_ALARM_ID = "alarm_id"
        private const val EXTRA_LABEL = "label"
        private const val EXTRA_RINGTONE_URI = "ringtone_uri"
        private const val EXTRA_VIBRATE = "vibrate"
        private const val EXTRA_GENTLE_WAKE = "gentle_wake"
        private const val EXTRA_SNOOZE_MINUTES = "snooze_minutes"
        private const val EXTRA_SESSION = "ring_session"
        private const val EXTRA_MEMBER_COUNT = "member_count"
        private const val RINGING_NOTIFICATION_ID = 1001
        private const val MISSED_NOTIFICATION_ID = 1002
        private const val REQ_FULL_SCREEN = 201
        private const val REQ_DISMISS = 202
        private const val REQ_OPEN_MAIN = 203
        private const val REQ_SNOOZE = 204

        fun startRinging(
            context: Context,
            alarmId: Long,
            label: String,
            ringtoneUri: String?,
            vibrate: Boolean,
            gentleWake: Boolean,
            snoozeMinutes: Int = AlarmEntry.DEFAULT_SNOOZE_MINUTES,
            sessionToken: String,
            memberCount: Int
        ): Boolean {
            AlarmWakeLock.acquire(context)
            val intent = Intent(context, AlarmRingingService::class.java)
                .setAction(ACTION_START)
                .putExtra(EXTRA_ALARM_ID, alarmId)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_RINGTONE_URI, ringtoneUri)
                .putExtra(EXTRA_VIBRATE, vibrate)
                .putExtra(EXTRA_GENTLE_WAKE, gentleWake)
                .putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
                .putExtra(EXTRA_SESSION, sessionToken)
                .putExtra(EXTRA_MEMBER_COUNT, memberCount)
            return try {
                if (Build.VERSION.SDK_INT >= 26) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                true
            } catch (_: IllegalStateException) {
                AlarmWakeLock.release()
                false
            } catch (_: SecurityException) {
                AlarmWakeLock.release()
                false
            }
        }

        private fun ringActionIntent(context: Context, action: String, sessionToken: String): Intent =
            Intent(context, AlarmRingingService::class.java)
                .setAction(action)
                .setData(Uri.Builder().scheme("alarmqa").authority("ring").appendPath(sessionToken).appendPath(action).build())
                .putExtra(EXTRA_SESSION, sessionToken)

        fun dismiss(context: Context, sessionToken: String?) {
            if (sessionToken == null) return
            // Match under the coordinator lock before stopping the active service.
            if (!AlarmSystem.coordinator(context).dismissRinging(sessionToken)) {
                Toast.makeText(context, R.string.ringing_action_failed, Toast.LENGTH_LONG).show()
            }
        }

        fun snooze(context: Context, sessionToken: String?) {
            if (sessionToken == null) return
            if (!AlarmSystem.coordinator(context).snoozeRinging(sessionToken)) {
                Toast.makeText(context, R.string.ringing_action_failed, Toast.LENGTH_LONG).show()
            }
        }
    }
}
