package com.cisey.alarm

import java.util.TimeZone

internal data class SchedulerState(
    val scheduledToken: String? = null,
    val scheduledDueUtc: Long = 0L,
    val pendingToken: String? = null,
    val pendingDueUtc: Long = 0L,
    val planFailed: Boolean = false,
    val ringingAlarmId: Long = 0L,
    val ringingAlarmIds: List<Long> = emptyList(),
    val ringingSessionToken: String? = null
) {
    fun activeIds(): List<Long> = ringingAlarmIds.ifEmpty { listOf(ringingAlarmId).filter { it > 0L } }
    fun withoutRing() = copy(ringingAlarmId = 0L, ringingAlarmIds = emptyList(), ringingSessionToken = null)
    fun withoutPlans() = copy(scheduledToken = null, scheduledDueUtc = 0L, pendingToken = null, pendingDueUtc = 0L, planFailed = false)
}

internal interface SchedulerStateStore {
    fun read(): SchedulerState
    fun save(state: SchedulerState): Boolean
}

internal interface SchedulerGateway {
    fun exactAllowed(): Boolean
    fun setAlarmClock(token: String, triggerAtUtc: Long, alarmId: Long)
    fun cancelAlarmClock(token: String)
    fun startRinging(alarm: AlarmEntry, sessionToken: String, memberCount: Int): Boolean
    fun ownsRingingSession(token: String): Boolean
    fun stopRinging()
    fun notifyMissedAlarms(missed: List<AlarmEntry>)
}

internal enum class ScheduleOutcome { ARMED, EMPTY, PERMISSION_REQUIRED, FAILED, STORAGE_ERROR }
internal data class AlarmSaveResult(val alarm: AlarmEntry?, val schedule: ScheduleOutcome)

internal enum class ReconcileReason {
    USER_EDIT, BOOT, TIME_CHANGED, PERMISSION_CHANGED, APP_OPEN, APP_REPLACED
}

/**
 * One earliest OS alarm, all definitions in SQLite. During replacement two unique
 * PendingIntents may briefly coexist; both tokens are durable until commit. The
 * receiver consumes both atomically before acting, so an older token cannot ring twice.
 */
