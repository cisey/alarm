package com.cisey.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Non-exported Direct Boot-aware receiver invoked exclusively by AlarmManager PendingIntents. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmCoordinator.ACTION_ALARM_TRIGGER) return
        AlarmWakeLock.acquire(context)
        val triggered = AlarmSystem.coordinator(context)
            .onAlarmTriggered(intent.action, intent.data?.lastPathSegment)
        if (!triggered) {
            AlarmWakeLock.release()
        }
    }
}
