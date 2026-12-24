package com.cisey.alarm

import java.util.TimeZone

internal data class SchedulerState(
    val scheduledToken: String? = null,
    val scheduledDueUtc: Long = 0L,
    val ringingAlarmId: Long = 0L
)

internal interface SchedulerStateStore {
    fun read(): SchedulerState
    fun save(state: SchedulerState): Boolean
}

internal interface SchedulerGateway {
    fun exactAllowed(): Boolean
    fun setAlarmClock(token: String, triggerAtUtc: Long, alarmId: Long)
    fun cancelAlarmClock(token: String)
    fun startRinging(alarm: AlarmEntry): Boolean
    fun stopRinging()
    fun notifyMissedAlarms(missed: List<AlarmEntry>)
}

internal enum class ReconcileReason {
    USER_EDIT,
    BOOT,
    TIME_CHANGED,
    PERMISSION_CHANGED,
    APP_OPEN
}

/**
 * Pure Kotlin single-next-alarm scheduler and state coordinator.
 * Keeps only the single earliest upcoming alarm registered in AlarmManager (avoiding Android's
 * 500-alarm UID limit) while persisting all alarms in SQLite.
 */
internal class AlarmCoordinator(
    private val repository: AlarmRepository,
    private val stateStore: SchedulerStateStore,
    private val gateway: SchedulerGateway,
    private val nowMillis: () -> Long,
    private val timeZoneProvider: () -> TimeZone = TimeZone::getDefault,
    private val nextToken: () -> String,
    private val lock: Any = Any()
) {
    fun listAlarms(): List<AlarmEntry> = synchronized(lock) {
        repository.listAll()
    }

    fun getAlarm(id: Long): AlarmEntry? = synchronized(lock) {
        repository.getById(id)
    }

    fun nextScheduledAlarm(): AlarmEntry? = synchronized(lock) {
        val alarms = repository.listAll().filter { it.enabled && it.effectiveDueUtc() > 0L }
        alarms.minByOrNull { it.effectiveDueUtc() }
    }

    fun saveAndSchedule(draft: AlarmEntry): AlarmEntry = synchronized(lock) {
        val now = nowMillis()
        val tz = timeZoneProvider()
        val next = if (draft.enabled) {
            AlarmTimeCalculator.computeNextTriggerMillis(draft.hour, draft.minute, draft.daysMask, now, tz)
        } else {
            0L
        }
        val prepared = draft.copy(
            snoozeUntilUtc = 0L,
            nextTriggerUtc = next,
            snoozeMinutes = draft.snoozeMinutes.coerceIn(
                AlarmEntry.MIN_SNOOZE_MINUTES,
                AlarmEntry.MAX_SNOOZE_MINUTES
            )
        )
        val savedId = repository.save(prepared)
        if (stateStore.read().ringingAlarmId == savedId) {
            dismissRinging()
        }
        reconcile(ReconcileReason.USER_EDIT)
        prepared.copy(id = savedId)
    }

    fun setEnabled(id: Long, enabled: Boolean): Boolean = synchronized(lock) {
        val existing = repository.getById(id) ?: return false
        val now = nowMillis()
        val tz = timeZoneProvider()
        val updated = if (enabled) {
            existing.copy(
                enabled = true,
                snoozeUntilUtc = 0L,
                nextTriggerUtc = AlarmTimeCalculator.computeNextTriggerMillis(
                    existing.hour, existing.minute, existing.daysMask, now, tz
                )
            )
        } else {
            existing.copy(enabled = false, nextTriggerUtc = 0L, snoozeUntilUtc = 0L)
        }
        repository.save(updated)
        if (!enabled && stateStore.read().ringingAlarmId == id) {
            dismissRinging()
        }
        reconcile(ReconcileReason.USER_EDIT)
        true
    }

    fun delete(id: Long): Boolean = synchronized(lock) {
        val deleted = repository.delete(id)
        if (deleted && stateStore.read().ringingAlarmId == id) {
            dismissRinging()
        }
        if (deleted) {
            reconcile(ReconcileReason.USER_EDIT)
        }
        deleted
    }

    fun onAlarmTriggered(action: String?, receivedToken: String?): Boolean = synchronized(lock) {
        if (action != ACTION_ALARM_TRIGGER) return false
        val currentState = stateStore.read()
        val expectedState = if (currentState.scheduledToken != null) "pending" else null
        if (!TestTriggerPolicy.accepts(currentState.scheduledToken, receivedToken, expectedState)) {
            return false
        }
        // Consume the token synchronously before firing to prevent duplicate delivery.
        if (!stateStore.save(currentState.copy(scheduledToken = null, scheduledDueUtc = 0L))) {
            return false
        }
        if (receivedToken != null) {
            gateway.cancelAlarmClock(receivedToken)
        }

        val now = nowMillis()
        val tz = timeZoneProvider()
        val all = repository.listAll()
        val dueAlarms = all.filter {
            it.enabled && it.effectiveDueUtc() in 1L..(now + TRIGGER_TOLERANCE_MILLIS)
        }.sortedBy { it.effectiveDueUtc() }

        if (dueAlarms.isEmpty()) {
            scheduleNextAlarm()
            return false
        }

        val updated = dueAlarms.map { alarm ->
            if (DaysOfWeek.isRepeating(alarm.daysMask)) {
                val base = maxOf(now, alarm.effectiveDueUtc())
                alarm.copy(
                    snoozeUntilUtc = 0L,
                    nextTriggerUtc = AlarmTimeCalculator.computeNextTriggerMillis(
                        alarm.hour, alarm.minute, alarm.daysMask, base, tz
                    )
                )
            } else {
                alarm.copy(enabled = false, nextTriggerUtc = 0L, snoozeUntilUtc = 0L)
            }
        }
        repository.replaceAll(updated)

        val mergedLabel = dueAlarms.mapNotNull { it.label.takeIf(String::isNotBlank) }
            .distinct()
            .joinToString(" • ")
        val primary = dueAlarms.first().copy(label = mergedLabel)
        stateStore.save(
            stateStore.read().copy(
                scheduledToken = null,
                scheduledDueUtc = 0L,
                ringingAlarmId = primary.id
            )
        )
        val started = gateway.startRinging(primary)
        if (!started) {
            gateway.notifyMissedAlarms(dueAlarms)
            stateStore.save(stateStore.read().copy(ringingAlarmId = 0L))
        }
        scheduleNextAlarm()
        true
    }

    fun snoozeRinging(
        alarmIdOverride: Long = 0L,
        snoozeMinutesOverride: Int? = null,
        notifyStopService: Boolean = true
    ): Boolean = synchronized(lock) {
        val state = stateStore.read()
        val targetId = if (alarmIdOverride > 0L) alarmIdOverride else state.ringingAlarmId
        val alarm = repository.getById(targetId)
        if (alarm == null) {
            dismissRinging(notifyStopService = notifyStopService)
            return false
        }
        val now = nowMillis()
        val minutes = snoozeMinutesOverride ?: alarm.snoozeMinutes
        val snoozeUntil = AlarmTimeCalculator.computeSnoozeTriggerMillis(now, minutes)
        val tz = timeZoneProvider()
        val nextRegular = if (DaysOfWeek.isRepeating(alarm.daysMask) && alarm.nextTriggerUtc <= now) {
            AlarmTimeCalculator.computeNextTriggerMillis(alarm.hour, alarm.minute, alarm.daysMask, now, tz)
        } else {
            alarm.nextTriggerUtc
        }
        repository.save(
            alarm.copy(
                enabled = true,
                snoozeUntilUtc = snoozeUntil,
                nextTriggerUtc = nextRegular
            )
        )
        stateStore.save(state.copy(ringingAlarmId = 0L))
        if (notifyStopService) {
            gateway.stopRinging()
        }
        scheduleNextAlarm()
        true
    }

    fun dismissRinging(notifyStopService: Boolean = true) = synchronized(lock) {
        val state = stateStore.read()
        if (state.ringingAlarmId != 0L) {
            stateStore.save(state.copy(ringingAlarmId = 0L))
        }
        if (notifyStopService) {
            gateway.stopRinging()
        }
    }

    fun reconcile(reason: ReconcileReason) = synchronized(lock) {
        val now = nowMillis()
        val tz = timeZoneProvider()
        val all = repository.listAll()
        val updates = mutableListOf<AlarmEntry>()
        val missed = mutableListOf<AlarmEntry>()

        for (alarm in all) {
            if (!alarm.enabled) continue
            val due = alarm.effectiveDueUtc()
            when (reason) {
                ReconcileReason.BOOT -> {
                    when {
                        due <= 0L -> updates += alarm.copy(
                            snoozeUntilUtc = 0L,
                            nextTriggerUtc = AlarmTimeCalculator.computeNextTriggerMillis(
                                alarm.hour, alarm.minute, alarm.daysMask, now, tz
                            )
                        )
                        due < now - STALE_GRACE_MILLIS -> {
                            missed += alarm
                            updates += if (DaysOfWeek.isRepeating(alarm.daysMask)) {
                                alarm.copy(
                                    snoozeUntilUtc = 0L,
                                    nextTriggerUtc = AlarmTimeCalculator.computeNextTriggerMillis(
                                        alarm.hour, alarm.minute, alarm.daysMask, now, tz
                                    )
                                )
                            } else {
                                alarm.copy(enabled = false, nextTriggerUtc = 0L, snoozeUntilUtc = 0L)
                            }
                        }
                        due <= now + TRIGGER_TOLERANCE_MILLIS -> {
                            // Android 15+ forbids launching mediaPlayback FGS from BOOT_COMPLETED;
                            // reschedule 1s ahead via AlarmManager so exact-alarm exemption applies.
                            val deferred = now + 1_000L
                            updates += if (alarm.snoozeUntilUtc > 0L) {
                                alarm.copy(snoozeUntilUtc = deferred)
                            } else {
                                alarm.copy(nextTriggerUtc = deferred)
                            }
                        }
                    }
                }
                ReconcileReason.TIME_CHANGED -> {
                    if (alarm.snoozeUntilUtc > now) {
                        val nextRegular = if (DaysOfWeek.isRepeating(alarm.daysMask)) {
                            AlarmTimeCalculator.computeNextTriggerMillis(
                                alarm.hour, alarm.minute, alarm.daysMask, now, tz
                            )
                        } else {
                            0L
                        }
                        updates += alarm.copy(nextTriggerUtc = nextRegular)
                    } else {
                        updates += alarm.copy(
                            snoozeUntilUtc = 0L,
                            nextTriggerUtc = AlarmTimeCalculator.computeNextTriggerMillis(
                                alarm.hour, alarm.minute, alarm.daysMask, now, tz
                            )
                        )
                    }
                }
                ReconcileReason.USER_EDIT,
                ReconcileReason.PERMISSION_CHANGED,
                ReconcileReason.APP_OPEN -> {
                    if (due <= 0L) {
                        updates += alarm.copy(
                            snoozeUntilUtc = 0L,
                            nextTriggerUtc = AlarmTimeCalculator.computeNextTriggerMillis(
                                alarm.hour, alarm.minute, alarm.daysMask, now, tz
                            )
                        )
                    } else if (due < now - STALE_GRACE_MILLIS) {
                        missed += alarm
                        updates += if (DaysOfWeek.isRepeating(alarm.daysMask)) {
                            alarm.copy(
                                snoozeUntilUtc = 0L,
                                nextTriggerUtc = AlarmTimeCalculator.computeNextTriggerMillis(
                                    alarm.hour, alarm.minute, alarm.daysMask, now, tz
                                )
                            )
                        } else {
                            alarm.copy(enabled = false, nextTriggerUtc = 0L, snoozeUntilUtc = 0L)
                        }
                    }
                }
            }
        }

        if (updates.isNotEmpty()) {
            repository.replaceAll(updates)
        }
        if (missed.isNotEmpty()) {
            gateway.notifyMissedAlarms(missed)
        }
        scheduleNextAlarm()
    }

    private fun scheduleNextAlarm() {
        val currentState = stateStore.read()
        val previousToken = currentState.scheduledToken
        val next = nextScheduledAlarm()
        if (next == null || !gateway.exactAllowed()) {
            if (previousToken != null) {
                stateStore.save(currentState.copy(scheduledToken = null, scheduledDueUtc = 0L))
                gateway.cancelAlarmClock(previousToken)
            }
            return
        }

        val dueUtc = next.effectiveDueUtc()
        val newToken = nextToken()
        if (!stateStore.save(currentState.copy(scheduledToken = newToken, scheduledDueUtc = dueUtc))) {
            return
        }
        if (previousToken != null) {
            gateway.cancelAlarmClock(previousToken)
        }
        try {
            gateway.setAlarmClock(newToken, dueUtc, next.id)
        } catch (_: SecurityException) {
            stateStore.save(stateStore.read().copy(scheduledToken = null, scheduledDueUtc = 0L))
        } catch (_: IllegalStateException) {
            stateStore.save(stateStore.read().copy(scheduledToken = null, scheduledDueUtc = 0L))
        }
    }

    companion object {
        const val ACTION_ALARM_TRIGGER = "com.cisey.alarm.action.ALARM_TRIGGER"
        const val TRIGGER_TOLERANCE_MILLIS = 1_000L
        const val STALE_GRACE_MILLIS = 2 * 60_000L
    }
}