internal class AlarmCoordinator(
    private val repository: AlarmRepository,
    private val stateStore: SchedulerStateStore,
    private val gateway: SchedulerGateway,
    private val nowMillis: () -> Long,
    private val timeZoneProvider: () -> TimeZone = TimeZone::getDefault,
    private val nextToken: () -> String,
    private val lock: Any = Any(),
    private val elapsedMillis: () -> Long = nowMillis,
    private val bootCount: () -> Int = { -1 }
) {
    fun listAlarms(): List<AlarmEntry> = synchronized(lock) { repository.listAll() }
    fun getAlarm(id: Long): AlarmEntry? = synchronized(lock) { repository.getById(id) }
    fun nextScheduledAlarm(): AlarmEntry? = synchronized(lock) {
        repository.listAll().filter { it.enabled && it.effectiveDueUtc() > 0L }
            .minByOrNull { it.effectiveDueUtc() }
    }

    /** A saved definition is not proof that AlarmManager accepted the plan. */
    fun scheduleStatus(): ScheduleOutcome = synchronized(lock) {
        val next = nextScheduledAlarm() ?: return ScheduleOutcome.EMPTY
        if (!gateway.exactAllowed()) return ScheduleOutcome.PERMISSION_REQUIRED
        val state = stateStore.read()
        if (!state.planFailed && state.pendingToken == null && state.scheduledToken != null &&
            state.scheduledDueUtc == next.effectiveDueUtc()) ScheduleOutcome.ARMED else ScheduleOutcome.FAILED
    }

    fun saveAndSchedule(draft: AlarmEntry): AlarmSaveResult = synchronized(lock) {
        val now = nowMillis()
        val prepared = draft.copy(
            snoozeUntilUtc = 0L, snoozeElapsedDeadline = 0L, snoozeBootCount = -1,
            nextTriggerUtc = if (draft.enabled) nextRegular(draft, now) else 0L,
            snoozeMinutes = draft.snoozeMinutes.coerceIn(AlarmEntry.MIN_SNOOZE_MINUTES, AlarmEntry.MAX_SNOOZE_MINUTES)
        )
        val savedId = repository.save(prepared)
        if (savedId <= 0L) return AlarmSaveResult(null, ScheduleOutcome.STORAGE_ERROR)
        removeRingingMember(savedId)
        AlarmSaveResult(prepared.copy(id = savedId), reconcile(ReconcileReason.USER_EDIT))
    }

    fun setEnabled(id: Long, enabled: Boolean): Boolean = synchronized(lock) {
        val existing = repository.getById(id) ?: return false
        val updated = existing.clearSnooze().copy(
            enabled = enabled,
            nextTriggerUtc = if (enabled) nextRegular(existing, nowMillis()) else 0L
        )
        if (repository.save(updated) != id) return false
        if (!enabled) removeRingingMember(id)
        reconcile(ReconcileReason.USER_EDIT)
        true
    }

    fun delete(id: Long): Boolean = synchronized(lock) {
        if (!repository.delete(id)) return false
        removeRingingMember(id)
        reconcile(ReconcileReason.USER_EDIT)
        true
    }

    private fun AlarmEntry.clearSnooze() = copy(snoozeUntilUtc = 0L, snoozeElapsedDeadline = 0L, snoozeBootCount = -1)
    private fun nextRegular(alarm: AlarmEntry, now: Long) = AlarmTimeCalculator.computeNextTriggerMillis(
        alarm.hour, alarm.minute, alarm.daysMask, now, timeZoneProvider()
    )

    /** Token unique to a ringing session, NOT an alarm definition id. */
    fun isRingingSession(token: String?): Boolean = synchronized(lock) {
        val state = stateStore.read()
        token != null && token == state.ringingSessionToken && state.activeIds().isNotEmpty() && gateway.ownsRingingSession(token)
    }

    fun onAlarmTriggered(action: String?, receivedToken: String?): Boolean = synchronized(lock) {
        if (action != ACTION_ALARM_TRIGGER || receivedToken.isNullOrBlank()) return false
        val state = stateStore.read()
        if (receivedToken != state.scheduledToken && receivedToken != state.pendingToken) return false
        if (!stateStore.save(state.withoutPlans())) return false
        cancelPlans(state)

        val now = nowMillis()
        val all = repository.listAll()
        // TIME_CHANGED and an old AlarmManager delivery can arrive in either order.
        // Rebase same-boot snoozes before deciding that a delivery is actually due.
        val elapsed = elapsedMillis()
        val boot = bootCount()
        val aligned = all.map { alarm ->
            if (alarm.enabled && alarm.snoozeUntilUtc > 0L && alarm.snoozeElapsedDeadline > 0L &&
                alarm.snoozeBootCount == boot) {
                alarm.copy(snoozeUntilUtc = (now + alarm.snoozeElapsedDeadline - elapsed).coerceAtLeast(1L))
            } else alarm
        }
        val changed = aligned.zip(all).filter { (a, b) -> a != b }.map { it.first }
        if (!repository.replaceAll(changed)) {
            stateStore.save(stateStore.read().copy(planFailed = true))
            scheduleNextAlarm(minTriggerUtc = now + 60_000L)
            return false
        }
        val due = aligned.filter {
            it.enabled && it.effectiveDueUtc() in 1L..(now + TRIGGER_TOLERANCE_MILLIS)
        }.sortedWith(compareBy({ it.effectiveDueUtc() }, { it.id }))
        if (due.isEmpty()) {
            scheduleNextAlarm()
            return false
        }
        // Do not silently lose definitions if the transaction cannot commit.
        val updated = due.map { alarm ->
            if (DaysOfWeek.isRepeating(alarm.daysMask)) {
                alarm.clearSnooze().copy(nextTriggerUtc = nextRegular(alarm, maxOf(now, alarm.effectiveDueUtc())))
            } else {
                alarm.clearSnooze().copy(enabled = false, nextTriggerUtc = 0L)
            }
        }
        if (!repository.replaceAll(updated)) {
            gateway.notifyMissedAlarms(due)
            scheduleNextAlarm(minTriggerUtc = now + 60_000L)
            return false
        }
        // Persistent ids alone are not evidence that the old service survived
        // a process death or package update. Merge only a live/pending handoff.
        val live = state.ringingSessionToken?.let(gateway::ownsRingingSession) == true
        val previousMembers = if (live) state.activeIds().mapNotNull(repository::getById) else emptyList()
        val members = (previousMembers + due).distinctBy { it.id }
        val started = startSession(members, receivedToken)
        scheduleNextAlarm()
        started
    }

    private fun startSession(members: List<AlarmEntry>, token: String): Boolean {
        if (members.isEmpty()) return false
        // Audible alarm always wins over silent regardless of insertion order.
        val audible = members.filter { it.ringtoneUri != AlarmEntry.SILENT_URI }
        val primary = (audible.ifEmpty { members }).first()
        val labels = members.asSequence().mapNotNull { it.label.takeIf(String::isNotBlank) }.distinct().take(5).toList()
        val joined = labels.take(4).joinToString(" • ")
        // Keep the Intent/notification bounded; every member's full label is in SQLite.
        val combinedLabel = if (joined.length > MAX_RING_LABEL || labels.size > 4)
            joined.take(MAX_RING_LABEL - 1) + "…" else joined
        val combined = primary.copy(
            label = combinedLabel,
            vibrate = members.any { it.vibrate },
            gentleWake = audible.isNotEmpty() && audible.all { it.gentleWake }
        )
        val state = stateStore.read()
        if (!stateStore.save(state.copy(ringingAlarmId = primary.id, ringingAlarmIds = members.map { it.id }, ringingSessionToken = token))) {
            gateway.notifyMissedAlarms(members)
            return false
        }
        val started = gateway.startRinging(combined, token, members.size)
        if (!started) {
            gateway.notifyMissedAlarms(members)
            stateStore.save(stateStore.read().withoutRing())
            gateway.stopRinging()
        }
        return started
    }

    private fun removeRingingMember(id: Long) {
        val state = stateStore.read()
        if (id !in state.activeIds()) return
        if (state.ringingSessionToken?.let(gateway::ownsRingingSession) != true) {
            stateStore.save(state.withoutRing())
            return
        }
        val remaining = state.activeIds().filterNot { it == id }.mapNotNull(repository::getById)
        if (remaining.isEmpty()) dismissRinging() else startSession(remaining, nextToken())
    }

    /** All session members snooze by their own configured duration; stale actions do nothing. */
    fun snoozeRinging(sessionToken: String? = null, notifyStopService: Boolean = true): Boolean = synchronized(lock) {
        val state = stateStore.read()
        if (sessionToken != null && sessionToken != state.ringingSessionToken) return false
        val members = state.activeIds().mapNotNull(repository::getById)
        if (members.isEmpty() || state.ringingSessionToken == null || !gateway.ownsRingingSession(state.ringingSessionToken)) return false
        val now = nowMillis()
        val elapsed = elapsedMillis()
        val boot = bootCount()
        val updated = members.map { alarm ->
            val until = AlarmTimeCalculator.computeSnoozeTriggerMillis(now, alarm.snoozeMinutes)
            val regular = if (DaysOfWeek.isRepeating(alarm.daysMask) && alarm.nextTriggerUtc <= now)
                nextRegular(alarm, now) else alarm.nextTriggerUtc
            alarm.copy(
                enabled = true, snoozeUntilUtc = until, nextTriggerUtc = regular,
                snoozeElapsedDeadline = elapsed + (until - now), snoozeBootCount = boot
            )
        }
        if (!repository.replaceAll(updated)) return false
        // Snooze must not silence the alarm if the OS plan could not be established.
        if (scheduleNextAlarm() != ScheduleOutcome.ARMED) {
            repository.replaceAll(members)
            scheduleNextAlarm()
            return false
        }
        if (!stateStore.save(stateStore.read().withoutRing())) return false
        if (notifyStopService) gateway.stopRinging()
        true
    }

    fun dismissRinging(sessionToken: String? = null, notifyStopService: Boolean = true): Boolean = synchronized(lock) {
        val state = stateStore.read()
        if (sessionToken != null && (sessionToken != state.ringingSessionToken || !gateway.ownsRingingSession(sessionToken))) return false
        if (state.activeIds().isEmpty() || !stateStore.save(state.withoutRing())) return false
        if (notifyStopService) gateway.stopRinging()
        true
    }

    fun reconcile(reason: ReconcileReason): ScheduleOutcome = synchronized(lock) {
        val now = nowMillis()
        val elapsed = elapsedMillis()
        val boot = bootCount()
        val updates = mutableListOf<AlarmEntry>()
        val missed = mutableListOf<AlarmEntry>()

        for (alarm in repository.listAll().filter { it.enabled }) {
            var updated = alarm
            if (alarm.snoozeUntilUtc > 0L) {
                val sameBoot = alarm.snoozeElapsedDeadline > 0L && alarm.snoozeBootCount == boot &&
                    (reason != ReconcileReason.BOOT || boot >= 0)
                // Reboot uses the persisted UTC deadline; a same-boot wall clock jump does not extend snooze.
                val effective = if (sameBoot) now + alarm.snoozeElapsedDeadline - elapsed else alarm.snoozeUntilUtc
                updated = alarm.copy(
                    snoozeUntilUtc = effective.coerceAtLeast(1L),
                    // After reboot, anchor the remaining UTC duration to the new
                    // monotonic clock so subsequent same-boot jumps still preserve it.
                    snoozeElapsedDeadline = if (sameBoot) alarm.snoozeElapsedDeadline else
                        if (effective > now) elapsed + (effective - now) else 0L,
                    snoozeBootCount = boot
                )
                if (reason == ReconcileReason.TIME_CHANGED && DaysOfWeek.isRepeating(alarm.daysMask)) {
                    updated = updated.copy(nextTriggerUtc = nextRegular(alarm, now))
                }
                if (effective < now - STALE_GRACE_MILLIS) {
                    missed += alarm
                    updated = missedUpdate(alarm, now)
                } else if (effective <= now && reason in setOf(ReconcileReason.BOOT, ReconcileReason.TIME_CHANGED, ReconcileReason.APP_REPLACED)) {
                    updated = updated.copy(snoozeUntilUtc = now + 1_000L,
                        snoozeElapsedDeadline = elapsed + 1_000L)
                }
            } else {
                val due = alarm.effectiveDueUtc()
                updated = when {
                    reason == ReconcileReason.TIME_CHANGED || due <= 0L ->
                        alarm.clearSnooze().copy(nextTriggerUtc = nextRegular(alarm, now))
                    due < now - STALE_GRACE_MILLIS -> {
                        missed += alarm
                        missedUpdate(alarm, now)
                    }
                    reason == ReconcileReason.BOOT && due <= now + TRIGGER_TOLERANCE_MILLIS ->
                        alarm.copy(nextTriggerUtc = now + 1_000L)
                    else -> alarm
                }
            }
            if (updated != alarm) updates += updated
        }
        if (!repository.replaceAll(updates)) {
            stateStore.save(stateStore.read().copy(planFailed = true))
            return ScheduleOutcome.STORAGE_ERROR
        }
        if (missed.isNotEmpty()) gateway.notifyMissedAlarms(missed)
        if (reason == ReconcileReason.BOOT) {
            val state = stateStore.read()
            if (!stateStore.save(state.withoutRing())) return ScheduleOutcome.FAILED
        }
        scheduleNextAlarm(force = reason in setOf(
            ReconcileReason.BOOT, ReconcileReason.TIME_CHANGED, ReconcileReason.PERMISSION_CHANGED, ReconcileReason.APP_REPLACED
        ))
    }

    private fun missedUpdate(alarm: AlarmEntry, now: Long): AlarmEntry =
        if (DaysOfWeek.isRepeating(alarm.daysMask)) alarm.clearSnooze().copy(nextTriggerUtc = nextRegular(alarm, now))
        else alarm.clearSnooze().copy(enabled = false, nextTriggerUtc = 0L)

    private fun cancelPlans(state: SchedulerState) {
        listOfNotNull(state.scheduledToken, state.pendingToken).distinct().forEach(gateway::cancelAlarmClock)
    }

    private fun scheduleNextAlarm(force: Boolean = false, minTriggerUtc: Long = 0L): ScheduleOutcome {
        val previous = stateStore.read()
        val next = nextScheduledAlarm()
        val allowed = gateway.exactAllowed()
        if (next == null || !allowed) {
            if (!stateStore.save(previous.withoutPlans())) return ScheduleOutcome.FAILED
            cancelPlans(previous)
            return if (next == null) ScheduleOutcome.EMPTY else ScheduleOutcome.PERMISSION_REQUIRED
        }
        val due = maxOf(next.effectiveDueUtc(), minTriggerUtc)
        if (!force && !previous.planFailed && previous.pendingToken == null && previous.scheduledToken != null && previous.scheduledDueUtc == due) {
            return ScheduleOutcome.ARMED
        }

        // Write-ahead token; old plan remains valid until the OS call AND promotion commit succeed.
        val token = previous.pendingToken ?: nextToken()
        val staged = previous.copy(pendingToken = token, pendingDueUtc = due)
        if (!stateStore.save(staged)) {
            stateStore.save(previous.copy(planFailed = true))
            return ScheduleOutcome.FAILED
        }
        try {
            gateway.setAlarmClock(token, due, next.id)
        } catch (_: SecurityException) {
            restoreFailedPlan(previous, token)
            return ScheduleOutcome.FAILED
        } catch (_: IllegalStateException) {
            restoreFailedPlan(previous, token)
            return ScheduleOutcome.FAILED
        } catch (_: IllegalArgumentException) {
            restoreFailedPlan(previous, token)
            return ScheduleOutcome.FAILED
        }
        if (!stateStore.save(staged.copy(scheduledToken = token, scheduledDueUtc = due, pendingToken = null, pendingDueUtc = 0L, planFailed = false))) {
            // Either token may survive process death; never cancel the old one on a failed commit.
            return ScheduleOutcome.FAILED
        }
        previous.scheduledToken?.takeIf { it != token }?.let(gateway::cancelAlarmClock)
        return ScheduleOutcome.ARMED
    }

    private fun restoreFailedPlan(previous: SchedulerState, attemptedToken: String) {
        if (stateStore.save(previous.copy(planFailed = true)) && attemptedToken != previous.pendingToken) gateway.cancelAlarmClock(attemptedToken)
    }

    companion object {
        const val ACTION_ALARM_TRIGGER = "com.cisey.alarm.action.ALARM_TRIGGER"
        const val TRIGGER_TOLERANCE_MILLIS = 1_000L
        const val STALE_GRACE_MILLIS = 2 * 60_000L
        private const val MAX_RING_LABEL = 180
    }
}
