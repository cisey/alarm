package com.cisey.alarm

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import java.util.UUID

/**
 * Android wiring for AlarmCoordinator using device-protected SQLite + SharedPreferences
 * so scheduling, triggering, and boot reconciliation work seamlessly in Direct Boot mode.
 */
internal object AlarmSystem {
    private const val PREFS_NAME = "alarm_scheduler_state"
    private const val KEY_TOKEN = "scheduled_token"
    private const val KEY_DUE_UTC = "scheduled_due_utc"
    private const val KEY_RINGING_ID = "ringing_alarm_id"
    private const val KEY_RINGING_IDS = "ringing_alarm_ids"
    private const val KEY_RINGING_SESSION = "ringing_session"
    private const val KEY_PENDING_TOKEN = "pending_token"
    private const val KEY_PENDING_DUE = "pending_due_utc"
    private const val KEY_PLAN_FAILED = "plan_failed"
    private const val MISSED_NOTIFICATION_BASE_ID = 2000
    private val COORDINATOR_LOCK = Any()
    @Volatile private var liveRingingToken: String? = null

    /** True only if no newer handoff owns the process-wide wake lock. */
    fun clearRingingSession(token: String?): Boolean = synchronized(COORDINATOR_LOCK) {
        if (liveRingingToken != null && liveRingingToken != token) return false
        liveRingingToken = null
        true
    }

