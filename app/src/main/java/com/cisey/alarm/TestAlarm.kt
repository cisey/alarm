package com.cisey.alarm

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.AppOpsManager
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
 * One temporary QA alarm used in Stage 2 to verify ringing service, Gentle Wake, vibration,
 * and lock-screen full-screen presentation before Stage 3 introduces SQLite persistence.
 */
class TestAlarm(private val context: Context) {
    private val manager = context.getSystemService(AlarmManager::class.java)
    private val notifications = context.getSystemService(NotificationManager::class.java)
    val prefs = context.getSharedPreferences("stage1_test", Context.MODE_PRIVATE)

    private val store = object : AlarmStore {
        override fun read() = AlarmRecord(
            token = prefs.getString("token", null),
            plannedMillis = prefs.getLong("planned", 0L),
            firedMillis = prefs.getLong("fired", 0L),
            state = prefs.getString("state", TestAlarmEngine.STATE_IDLE) ?: TestAlarmEngine.STATE_IDLE
        )

        @SuppressLint("ApplySharedPref")
        override fun savePending(token: String, plannedMillis: Long): Boolean =
            prefs.edit()
                .putString("token", token)
                .putLong("planned", plannedMillis)
                .putString("state", TestAlarmEngine.STATE_PENDING)
                .remove("fired")
                .commit()

        @SuppressLint("ApplySharedPref")
        override fun clearTokenWithState(state: String): Boolean =
            prefs.edit().remove("token").putString("state", state).commit()

        @SuppressLint("ApplySharedPref")
        override fun consumeForFire(firedMillis: Long): Boolean =
            prefs.edit()
                .remove("token")
                .putString("state", TestAlarmEngine.STATE_BLOCKED)
                .putLong("fired", firedMillis)
                .commit()

        @SuppressLint("ApplySharedPref")
        override fun markFired(): Boolean =
            prefs.edit().putString("state", TestAlarmEngine.STATE_FIRED).commit()
    }

    private val platform = object : AlarmPlatform {
        override fun exactAllowed(): Boolean = this@TestAlarm.exactAllowed()

        override fun notificationsAllowed(): Boolean = this@TestAlarm.notificationsAllowed()

        override fun scheduleExact(token: String, triggerAtMillis: Long) {
            val operation = PendingIntent.getBroadcast(
                context, 0, triggerIntent(token), PendingIntent.FLAG_IMMUTABLE
            )
            manager.setAlarmClock(
                AlarmManager.AlarmClockInfo(triggerAtMillis, showIntent()), operation
            )
        }

        override fun cancelScheduled(token: String) {
            PendingIntent.getBroadcast(
                context,
                0,
                triggerIntent(token),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE
            )?.let {
                manager.cancel(it)
                it.cancel()
            }
        }

        override fun cancelNotification() {
            AlarmRingingService.dismiss(context)
        }

        override fun ensureChannel() = Unit

        override fun postNotification(plannedMillis: Long, firedMillis: Long) {
            val started = AlarmRingingService.startRinging(
                context = context,
                alarmId = 0L,
                label = context.getString(R.string.notification_title),
                ringtoneUri = null,
                vibrate = isVibrateEnabled(),
                gentleWake = isGentleWakeEnabled()
            )
            if (!started) {
                throw SecurityException("Unable to start AlarmRingingService")
            }
        }
    }

    private val engine = TestAlarmEngine(
        store = store,
        platform = platform,
        nowMillis = System::currentTimeMillis,
        nextToken = { UUID.randomUUID().toString() }
    )

    fun exactAllowed() = Build.VERSION.SDK_INT < 31 || manager.canScheduleExactAlarms()

    fun fullScreenIntentAllowed() =
        Build.VERSION.SDK_INT < 34 || notifications.canUseFullScreenIntent()

    fun isGentleWakeEnabled(): Boolean = prefs.getBoolean("gentle_wake", true)
    fun setGentleWakeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("gentle_wake", enabled).apply()
    }

    fun isVibrateEnabled(): Boolean = prefs.getBoolean("vibrate", true)
    fun setVibrateEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("vibrate", enabled).apply()
    }

    fun notificationsAllowed(): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        if (Build.VERSION.SDK_INT >= 24) {
            if (!notifications.areNotificationsEnabled()) return false
        } else if (!areNotificationsEnabledApi23()) {
            return false
        }
        return Build.VERSION.SDK_INT < 26 ||
            notifications.getNotificationChannel(AlarmRingingService.CHANNEL_RINGING)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    // Executed only on Android 6.0 (API 23), where NotificationManager.areNotificationsEnabled()
    // does not exist and non-SDK interface restrictions do not apply.
    @SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun areNotificationsEnabledApi23(): Boolean {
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

    private fun triggerIntent(token: String) = Intent(context, TestAlarmReceiver::class.java)
        .setAction(TestAlarmEngine.ACTION)
        .setData(Uri.parse("alarmqa://test/$token"))

    private fun showIntent() = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    fun schedule(): Boolean = engine.schedule()

    fun cancelIfPending(): Boolean = engine.cancelIfPending()

    fun invalidateIfPermissionLost() = engine.invalidateIfPermissionLost()

    fun onExactAlarmPermissionChanged() = engine.onExactAlarmPermissionChanged()

    fun receive(intent: Intent) = engine.receive(intent.action, intent.data?.lastPathSegment)

    companion object {
        fun format(time: Long): String = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(time))
    }
}
