package com.cisey.alarm

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * Invalidates a stale Stage 1 test alarm when exact-alarm access is re-granted
 * after the OS previously revoked it and deleted pending alarms.
 */
class ExactAlarmPermissionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Build.VERSION.SDK_INT < 31) return
        if (intent.action != AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED) return
        TestAlarm(context).onExactAlarmPermissionChanged()
    }
}
