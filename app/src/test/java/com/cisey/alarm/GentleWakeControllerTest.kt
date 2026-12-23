package com.cisey.alarm

import org.junit.Assert.assertEquals
import org.junit.Test

class GentleWakeControllerTest {
    @Test fun disabledRampReturnsFullVolumeImmediately() {
        assertEquals(1.0f, GentleWakeController.volumeAt(0L, 30_000L, enabled = false), 0.0001f)
    }

    @Test fun zeroOrNegativeDurationReturnsFullVolume() {
        assertEquals(1.0f, GentleWakeController.volumeAt(0L, 0L, enabled = true), 0.0001f)
        assertEquals(1.0f, GentleWakeController.volumeAt(100L, -10L, enabled = true), 0.0001f)
    }

    @Test fun startOfRampUsesMinimumVolume() {
        assertEquals(
            GentleWakeController.MIN_VOLUME,
            GentleWakeController.volumeAt(0L, 30_000L, enabled = true),
            0.0001f
        )
    }

    @Test fun midpointOfRampInterpolatesLinearly() {
        val expected = GentleWakeController.MIN_VOLUME + (1.0f - GentleWakeController.MIN_VOLUME) * 0.5f
        assertEquals(expected, GentleWakeController.volumeAt(15_000L, 30_000L, enabled = true), 0.0001f)
    }

    @Test fun endOrPastRampClampsToFullVolume() {
        assertEquals(1.0f, GentleWakeController.volumeAt(30_000L, 30_000L, enabled = true), 0.0001f)
        assertEquals(1.0f, GentleWakeController.volumeAt(90_000L, 30_000L, enabled = true), 0.0001f)
    }

    @Test fun negativeElapsedClampsToMinimumVolume() {
        assertEquals(
            GentleWakeController.MIN_VOLUME,
            GentleWakeController.volumeAt(-5_000L, 30_000L, enabled = true),
            0.0001f
        )
    }
}
