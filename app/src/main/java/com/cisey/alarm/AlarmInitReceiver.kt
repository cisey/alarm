package com.cisey.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Reconciles persistent SQLite alarms across reboot (including Direct Boot), app update,
 * wall-clock/timezone changes, and exact-alarm permission changes.
 */
class AlarmInitReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reason = when (intent.action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_BOOT_COMPLETED -> ReconcileReason.BOOT
            Intent.ACTION_MY_PACKAGE_REPLACED -> ReconcileReason.APP_REPLACED
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED -> ReconcileReason.TIME_CHANGED
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                if (Build.VERSION.SDK_INT < 31) return
                ReconcileReason.PERMISSION_CHANGED
            }
            else -> return
        }
        AlarmSystem.coordinator(context).reconcile(reason)
    }
}
