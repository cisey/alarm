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

        override fun listAll(): List<AlarmEntry> =
            items.values.sortedWith(compareBy({ it.hour }, { it.minute }, { it.id }))

        override fun getById(id: Long): AlarmEntry? = items[id]

        override fun save(entry: AlarmEntry): Long {
            val id = if (entry.id > 0L) entry.id else nextId++
            items[id] = entry.copy(id = id)
            return id
        }

        override fun delete(id: Long): Boolean = items.remove(id) != null

        override fun replaceAll(entries: List<AlarmEntry>) {
            for (entry in entries) {
                if (entry.id in items) items[entry.id] = entry
            }
        }
    }

    private class FakeStateStore(var state: SchedulerState = SchedulerState()) : SchedulerStateStore {
        override fun read(): SchedulerState = state
        override fun save(state: SchedulerState): Boolean {
            this.state = state
            return true
        }
    }

    private class FakeGateway : SchedulerGateway {
        var exact = true
        var startRingingResult = true
        val scheduled = mutableListOf<Triple<String, Long, Long>>()
        val cancelled = mutableListOf<String>()
        val started = mutableListOf<AlarmEntry>()
        var stopCount = 0
        val missed = mutableListOf<AlarmEntry>()

        override fun exactAllowed(): Boolean = exact
        override fun setAlarmClock(token: String, triggerAtUtc: Long, alarmId: Long) {
            scheduled += Triple(token, triggerAtUtc, alarmId)
        }
        override fun cancelAlarmClock(token: String) {
            cancelled += token
        }
        override fun startRinging(alarm: AlarmEntry): Boolean {
            if (!startRingingResult) return false
            started += alarm
            return true
        }
        override fun stopRinging() {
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
            nextToken = { "tok-${++counter}" }
        )
    }

    @Test fun saveAndScheduleRegistersOnlySingleEarliestAlarm() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val late = h.coordinator.saveAndSchedule(AlarmEntry(hour = 9, minute = 0))
        val early = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 30))

        assertEquals(2, h.coordinator.listAlarms().size)
        assertEquals(early.id, h.coordinator.nextScheduledAlarm()?.id)
        assertEquals(early.id, h.gateway.scheduled.last().third)
        assertEquals(late.nextTriggerUtc, h.repo.getById(late.id)?.nextTriggerUtc)
        assertEquals(listOf("tok-1"), h.gateway.cancelled)
    }

    @Test fun disablingOnlyAlarmCancelsOsSchedule() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        assertTrue(h.coordinator.setEnabled(alarm.id, false))

        assertNull(h.stateStore.state.scheduledToken)
        assertEquals(listOf("tok-1"), h.gateway.cancelled)
        assertFalse(h.repo.getById(alarm.id)!!.enabled)
    }

    @Test fun deletingAlarmReschedulesNextRemainingAlarm() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val first = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        val second = h.coordinator.saveAndSchedule(AlarmEntry(hour = 8, minute = 0))
        assertTrue(h.coordinator.delete(first.id))

        assertEquals(second.id, h.gateway.scheduled.last().third)
        assertNull(h.repo.getById(first.id))
    }

    @Test fun triggerRejectsWrongAction() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertFalse(h.coordinator.onAlarmTriggered("wrong", "tok-1"))
        assertTrue(h.gateway.started.isEmpty())
    }

    @Test fun triggerRejectsStaleToken() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        h.coordinator.saveAndSchedule(AlarmEntry(hour = 6, minute = 30))
        h.now = time(2026, Calendar.MAY, 11, 6, 30)

        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        assertTrue(h.gateway.started.isEmpty())
    }

    @Test fun triggerRejectsBlankToken() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, ""))
        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, null))
    }

    @Test fun triggerConsumesTokenPreventingDuplicateDelivery() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        assertFalse(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        assertEquals(1, h.gateway.started.size)
    }

    @Test fun oneShotAutoDisablesOnFireAndTracksRingingAlarmId() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0, daysMask = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        val saved = h.repo.getById(alarm.id)!!
        assertFalse(saved.enabled)
        assertEquals(0L, saved.nextTriggerUtc)
        assertEquals(alarm.id, h.stateStore.state.ringingAlarmId)
    }

    @Test fun repeatingAlarmAdvancesToNextOccurrenceOnFire() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0)) // Monday
        val alarm = h.coordinator.saveAndSchedule(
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
        val a1 = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0, label = "A"))
        val a2 = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0, label = "B"))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        assertFalse(h.repo.getById(a1.id)!!.enabled)
        assertFalse(h.repo.getById(a2.id)!!.enabled)
        assertEquals(1, h.gateway.started.size)
    }

    @Test fun snoozeReEnablesOneShotAndSchedulesSnoozeDueTime() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0, snoozeMinutes = 10))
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
        val alarm = h.coordinator.saveAndSchedule(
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
        h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1")

        h.coordinator.dismissRinging()
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
        assertEquals(1, h.gateway.stopCount)
    }

    @Test fun deletingRingingAlarmStopsRinging() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1")

        assertTrue(h.coordinator.delete(alarm.id))
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
        assertEquals(1, h.gateway.stopCount)
    }

    @Test fun disablingRingingAlarmStopsRinging() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0, daysMask = DaysOfWeek.ALL_DAYS))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1")

        assertTrue(h.coordinator.setEnabled(alarm.id, false))
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
        assertEquals(1, h.gateway.stopCount)
    }

    @Test fun bootReportsOverdueAlarmsAsMissedAndAdvancesRepeating() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val oneShot = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        val repeating = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 30, daysMask = DaysOfWeek.ALL_DAYS))
        // Simulate phone booted back up at 09:00
        h.now = time(2026, Calendar.MAY, 11, 9, 0)
        h.coordinator.reconcile(ReconcileReason.BOOT)

        assertEquals(2, h.gateway.missed.size)
        assertFalse(h.repo.getById(oneShot.id)!!.enabled)
        assertEquals(time(2026, Calendar.MAY, 12, 7, 30), h.repo.getById(repeating.id)!!.nextTriggerUtc)
    }

    @Test fun bootDefersRecentlyDueAlarmToExactAlarmExemptionWindow() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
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
        val alarm = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        h.gateway.startRingingResult = false

        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, "tok-1"))
        assertEquals(listOf(alarm.id), h.gateway.missed.map { it.id })
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
    }

    @Test fun timeChangedRecomputesRegularAlarmsWhilePreservingActiveSnooze() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val snoozed = h.coordinator.saveAndSchedule(AlarmEntry(hour = 6, minute = 10, snoozeMinutes = 10))
        val regular = h.coordinator.saveAndSchedule(AlarmEntry(hour = 8, minute = 0, daysMask = DaysOfWeek.ALL_DAYS))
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
        val alarm = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0))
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
        h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0, label = "A"))
        h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0, label = ""))
        h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0, label = "A"))
        h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0, label = "B"))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)

        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        assertEquals("A • B", h.gateway.started.single().label)
    }

    @Test fun savingEditedRingingAlarmStopsActiveRingingBeforeRescheduling() {
        val h = Harness(time(2026, Calendar.MAY, 11, 6, 0))
        val alarm = h.coordinator.saveAndSchedule(AlarmEntry(hour = 7, minute = 0, label = "Sabah"))
        h.now = time(2026, Calendar.MAY, 11, 7, 0)
        assertTrue(h.coordinator.onAlarmTriggered(AlarmCoordinator.ACTION_ALARM_TRIGGER, h.stateStore.state.scheduledToken))
        assertEquals(alarm.id, h.stateStore.state.ringingAlarmId)

        val edited = h.coordinator.saveAndSchedule(
            alarm.copy(hour = 8, minute = 30, enabled = true, label = "Güncel")
        )
        assertEquals(0L, h.stateStore.state.ringingAlarmId)
        assertEquals(1, h.gateway.stopCount)
        assertEquals(time(2026, Calendar.MAY, 11, 8, 30), edited.nextTriggerUtc)
        assertEquals(alarm.id, h.gateway.scheduled.last().third)
    }
}
