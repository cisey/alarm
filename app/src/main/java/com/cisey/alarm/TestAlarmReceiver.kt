package com.cisey.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class TestAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TestAlarm(context).receive(intent)
    }
}
