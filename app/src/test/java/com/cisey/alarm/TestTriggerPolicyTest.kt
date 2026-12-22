package com.cisey.alarm

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TestTriggerPolicyTest {
    @Test fun matchingPendingTokenAccepted() {
        assertTrue(TestTriggerPolicy.accepts("new", "new", "pending"))
    }

    @Test fun replacedAlarmRejected() {
        assertFalse(TestTriggerPolicy.accepts("new", "old", "pending"))
    }

    @Test fun cancelledAlarmRejected() {
        assertFalse(TestTriggerPolicy.accepts(null, "old", "cancelled"))
    }

    @Test fun consumedAlarmCannotFireTwice() {
        assertFalse(TestTriggerPolicy.accepts("old", "old", "fired"))
        assertFalse(TestTriggerPolicy.accepts(null, "old", "blocked"))
    }

    @Test fun missingOrEmptyIdentityRejected() {
        assertFalse(TestTriggerPolicy.accepts(null, null, "pending"))
        assertFalse(TestTriggerPolicy.accepts("", "", "pending"))
        assertFalse(TestTriggerPolicy.accepts("new", "new", null))
    }
}
