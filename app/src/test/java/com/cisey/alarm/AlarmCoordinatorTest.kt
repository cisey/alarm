package com.cisey.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AlarmCoordinatorTest {
    private val utc = TimeZone.getTimeZone("UTC")

    private class InMemoryAlarmRepository : AlarmRepository {
        private var nextId = 1L
        private val items = linkedMapOf<Long, AlarmEntry>()
        var failSave = false
        var failBatch = false

        override fun listAll(): List<AlarmEntry> =
            items.values.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id }))

        override fun getById(id: Long): AlarmEntry? = items[id]

        override fun save(entry: AlarmEntry): Long {
            if (failSave || (entry.id > 0L && entry.id !in items)) return -1L
            val id = if (entry.id > 0L) entry.id else nextId++
            items[id] = entry.copy(id = id)
            return id
        }

        override fun delete(id: Long): Boolean = items.remove(id) != null

        override fun replaceAll(entries: List<AlarmEntry>): Boolean {
            if (entries.isEmpty()) return true
            if (failBatch || entries.any { it.id !in items }) return false
            for (entry in entries) items[entry.id] = entry
            return true
        }
    }

    private class FakeStateStore(var state: SchedulerState = SchedulerState()) : SchedulerStateStore {
        var failWhen: (SchedulerState) -> Boolean = { false }
        override fun read(): SchedulerState = state
        override fun save(state: SchedulerState): Boolean {
            if (failWhen(state)) return false
            this.state = state
            return true
        }
    }

    private class FakeGateway : SchedulerGateway {
        var exact = true
        var startRingingResult = true
        var failSet = false
        val active = mutableMapOf<String, Long>()
        val memberCounts = mutableListOf<Int>()
        val sessionTokens = mutableListOf<String>()
        var liveToken: String? = null
        val scheduled = mutableListOf<Triple<String, Long, Long>>()
        val cancelled = mutableListOf<String>()
        val started = mutableListOf<AlarmEntry>()
        var stopCount = 0
        val missed = mutableListOf<AlarmEntry>()

        override fun exactAllowed(): Boolean = exact
        override fun setAlarmClock(token: String, triggerAtUtc: Long, alarmId: Long) {
            if (failSet) throw IllegalStateException("AlarmManager refused")
            scheduled += Triple(token, triggerAtUtc, alarmId)
            active[token] = triggerAtUtc
        }
        override fun cancelAlarmClock(token: String) {
            cancelled += token
            active.remove(token)
        }
        override fun startRinging(alarm: AlarmEntry, sessionToken: String, memberCount: Int): Boolean {
            if (!startRingingResult) return false
            started += alarm
            memberCounts += memberCount
            sessionTokens += sessionToken
            liveToken = sessionToken
            return true
        }
        override fun ownsRingingSession(token: String): Boolean = token == liveToken

        override fun stopRinging() {
            liveToken = null
            stopCount++
        }
        override fun notifyMissedAlarms(missed: List<AlarmEntry>) {
            this.missed += missed
        }
    }

    private fun time(year: Int, month0: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long =
        Calendar.getInstance(utc).apply {
            clear()
            set(year, month0, day, hour, minute, second)
        }.timeInMillis

    private class Harness(var now: Long) {
        var elapsedOffset = 0L
        var boot = 1
        val repo = InMemoryAlarmRepository()
        val stateStore = FakeStateStore()
        val gateway = FakeGateway()
        private var counter = 0
        val coordinator = AlarmCoordinator(
            repository = repo,
            stateStore = stateStore,
            gateway = gateway,
            nowMillis = { now },
            timeZoneProvider = { TimeZone.getTimeZone("UTC") },
            nextToken = { "tok-${++counter}" },
            elapsedMillis = { now + elapsedOffset },
            bootCount = { boot }
        )
        fun saveAlarm(entry: AlarmEntry): AlarmEntry = requireNotNull(coordinator.saveAndSchedule(entry).alarm)
    }

    @Test fun saveAndScheduleRegistersOnlySingleEarliestAlarm() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val late = h.saveAlarm(AlarmEntry(hour = 9, minute = 0))
        val early = h.saveAlarm(AlarmEntry(hour = 7, minute = 30))

        assertEquals(2, h.coordinator.listAlarms().size)
        assertEquals(early.id, h.coordinator.nextScheduledAlarm()?.id)
        assertEquals(early.id, h.gateway.scheduled.last().third)
        assertEquals(late.nextTriggerUtc, h.repo.getById(late.id)?.nextTriggerUtc)
        assertEquals(listOf("tok-1"), h.gateway.cancelled)
    }

    @Test fun disablingOnlyAlarmCancelsOsSchedule() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        assertTrue(h.coordinator.setEnabled(alarm.id, false))

        assertNull(h.stateStore.state.scheduledToken)
        assertEquals(listOf("tok-1"), h.gateway.cancelled)
        assertFalse(h.repo.getById(alarm.id)!!.enabled)
    }

    @Test fun deletingAlarmReschedulesNextRemainingAlarm() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val first = h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        val second = h.saveAlarm(AlarmEntry(hour = 8, minute = 0))
        assertTrue(h.coordinator.delete(first.id))

        assertEquals(second.id, h.gateway.scheduled.last().third)
        assertNull(h.repo.getById(first.id))
    }

    @Test fun triggerRejectsWrongAction() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertFalse(h.coordinator.onAlarmTriggered("wrong", "tok-1"))
        assertTrue(h.gateway.started.isEmpty())
    }

    @Test fun triggerRejectsStaleToken() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        h.saveAlarm(AlarmEntry(hour = 6, minute = 30))
        h.now = time(2026, Calendar.MAY, 11, 6, 30)

        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        assertTrue(h.gateway.started.isEmpty())
    }

    @Test fun triggerRejectsBlankToken() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, ""))
        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, null))
    }

    @Test fun triggerConsumesTokenPreventingDuplicateDelivery() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        assertEquals(1, h.gateway.started.size)
    }

    @Test fun oneShotAutoDisablesOnFireAndTracksRingingAlarmId() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, daysMask = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        val saved = h.repo.getById(alarm.id)!!
        assertFalse(saved.enabled)
        assertEquals(0L, saved.nextTriggerUtc)
        assertEquals(alarm.id, h.stateStore.state.ringingAlarmId)
    }

    @Test fun repeatingAlarmAdvancesToNextOccurrenceOnFire() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0)) // Monday
        val alarm = h.saveAlarm(
            AlarmEntry(hour = 7, minute = 0, daysMask = DaysOfWeek.MON or DaysOfWeek.WED)
        )
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        val saved = h.repo.getById(alarm.id)!!
        assertTrue(saved.enabled)
        assertEquals(time(2026, Calendar.MAY, 13, 7, 0), saved.nextTriggerUtc)
        assertEquals(alarm.id, h.gateway.scheduled.last().third)
    }

    @Test fun simultaneousDueAlarmsAllTransitionTogether() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val a1 = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, label = "A"))
        val a2 = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, label = "B"))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        assertFalse(h.repo.getById(a1.id)!!.enabled)
        assertFalse(h.repo.getById(a2.id)!!.enabled)
        assertEquals(1, h.gateway.started.size)
    }

    @Test fun snoozeReEnablesOneShotAndSchedulesSnoozeDueTime() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, snoozeMinutes = 10))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1")

        assertTrue(h.coordinator.snoozeRinging())
        val snoozed = h.repo.getById(alarm.id)!!
        assertTrue(snoozed.enabled)
        assertEquals(time(2026, Calendar.MAY, 11, 7, 10), snoozed.snoozeUntilUtc)
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
        assertEquals(1, h.gateway.stopCount)
        assertEquals(time(2026, Calendar.MAY, 11, 7, 10), h.gateway.scheduled.last().second)
    }

    @Test fun snoozePreservesFutureRegularTriggerOnRepeatingAlarm() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(
            AlarmEntry(hour = 7, minute = 0, daysMask = DaysOfWeek.ALL_DAYS, snoozeMinutes = 5)
        )
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1")

        assertTrue(h.coordinator.snoozeRinging())
        val saved = h.repo.getById(alarm.id)!!
        assertEquals(time(2026, Calendar.MAY, 11, 7, 5), saved.snoozeUntilUtc)
        assertEquals(time(2026, Calendar.MAY, 12, 7, 0), saved.nextTriggerUtc)
    }

    @Test fun dismissClearsRingingIdAndStopsService() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1")

        h.coordinator.dismissRinging()
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
        assertEquals(1, h.gateway.stopCount)
    }

    @Test fun deletingRingingAlarmStopsRinging() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1")

        assertTrue(h.coordinator.delete(alarm.id))
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
        assertEquals(1, h.gateway.stopCount)
    }

    @Test fun disablingRingingAlarmStopsRinging() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, daysMask = DaysOfWeek.ALL_DAYS))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1")

        assertTrue(h.coordinator.setEnabled(alarm.id, false))
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
        assertEquals(1, h.gateway.stopCount)
    }

    @Test fun bootReportsOverdueAlarmsAsMissedAndAdvancesRepeating() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val oneShot = h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        val repeating = h.saveAlarm(AlarmEntry(hour = 7, minute = 30, daysMask = DaysOfWeek.ALL_DAYS))
        // Simulate phone booted back up at 09:00
        h.now = time(2026, Calendar.MAY, 11, 9, 0)
        h.coordinator.reconcile(ReconcileReason.BOOT)

        assertEquals(2, h.gateway.missed.size)
        assertFalse(h.repo.getById(oneShot.id)!!.enabled)
        assertEquals(time(2026, Calendar.MAY, 12, 7, 30), h.repo.getById(repeating.id)!!.nextTriggerUtc)
    }

    @Test fun bootDefersRecentlyDueAlarmToExactAlarmExemptionWindow() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        // Boot finishes 30 seconds past alarm time (inside 2-minute grace window)
        h.now = time(2026, Calendar.MAY, 11, 7, 0, 30)
        h.coordinator.reconcile(ReconcileReason.BOOT)

        assertTrue(h.gateway.missed.isEmpty())
        assertTrue(h.gateway.started.isEmpty())
        assertEquals(h.now + 1_000L, h.repo.getById(alarm.id)!!.nextTriggerUtc)
        assertEquals(h.now + 1_000L, h.gateway.scheduled.last().second)
    }

    @Test fun triggerFallsBackToMissedNotificationIfServiceStartFails() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.gateway.startRingingResult = false

        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        assertEquals(listOf(alarm.id), h.gateway.missed.map { it.id })
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
    }

    @Test fun timeChangedRecomputesRegularAlarmsWhilePreservingActiveSnooze() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val snoozed = h.saveAlarm(AlarmEntry(hour = 6, minute = 10, snoozeMinutes = 10))
        val regular = h.saveAlarm(AlarmEntry(hour = 8, minute = 0, daysMask = DaysOfWeek.ALL_DAYS))
        h.now = time(2026, Calendar.MAY, 11, 6, 10)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken)
        h.coordinator.snoozeRinging()

        h.now = time(2026, Calendar.MAY, 11, 6, 12)
        h.coordinator.reconcile(ReconcileReason.TIME_CHANGED)

        assertEquals(time(2026, Calendar.MAY, 11, 6, 20), h.repo.getById(snoozed.id)!!.snoozeUntilUtc)
        assertEquals(time(2026, Calendar.MAY, 11, 8, 0), h.repo.getById(regular.id)!!.nextTriggerUtc)
    }

    @Test fun permissionRevocationCancelsOsTokenWithoutDeletingPersistentAlarms() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        h.gateway.exact = false
        h.coordinator.reconcile(ReconcileReason.PERMISSION_CHANGED)

        assertNull(h.stateStore.state.scheduledToken)
        assertNotNull(h.repo.getById(alarm.id))
        assertTrue(h.repo.getById(alarm.id)!!.enabled)

        h.gateway.exact = true
        h.coordinator.reconcile(ReconcileReason.PERMISSION_CHANGED)
        assertNotNull(h.stateStore.state.scheduledToken)
        assertEquals(alarm.id, h.gateway.scheduled.last().third)
    }

    @Test fun simultaneousDueAlarmsMergeDistinctNonBlankLabels() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0, label = "A"))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0, label = ""))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0, label = "A"))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0, label = "B"))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        assertEquals("A • B", h.gateway.started.single().label)
    }

    @Test fun savingEditedRingingAlarmStopsActiveRingingBeforeRescheduling() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, label = "Sabah"))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        assertEquals(alarm.id, h.stateStore.state.ringingAlarmId)

        val edited = h.saveAlarm(
            alarm.copy(hour = 8, minute = 30, enabled = true, label = "Güncel")
        )
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
        assertEquals(1, h.gateway.stopCount)
        assertEquals(time(2026, Calendar.MAY, 11, 8, 30), edited.nextTriggerUtc)
        assertEquals(alarm.id, h.gateway.scheduled.last().third)
    }

    @Test fun simultaneousSilentAndAudibleKeepEveryIdAndSnoozeDurationInBothOrders() {
        for (silentFirst in listOf(true, false)) {
            val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
            val silent = AlarmEntry(hour = 7, minute = 0, ringtoneUri = AlarmEntry.SILENT_URI, vibrate = true, snoozeMinutes = 5)
            val audible = AlarmEntry(hour = 7, minute = 0, ringtoneUri = "content://test/tone", vibrate = false,
                gentleWake = false, snoozeMinutes = 15)
            val entries = (if (silentFirst) listOf(silent, audible) else listOf(audible, silent)).map(h::saveAlarm)
            h.now = time(2026, Calendar.MAY, 11, 7, 0)
            assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
            val ring = h.gateway.started.single()
            assertEquals("content://test/tone", ring.ringtoneUri)
            assertTrue(ring.vibrate)
            assertFalse(ring.gentleWake)
            assertEquals(entries.map { it.id }.toSet(), h.stateStore.state.activeIds().toSet())
            assertEquals(listOf(2), h.gateway.memberCounts)
            assertTrue(h.coordinator.snoozeRinging(h.stateStore.state.ringingSessionToken))
            for (entry in entries) {
                assertEquals(h.now + entry.snoozeMinutes * 60_000L, h.repo.getById(entry.id)!!.snoozeUntilUtc)
                assertTrue(h.repo.getById(entry.id)!!.enabled)
            }
        }
    }

    @Test fun laterAlarmDuringRingingKeepsEarlierMemberAndStaleActionsCannotSilenceNewSession() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val first = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, daysMask = DaysOfWeek.ALL_DAYS, gentleWake = false))
        val second = h.saveAlarm(AlarmEntry(hour = 7, minute = 1, ringtoneUri = AlarmEntry.SILENT_URI, snoozeMinutes = 5))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        val stale = h.stateStore.state.ringingSessionToken!!
        h.now = time(2026, Calendar.MAY, 11, 7, 1)
        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        val current = h.stateStore.state.ringingSessionToken!!
        assertFalse(stale == current)
        assertEquals(setOf(first.id, second.id), h.stateStore.state.activeIds().toSet())
        assertFalse(h.coordinator.snoozeRinging(stale))
        assertFalse(h.coordinator.dismissRinging(stale))
        assertEquals(0, h.gateway.stopCount)
        assertTrue(h.coordinator.snoozeRinging(current))
        assertFalse(h.coordinator.snoozeRinging(current))
        assertEquals(1, h.gateway.stopCount)
        assertEquals(time(2026, Calendar.MAY, 12, 7, 0), h.repo.getById(first.id)!!.nextTriggerUtc)
    }

    @Test fun laterSaveDoesNotReplaceHealthyEarliestAndFailedEarlierPlanKeepsOldToken() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val first = h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        val original = h.stateStore.state.scheduledToken!!
        h.gateway.failSet = true
        val later = h.coordinator.saveAndSchedule(AlarmEntry(hour = 8, minute = 0))
        assertEquals(ScheduleOutcome.ARMED, later.schedule)
        assertEquals(1, h.gateway.scheduled.size)
        val earlier = h.coordinator.saveAndSchedule(AlarmEntry(hour = 6, minute = 30))
        assertNotNull(earlier.alarm)
        assertEquals(ScheduleOutcome.FAILED, earlier.schedule)
        assertEquals(ScheduleOutcome.FAILED, h.coordinator.scheduleStatus())
        assertEquals(setOf(original), h.gateway.active.keys)
        assertEquals(first.nextTriggerUtc, h.gateway.active[original])
        h.gateway.failSet = false
        assertEquals(ScheduleOutcome.ARMED, h.coordinator.reconcile(ReconcileReason.APP_OPEN))
        assertEquals(1, h.gateway.active.size)
        assertEquals(earlier.alarm!!.id, h.gateway.scheduled.last().third)
    }

    @Test fun failedForcedRefreshIsNotReportedAsArmedEvenWhenOldDueMatches() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        h.gateway.failSet = true
        assertEquals(ScheduleOutcome.FAILED, h.coordinator.reconcile(ReconcileReason.PERMISSION_CHANGED))
        assertEquals(ScheduleOutcome.FAILED, h.coordinator.scheduleStatus())
        assertEquals(1, h.gateway.active.size)
    }

    @Test fun promotionCommitFailureLeavesBothTokensAndConsumesOnlyOneDelivery() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        val old = h.stateStore.state.scheduledToken!!
        h.stateStore.failWhen = { it.scheduledToken != old && it.scheduledToken != null && it.pendingToken == null }
        val saved = h.coordinator.saveAndSchedule(AlarmEntry(hour = 6, minute = 30))
        assertEquals(ScheduleOutcome.FAILED, saved.schedule)
        val staged = h.stateStore.state.pendingToken!!
        assertEquals(setOf(old, staged), h.gateway.active.keys)
        h.stateStore.failWhen = { false }
        h.now = time(2026, Calendar.MAY, 11, 6, 30)
        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, staged))
        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, old))
        assertEquals(1, h.gateway.started.size)
    }

    @Test fun databaseFailureIsNotSavedAndBatchFailureDoesNotSilenceRinging() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.repo.failSave = true
        val result = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        assertNull(result.alarm)
        assertEquals(ScheduleOutcome.STORAGE_ERROR, result.schedule)
        assertTrue(h.gateway.scheduled.isEmpty())
        h.repo.failSave = false
        assertNull(h.coordinator.saveAndSchedule(AlarmEntry(id = 999, hour = 7, minute = 0)).alarm)
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        h.repo.failBatch = true
        assertFalse(h.coordinator.snoozeRinging(h.stateStore.state.ringingSessionToken))
        assertEquals(alarm.id, h.stateStore.state.ringingAlarmId)
        assertEquals(0, h.gateway.stopCount)
    }

    @Test fun failedSnoozeOsPlanKeepsAlarmRingingAndRollsBackSnooze() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        h.gateway.failSet = true
        assertFalse(h.coordinator.snoozeRinging(h.stateStore.state.ringingSessionToken))
        assertEquals(alarm.id, h.stateStore.state.ringingAlarmId)
        assertFalse(h.repo.getById(alarm.id)!!.enabled)
        assertEquals(0L, h.repo.getById(alarm.id)!!.snoozeUntilUtc)
        assertEquals(0, h.gateway.stopCount)
    }

    @Test fun snoozeFollowsElapsedTimeAcrossForwardAndBackwardClockJumps() {
        for (jump in listOf(60 * 60_000L, -60 * 60_000L)) {
            val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
            val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, snoozeMinutes = 10))
            h.now = time(2026, Calendar.MAY, 11, 7, 0)
            h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken)
            assertTrue(h.coordinator.snoozeRinging())
            h.now += 2 * 60_000L + jump
            h.elapsedOffset = -jump
            h.coordinator.reconcile(ReconcileReason.TIME_CHANGED)
            assertEquals(h.now + 8 * 60_000L, h.repo.getById(alarm.id)!!.snoozeUntilUtc)
        }
    }

    @Test fun rebootUsesPersistedUtcAndExpiredSnoozeDoesNotBecomeTomorrowOneShot() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, snoozeMinutes = 10))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken)
        assertTrue(h.coordinator.snoozeRinging())
        val until = h.repo.getById(alarm.id)!!.snoozeUntilUtc
        h.boot++
        h.elapsedOffset -= 9_000_000L
        h.now += 2 * 60_000L
        h.coordinator.reconcile(ReconcileReason.BOOT)
        assertEquals(until, h.repo.getById(alarm.id)!!.snoozeUntilUtc)
        assertEquals(h.now + h.elapsedOffset + 8 * 60_000L, h.repo.getById(alarm.id)!!.snoozeElapsedDeadline)
        h.now = until + 3 * 60_000L
        h.coordinator.reconcile(ReconcileReason.TIME_CHANGED)
        assertFalse(h.repo.getById(alarm.id)!!.enabled)
        assertEquals(0L, h.repo.getById(alarm.id)!!.snoozeUntilUtc)
        assertEquals(listOf(alarm.id), h.gateway.missed.map { it.id })
    }

    @Test fun staleWallClockDeliveryBeforeTimeChangeBroadcastDoesNotRingSnoozeEarly() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, snoozeMinutes = 10))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken)
        assertTrue(h.coordinator.snoozeRinging())
        val token = h.stateStore.state.scheduledToken
        h.now += 60 * 60_000L
        h.elapsedOffset = -58 * 60_000L
        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, token))
        assertEquals(1, h.gateway.started.size)
        assertEquals(h.now + 8 * 60_000L, h.repo.getById(alarm.id)!!.snoozeUntilUtc)
        assertEquals(h.now + 8 * 60_000L, h.gateway.scheduled.last().second)
    }

    @Test fun combinedTitleIsBoundedWithoutDroppingMemberIds() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val ids = (1..12).map { n -> h.saveAlarm(AlarmEntry(hour = 7, minute = 0, label = "$n".repeat(60))).id }
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        assertTrue(h.gateway.started.single().label.length <= 180)
        assertEquals(ids.toSet(), h.stateStore.state.activeIds().toSet())
    }

    @Test fun stalePersistedSessionAfterProcessDeathIsNotMergedIntoNewAlarm() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val first = h.saveAlarm(AlarmEntry(hour = 7, minute = 0, label = "Old"))
        val second = h.saveAlarm(AlarmEntry(hour = 7, minute = 1, label = "New"))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken)
        assertEquals(listOf(first.id), h.stateStore.state.activeIds())
        // State prefs survive process death; the live service handoff does not.
        h.gateway.liveToken = null
        h.now = time(2026, Calendar.MAY, 11, 7, 1)
        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        assertEquals(listOf(second.id), h.stateStore.state.activeIds())
        assertEquals("New", h.gateway.started.last().label)
    }
}
