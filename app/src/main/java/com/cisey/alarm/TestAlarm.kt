package com.cisey.alarm

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * One temporary QA alarm, not the persistent alarm model of stage 3.
 * Activity and receiver run on the same main thread. The stored token is consumed once.
 */
class TestAlarm(private val context: Context) {
    private val manager = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    val prefs = context.getSharedPreferences("stage1_test", Context.MODE_PRIVATE)

    fun exactAllowed() = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()

    fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26 && notifications.getNotificationChannel(CHANNEL) == null) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL, context.getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH).apply {
                    setSound(null, null)
                    enableVibration(false)
                }
            )
        }
    }

    fun notificationsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return false
        if (Build.VERSION.SDK_INT >= 24 && !notifications.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < 26 ||
            notifications.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun triggerIntent(token: String) = Intent(context, TestAlarmReceiver::class.java)
        .setAction(ACTION).setData(Uri.parse("alarmqa://test/$token"))

    private fun showIntent() = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
    )

    private fun cancelOperation(token: String) {
        PendingIntent.getBroadcast(context, 0, triggerIntent(token),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)?.let {
            manager.cancel(it)
            it.cancel()
        }
    }

    fun schedule(): Boolean {
        if (!exactAllowed() || !notificationsAllowed()) return false
        cancel("idle")
        val token = UUID.randomUUID().toString()
        val whenMillis = System.currentTimeMillis() + 10_000
        val operation = PendingIntent.getBroadcast(context, 0, triggerIntent(token), PendingIntent.FLAG_IMMUTABLE)
        if (!prefs.edit().putString("token", token).putLong("planned", whenMillis)
                .putString("state", "pending").commit()) {
            operation.cancel()
            return false
        }
        return try {
            manager.setAlarmClock(AlarmManager.AlarmClockInfo(whenMillis, showIntent()), operation)
            true
        } catch (_: SecurityException) {
            cancel("error")
            false
        }
    }

    fun cancel(state: String = "cancelled") {
        val previous = prefs.getString("token", null)
        prefs.edit().remove("token").putString("state", state).commit()
        previous?.let(::cancelOperation)
        notifications.cancel(NOTIFICATION_ID)
    }

    fun invalidateIfPermissionLost() {
        if (prefs.getString("state", null) == "pending" && !exactAllowed()) cancel("lost")
    }

    fun receive(intent: Intent) {
        val token = intent.data?.lastPathSegment ?: return
        if (intent.action != ACTION || !TestTriggerPolicy.accepts(
                prefs.getString("token", null), token, prefs.getString("state", null))) return
        val planned = prefs.getLong("planned", 0)
        val fired = System.currentTimeMillis()
        // Consume before notification to prevent duplicate delivery of the same token.
        if (!prefs.edit().remove("token").putString("state", "blocked").putLong("fired", fired).commit()) return
        cancelOperation(token)
        createChannel()
        if (!notificationsAllowed()) return
        try {
            notifications.notify(NOTIFICATION_ID, buildNotification(planned, fired))
            prefs.edit().putString("state", "fired").commit()
        } catch (_: SecurityException) {
            // Permission changed between check and notification.
        }
    }

    @Suppress("DEPRECATION") // Notification.Builder without channel and priority are required on API 23–25.
    private fun buildNotification(planned: Long, fired: Long): Notification {
        val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL)
        else Notification.Builder(context).setPriority(Notification.PRIORITY_HIGH)
        return builder.setSmallIcon(R.drawable.ic_alarm)
            .setContentTitle(context.getString(R.string.notification_title))
            .setContentText(context.getString(R.string.notification_body, format(planned), format(fired)))
            .setCategory(Notification.CATEGORY_ALARM).setContentIntent(showIntent())
            .setAutoCancel(true).setWhen(fired).setShowWhen(true).build()
    }

    companion object {
        const val CHANNEL = "test_alarm"
        private const val ACTION = "com.cisey.alarm.qa.TEST_TRIGGER"
        private const val NOTIFICATION_ID = 1
        fun format(time: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(time))
    }
}
