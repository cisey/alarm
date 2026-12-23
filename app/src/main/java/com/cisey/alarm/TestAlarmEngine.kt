package com.cisey.alarm

internal data class AlarmRecord(
    val token: String?,
    val plannedMillis: Long,
    val firedMillis: Long,
    val state: String
)

internal interface AlarmStore {
    fun read(): AlarmRecord
    fun savePending(token: String, plannedMillis: Long): Boolean
    fun clearTokenWithState(state: String): Boolean
    fun consumeForFire(firedMillis: Long): Boolean
    fun markFired(): Boolean
}

internal interface AlarmPlatform {
    fun exactAllowed(): Boolean
    fun notificationsAllowed(): Boolean
    fun scheduleExact(token: String, triggerAtMillis: Long)
    fun cancelScheduled(token: String)
    fun cancelNotification()
    fun ensureChannel()
    fun postNotification(plannedMillis: Long, firedMillis: Long)
}

/**
 * Pure Kotlin state machine for the single temporary Stage 1 QA alarm.
 * Kept free of Android framework types so all transitions are unit-testable on the JVM.
 */
internal class TestAlarmEngine(
    private val store: AlarmStore,
    private val platform: AlarmPlatform,
    private val nowMillis: () -> Long,
    private val nextToken: () -> String
) {
    fun schedule(): Boolean {
        if (!platform.exactAllowed() || !platform.notificationsAllowed()) return false
        val previous = store.read().token
        val token = nextToken()
        val whenMillis = nowMillis() + DELAY_MILLIS
        // Single atomic commit replaces any previous pending token before scheduling.
        if (!store.savePending(token, whenMillis)) return false
        previous?.let(platform::cancelScheduled)
        platform.cancelNotification()
        return try {
            platform.scheduleExact(token, whenMillis)
            true
        } catch (_: SecurityException) {
            cancel(STATE_ERROR)
            false
        } catch (_: IllegalStateException) {
            cancel(STATE_ERROR)
            false
        }
    }

    fun cancel(state: String = STATE_CANCELLED) {
        val previous = store.read().token
        store.clearTokenWithState(state)
        previous?.let(platform::cancelScheduled)
        platform.cancelNotification()
    }

    fun cancelIfPending(): Boolean {
        if (store.read().state != STATE_PENDING) return false
        cancel(STATE_CANCELLED)
        return true
    }

    fun invalidateIfPermissionLost() {
        if (store.read().state == STATE_PENDING && !platform.exactAllowed()) {
            cancel(STATE_LOST)
        }
    }

    fun onExactAlarmPermissionChanged() {
        if (store.read().state == STATE_PENDING) {
            cancel(STATE_LOST)
        }
    }

    fun receive(action: String?, token: String?) {
        if (action != ACTION || token.isNullOrBlank()) return
        val record = store.read()
        if (!TestTriggerPolicy.accepts(record.token, token, record.state)) return
        val fired = nowMillis()
        // Consume before posting notification to prevent duplicate delivery of the same token.
        if (!store.consumeForFire(fired)) return
        platform.cancelScheduled(token)
        platform.ensureChannel()
        if (!platform.notificationsAllowed()) return
        try {
            platform.postNotification(record.plannedMillis, fired)
            store.markFired()
        } catch (_: SecurityException) {
            // Permission changed between check and notification; state stays "blocked".
        }
    }

    companion object {
        const val ACTION = "com.cisey.alarm.qa.TEST_TRIGGER"
        const val DELAY_MILLIS = 10_000L
        const val STATE_IDLE = "idle"
        const val STATE_PENDING = "pending"
        const val STATE_CANCELLED = "cancelled"
        const val STATE_ERROR = "error"
        const val STATE_LOST = "lost"
        const val STATE_FIRED = "fired"
        const val STATE_BLOCKED = "blocked"
    }
}
