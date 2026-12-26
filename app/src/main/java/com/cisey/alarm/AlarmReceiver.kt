package com.cisey.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Non-exported Direct Boot-aware receiver invoked exclusively by AlarmManager PendingIntents. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != AlarmCoordinator.ACTION_ALARM_TRIGGER) return
        // Android holds the receiver's dispatch wake lock; the foreground service
        // acquires its own handoff lock. A rejected/stale broadcast must not release
        // another active alarm session's lock.
        AlarmSystem.coordinator(context).onAlarmTriggered(intent.action, intent.data?.lastPathSegment)
    }
}