    fun coordinator(context: Context): AlarmCoordinator {
        val appContext = context.applicationContext
        val storageContext = appContext.deviceStorageContext()
        val prefs = storageContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val alarmManager = appContext.getSystemService(AlarmManager::class.java)
        val notifications = appContext.getSystemService(NotificationManager::class.java)

        val stateStore = object : SchedulerStateStore {
            override fun read(): SchedulerState = SchedulerState(
                scheduledToken = prefs.getString(KEY_TOKEN, null),
                scheduledDueUtc = prefs.getLong(KEY_DUE_UTC, 0L),
                ringingAlarmId = prefs.getLong(KEY_RINGING_ID, 0L),
                ringingAlarmIds = prefs.getString(KEY_RINGING_IDS, "").orEmpty().split(',')
                    .mapNotNull { it.toLongOrNull()?.takeIf { id -> id > 0L } },
                ringingSessionToken = prefs.getString(KEY_RINGING_SESSION, null),
                pendingToken = prefs.getString(KEY_PENDING_TOKEN, null),
                pendingDueUtc = prefs.getLong(KEY_PENDING_DUE, 0L),
                planFailed = prefs.getBoolean(KEY_PLAN_FAILED, false)
            )

            // Synchronous commit() is required before releasing BroadcastReceiver wake lock
            // or registering/cancelling PendingIntents in AlarmManager.
            @SuppressLint("ApplySharedPref")
            override fun save(state: SchedulerState): Boolean = prefs.edit()
                .apply {
                    if (state.scheduledToken == null) remove(KEY_TOKEN) else putString(KEY_TOKEN, state.scheduledToken)
                    if (state.pendingToken == null) remove(KEY_PENDING_TOKEN) else putString(KEY_PENDING_TOKEN, state.pendingToken)
                    if (state.ringingSessionToken == null) remove(KEY_RINGING_SESSION) else putString(KEY_RINGING_SESSION, state.ringingSessionToken)
                }
                .putLong(KEY_DUE_UTC, state.scheduledDueUtc)
                .putLong(KEY_RINGING_ID, state.ringingAlarmId)
                .putString(KEY_RINGING_IDS, state.ringingAlarmIds.joinToString(","))
                .putLong(KEY_PENDING_DUE, state.pendingDueUtc)
                .putBoolean(KEY_PLAN_FAILED, state.planFailed)
                .commit()
        }

        val gateway = object : SchedulerGateway {
            override fun exactAllowed(): Boolean = canScheduleExactAlarms(appContext)

            override fun setAlarmClock(token: String, triggerAtUtc: Long, alarmId: Long) {
                val operation = PendingIntent.getBroadcast(
                    appContext,
                    0,
                    triggerIntent(appContext, token),
                    PendingIntent.FLAG_IMMUTABLE
                )
                val showPi = PendingIntent.getActivity(
                    appContext,
                    0,
                    Intent(appContext, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(triggerAtUtc, showPi),
                    operation
                )
            }

            override fun cancelAlarmClock(token: String) {
                PendingIntent.getBroadcast(
                    appContext,
                    0,
                    triggerIntent(appContext, token),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
                )?.let {
                    alarmManager.cancel(it)
                    it.cancel()
                }
            }

            override fun startRinging(alarm: AlarmEntry, sessionToken: String, memberCount: Int): Boolean {
                liveRingingToken = sessionToken
                val started = AlarmRingingService.startRinging(
                    context = appContext,
                    alarmId = alarm.id,
                    label = alarm.label,
                    ringtoneUri = alarm.ringtoneUri,
                    vibrate = alarm.vibrate,
                    gentleWake = alarm.gentleWake,
                    snoozeMinutes = alarm.snoozeMinutes,
                    sessionToken = sessionToken,
                    memberCount = memberCount
                )
                if (!started) clearRingingSession(sessionToken)
                return started
            }

            override fun ownsRingingSession(token: String): Boolean = liveRingingToken == token

            override fun stopRinging() {
                liveRingingToken = null
                appContext.stopService(Intent(appContext, AlarmRingingService::class.java))
            }

            override fun notifyMissedAlarms(missed: List<AlarmEntry>) {
                postMissedNotifications(appContext, notifications, missed)
            }
        }

        return AlarmCoordinator(
            repository = SqliteAlarmRepository(appContext),
            stateStore = stateStore,
            gateway = gateway,
            nowMillis = System::currentTimeMillis,
            nextToken = { UUID.randomUUID().toString() },
            lock = COORDINATOR_LOCK,
            elapsedMillis = SystemClock::elapsedRealtime,
            bootCount = {
                if (Build.VERSION.SDK_INT >= 24) Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1)
                else -1
            }
        )
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        return context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
    }

    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 34) return true
        return context.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() == true
    }

    fun notificationsAllowed(context: Context): Boolean {
        val notifications = context.getSystemService(NotificationManager::class.java) ?: return false
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        if (Build.VERSION.SDK_INT >= 24) {
            if (!notifications.areNotificationsEnabled()) return false
        } else if (!areNotificationsEnabledApi23(context)) {
            return false
        }
        return Build.VERSION.SDK_INT < 26 ||
            notifications.getNotificationChannel(AlarmRingingService.CHANNEL_RINGING)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** Missing channel is not a failure: it is created at the first ring. */
    fun ringingChannelLow(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 26) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        val importance = manager.getNotificationChannel(AlarmRingingService.CHANNEL_RINGING)?.importance ?: return false
        return importance in 1 until NotificationManager.IMPORTANCE_HIGH
    }

    // Executed only on Android 6.0 (API 23), where NotificationManager.areNotificationsEnabled()
    // does not exist and non-SDK interface restrictions do not apply.
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun areNotificationsEnabledApi23(context: Context): Boolean {
        return try {
            val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return true
            val checkOpNoThrow = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java
            )
            val opPostNotification = AppOpsManager::class.java.getDeclaredField("OP_POST_NOTIFICATION").getInt(null)
            val mode = checkOpNoThrow.invoke(
                appOps, opPostNotification, context.applicationInfo.uid, context.packageName
            ) as Int
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: ReflectiveOperationException) {
            true
        } catch (_: RuntimeException) {
            true
        }
    }

    private fun triggerIntent(context: Context, token: String): Intent =
        Intent(context, AlarmReceiver::class.java)
            .setAction(AlarmCoordinator.ACTION_ALARM_TRIGGER)
            .setData(Uri.parse("alarmqa://trigger/$token"))

    @Suppress("DEPRECATION") // Non-channel Notification.Builder required on API 23–25.
    private fun postMissedNotifications(
        context: Context,
        notifications: NotificationManager,
        missed: List<AlarmEntry>
    ) {
        if (Build.VERSION.SDK_INT >= 26 &&
            notifications.getNotificationChannel(AlarmRingingService.CHANNEL_MISSED) == null
        ) {
            notifications.createNotificationChannel(
                NotificationChannel(
                    AlarmRingingService.CHANNEL_MISSED,
                    context.getString(R.string.channel_missed_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        val openPi = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        for (alarm in missed) {
            val timeText = String.format(java.util.Locale.getDefault(), "%02d:%02d", alarm.hour, alarm.minute)
            val body = if (alarm.label.isNotBlank()) {
                context.getString(R.string.alarm_missed_label, timeText, alarm.label)
            } else {
                context.getString(R.string.alarm_missed_body, timeText)
            }
            val builder = if (Build.VERSION.SDK_INT >= 26) {
                Notification.Builder(context, AlarmRingingService.CHANNEL_MISSED)
            } else {
                Notification.Builder(context).setPriority(Notification.PRIORITY_DEFAULT)
            }
            try {
                notifications.notify(
                    "missed-alarm-${alarm.id}",
                    MISSED_NOTIFICATION_BASE_ID,
                    builder
                        .setSmallIcon(R.drawable.ic_alarm)
                        .setContentTitle(context.getString(R.string.alarm_missed_title))
                        .setContentText(body)
                        .setCategory(Notification.CATEGORY_ALARM)
                        .setAutoCancel(true)
                        .setContentIntent(openPi)
                        .build()
                )
            } catch (_: SecurityException) {
                // Notifications revoked.
            }
        }
    }
}
