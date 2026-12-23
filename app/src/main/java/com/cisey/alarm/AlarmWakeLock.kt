package com.cisey.alarm

import android.content.Context
import android.os.PowerManager

/** Process-wide partial WakeLock with an explicit safety timeout for alarm handoff and ringing. */
internal object AlarmWakeLock {
    const val MAX_RING_MILLIS = 10 * 60_000L
    private const val TIMEOUT_BUFFER_MILLIS = 15_000L
    private const val TAG = "com.cisey.alarm:ringing"

    @Volatile
    private var wakeLock: PowerManager.WakeLock? = null

    @Synchronized
    fun acquire(context: Context, timeoutMillis: Long = MAX_RING_MILLIS + TIMEOUT_BUFFER_MILLIS) {
        val existing = wakeLock
        if (existing != null && existing.isHeld) {
            existing.acquire(timeoutMillis)
            return
        }
        val power = context.applicationContext.getSystemService(PowerManager::class.java) ?: return
        val lock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, TAG).apply {
            setReferenceCounted(false)
        }
        lock.acquire(timeoutMillis)
        wakeLock = lock
    }

    @Synchronized
    fun release() {
        val lock = wakeLock ?: return
        if (lock.isHeld) {
            lock.release()
        }
        wakeLock = null
    }
}
