package com.cisey.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TestAlarmEngineTest {
    private class FakeAlarmStore(
        var record: AlarmRecord = AlarmRecord(null, 0L, 0L, TestAlarmEngine.STATE_IDLE)
    ) : AlarmStore {
        var commitCount = 0
        var savePendingResult = true

        override fun read(): AlarmRecord = record

        override fun savePending(token: String, plannedMillis: Long): Boolean {
            commitCount++
            if (!savePendingResult) return false
            record = AlarmRecord(token, plannedMillis, 0L, TestAlarmEngine.STATE_PENDING)
            return true
        }

        override fun clearTokenWithState(state: String): Boolean {
            commitCount++
            record = record.copy(token = null, state = state)
            return true
        }

        override fun consumeForFire(firedMillis: Long): Boolean {
            commitCount++
            record = record.copy(token = null, firedMillis = firedMillis, state = TestAlarmEngine.STATE_BLOCKED)
            return true
        }

        override fun markFired(): Boolean {
            commitCount++
            record = record.copy(state = TestAlarmEngine.STATE_FIRED)
            return true
        }
    }

    private class FakeAlarmPlatform : AlarmPlatform {
        var exactAllowedValue = true
        var notificationsAllowedValue = true
        var scheduleError: RuntimeException? = null
        var notifyError: SecurityException? = null
        val scheduled = mutableListOf<Pair<String, Long>>()
        val cancelledTokens = mutableListOf<String>()
        var notificationCancelCount = 0
        var channelEnsuredCount = 0
        val postedNotifications = mutableListOf<Pair<Long, Long>>()

        override fun exactAllowed(): Boolean = exactAllowedValue
        override fun notificationsAllowed(): Boolean = notificationsAllowedValue

        override fun scheduleExact(token: String, triggerAtMillis: Long) {
            scheduleError?.let { throw it }
            scheduled += token to triggerAtMillis
        }

        override fun cancelScheduled(token: String) {
            cancelledTokens += token
        }

        override fun cancelNotification() {
            notificationCancelCount++
        }

        override fun ensureChannel() {
            channelEnsuredCount++
        }

        override fun postNotification(plannedMillis: Long, firedMillis: Long) {
            notifyError?.let { throw it }
            postedNotifications += plannedMillis to firedMillis
        }
    }

    private fun createEngine(
        store: FakeAlarmStore,
        platform: FakeAlarmPlatform,
        now: () -> Long = { 1_000L },
        tokens: Iterator<String> = listOf("tok-1", "tok-2").iterator()
    ) = TestAlarmEngine(store, platform, now, { tokens.next() })

    @Test fun scheduleRejectedWhenExactPermissionMissing() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform().apply { exactAllowedValue = false }
        val engine = createEngine(store, platform)

        assertFalse(engine.schedule())
        assertEquals(0, store.commitCount)
        assertTrue(platform.scheduled.isEmpty())
    }

    @Test fun scheduleRejectedWhenNotificationPermissionMissing() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform().apply { notificationsAllowedValue = false }
        val engine = createEngine(store, platform)

        assertFalse(engine.schedule())
        assertEquals(0, store.commitCount)
        assertTrue(platform.scheduled.isEmpty())
    }

    @Test fun scheduleSuccessUsesSingleAtomicCommitAndSchedulesExactAlarm() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform()
        val engine = createEngine(store, platform, now = { 5_000L })

        assertTrue(engine.schedule())
        assertEquals(1, store.commitCount)
        assertEquals("tok-1", store.record.token)
        assertEquals(15_000L, store.record.plannedMillis)
        assertEquals(TestAlarmEngine.STATE_PENDING, store.record.state)
        assertEquals(listOf("tok-1" to 15_000L), platform.scheduled)
        assertEquals(1, platform.notificationCancelCount)
        assertTrue(platform.cancelledTokens.isEmpty())
    }

    @Test fun rescheduleCancelsPreviousTokenAndRejectsStaleDelivery() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform()
        var currentTime = 1_000L
        val engine = createEngine(store, platform, now = { currentTime })

        assertTrue(engine.schedule())
        currentTime = 4_000L
        assertTrue(engine.schedule())

        assertEquals(2, store.commitCount)
        assertEquals("tok-2", store.record.token)
        assertEquals(14_000L, store.record.plannedMillis)
        assertEquals(listOf("tok-1"), platform.cancelledTokens)

        engine.receive(TestAlarmEngine.ACTION, "tok-1")
        assertTrue(platform.postedNotifications.isEmpty())
        assertEquals(TestAlarmEngine.STATE_PENDING, store.record.state)
        assertEquals("tok-2", store.record.token)
    }

    @Test fun scheduleHandlesSecurityExceptionAndCleansUpToken() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform().apply { scheduleError = SecurityException("revoked") }
        val engine = createEngine(store, platform)

        assertFalse(engine.schedule())
        assertNull(store.record.token)
        assertEquals(TestAlarmEngine.STATE_ERROR, store.record.state)
        assertEquals(listOf("tok-1"), platform.cancelledTokens)
    }

    @Test fun scheduleHandlesIllegalStateExceptionAndCleansUpToken() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform().apply { scheduleError = IllegalStateException("limit") }
        val engine = createEngine(store, platform)

        assertFalse(engine.schedule())
        assertNull(store.record.token)
        assertEquals(TestAlarmEngine.STATE_ERROR, store.record.state)
        assertEquals(listOf("tok-1"), platform.cancelledTokens)
    }

    @Test fun scheduleCommitFailureAbortsWithoutScheduling() {
        val store = FakeAlarmStore().apply { savePendingResult = false }
        val platform = FakeAlarmPlatform()
        val engine = createEngine(store, platform)

        assertFalse(engine.schedule())
        assertEquals(1, store.commitCount)
        assertTrue(platform.scheduled.isEmpty())
        assertEquals(0, platform.notificationCancelCount)
    }

    @Test fun receiveMatchingTokenPostsNotificationAndMarksFired() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform()
        var currentTime = 2_000L
        val engine = createEngine(store, platform, now = { currentTime })

        assertTrue(engine.schedule())
        currentTime = 12_050L
        engine.receive(TestAlarmEngine.ACTION, "tok-1")

        assertNull(store.record.token)
        assertEquals(TestAlarmEngine.STATE_FIRED, store.record.state)
        assertEquals(12_050L, store.record.firedMillis)
        assertEquals(1, platform.channelEnsuredCount)
        assertEquals(listOf("tok-1"), platform.cancelledTokens)
        assertEquals(listOf(12_000L to 12_050L), platform.postedNotifications)
    }

    @Test fun receiveConsumesTokenPreventingDuplicateDelivery() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform()
        val engine = createEngine(store, platform)

        assertTrue(engine.schedule())
        engine.receive(TestAlarmEngine.ACTION, "tok-1")
        engine.receive(TestAlarmEngine.ACTION, "tok-1")

        assertEquals(1, platform.postedNotifications.size)
        assertEquals(TestAlarmEngine.STATE_FIRED, store.record.state)
    }

    @Test fun receiveWhenNotificationsDisabledMarksBlocked() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform()
        val engine = createEngine(store, platform, now = { 3_000L })

        assertTrue(engine.schedule())
        platform.notificationsAllowedValue = false
        engine.receive(TestAlarmEngine.ACTION, "tok-1")

        assertNull(store.record.token)
        assertEquals(TestAlarmEngine.STATE_BLOCKED, store.record.state)
        assertEquals(3_000L, store.record.firedMillis)
        assertTrue(platform.postedNotifications.isEmpty())
    }

    @Test fun receiveWhenNotifyThrowsSecurityExceptionMarksBlocked() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform().apply { notifyError = SecurityException("denied") }
        val engine = createEngine(store, platform, now = { 4_000L })

        assertTrue(engine.schedule())
        engine.receive(TestAlarmEngine.ACTION, "tok-1")

        assertNull(store.record.token)
        assertEquals(TestAlarmEngine.STATE_BLOCKED, store.record.state)
        assertEquals(4_000L, store.record.firedMillis)
    }

    @Test fun receiveRejectsWrongActionOrBlankToken() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform()
        val engine = createEngine(store, platform)

        assertTrue(engine.schedule())
        engine.receive("com.example.OTHER", "tok-1")
        engine.receive(null, "tok-1")
        engine.receive(TestAlarmEngine.ACTION, null)
        engine.receive(TestAlarmEngine.ACTION, "")
        engine.receive(TestAlarmEngine.ACTION, "   ")

        assertEquals("tok-1", store.record.token)
        assertEquals(TestAlarmEngine.STATE_PENDING, store.record.state)
        assertTrue(platform.postedNotifications.isEmpty())
    }

    @Test fun cancelIfPendingCancelsPendingAlarmAndNotification() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform()
        val engine = createEngine(store, platform)

        assertTrue(engine.schedule())
        assertTrue(engine.cancelIfPending())

        assertNull(store.record.token)
        assertEquals(TestAlarmEngine.STATE_CANCELLED, store.record.state)
        assertEquals(listOf("tok-1"), platform.cancelledTokens)
        assertEquals(2, platform.notificationCancelCount)
    }

    @Test fun cancelIfPendingDoesNotOverwriteFiredOrBlockedState() {
        val firedStore = FakeAlarmStore(
            AlarmRecord(null, 10_000L, 10_100L, TestAlarmEngine.STATE_FIRED)
        )
        val firedPlatform = FakeAlarmPlatform()
        assertFalse(createEngine(firedStore, firedPlatform).cancelIfPending())
        assertEquals(TestAlarmEngine.STATE_FIRED, firedStore.record.state)
        assertEquals(0, firedPlatform.notificationCancelCount)

        val blockedStore = FakeAlarmStore(
            AlarmRecord(null, 10_000L, 10_100L, TestAlarmEngine.STATE_BLOCKED)
        )
        val blockedPlatform = FakeAlarmPlatform()
        assertFalse(createEngine(blockedStore, blockedPlatform).cancelIfPending())
        assertEquals(TestAlarmEngine.STATE_BLOCKED, blockedStore.record.state)
        assertEquals(0, blockedPlatform.notificationCancelCount)
    }

    @Test fun invalidateIfPermissionLostMarksPendingAsLost() {
        val store = FakeAlarmStore()
        val platform = FakeAlarmPlatform()
        val engine = createEngine(store, platform)

        assertTrue(engine.schedule())
        platform.exactAllowedValue = true
        engine.invalidateIfPermissionLost()
        assertEquals(TestAlarmEngine.STATE_PENDING, store.record.state)

        platform.exactAllowedValue = false
        engine.invalidateIfPermissionLost()
        assertNull(store.record.token)
        assertEquals(TestAlarmEngine.STATE_LOST, store.record.state)
        assertEquals(listOf("tok-1"), platform.cancelledTokens)
    }

    @Test fun exactAlarmPermissionChangedMarksPendingAsLostOnly() {
        val pendingStore = FakeAlarmStore()
        val pendingPlatform = FakeAlarmPlatform()
        val pendingEngine = createEngine(pendingStore, pendingPlatform)
        assertTrue(pendingEngine.schedule())
        pendingEngine.onExactAlarmPermissionChanged()
        assertNull(pendingStore.record.token)
        assertEquals(TestAlarmEngine.STATE_LOST, pendingStore.record.state)
        assertEquals(listOf("tok-1"), pendingPlatform.cancelledTokens)

        val firedStore = FakeAlarmStore(
            AlarmRecord(null, 10_000L, 10_100L, TestAlarmEngine.STATE_FIRED)
        )
        val firedPlatform = FakeAlarmPlatform()
        createEngine(firedStore, firedPlatform).onExactAlarmPermissionChanged()
        assertEquals(TestAlarmEngine.STATE_FIRED, firedStore.record.state)
        assertEquals(0, firedStore.commitCount)
    }
}
