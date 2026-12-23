package com.cisey.alarm

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class AlarmTimeCalculatorTest {
    private val utc = TimeZone.getTimeZone("UTC")

    private fun millis(tz: TimeZone, year: Int, month0: Int, day: Int, hour: Int, minute: Int, second: Int = 0): Long =
        Calendar.getInstance(tz).apply {
            clear()
            set(year, month0, day, hour, minute, second)
        }.timeInMillis

    @Test fun oneShotLaterTodaySchedulesToday() {
        val now = millis(utc, 2026, Calendar.MAY, 11, 7, 15) // Monday
        val trigger = AlarmTimeCalculator.computeNextTriggerMillis(8, 30, 0, now, utc)
        assertEquals(millis(utc, 2026, Calendar.MAY, 11, 8, 30), trigger)
    }

    @Test fun oneShotAtExactCurrentMinuteRollsToTomorrow() {
        val now = millis(utc, 2026, Calendar.MAY, 11, 8, 30)
        val trigger = AlarmTimeCalculator.computeNextTriggerMillis(8, 30, 0, now, utc)
        assertEquals(millis(utc, 2026, Calendar.MAY, 12, 8, 30), trigger)
    }

    @Test fun oneShotPastTimeRollsToTomorrow() {
        val now = millis(utc, 2026, Calendar.MAY, 11, 9, 0)
        val trigger = AlarmTimeCalculator.computeNextTriggerMillis(7, 0, 0, now, utc)
        assertEquals(millis(utc, 2026, Calendar.MAY, 12, 7, 0), trigger)
    }

    @Test fun repeatingSameDayFutureUsesToday() {
        val now = millis(utc, 2026, Calendar.MAY, 11, 6, 0) // Monday
        val trigger = AlarmTimeCalculator.computeNextTriggerMillis(7, 0, DaysOfWeek.MON, now, utc)
        assertEquals(millis(utc, 2026, Calendar.MAY, 11, 7, 0), trigger)
    }

    @Test fun repeatingSameDayPastAdvancesOneWeek() {
        val now = millis(utc, 2026, Calendar.MAY, 11, 8, 0) // Monday
        val trigger = AlarmTimeCalculator.computeNextTriggerMillis(7, 0, DaysOfWeek.MON, now, utc)
        assertEquals(millis(utc, 2026, Calendar.MAY, 18, 7, 0), trigger)
    }

    @Test fun repeatingWeekdaysFromFridayEveningSkipsWeekend() {
        val now = millis(utc, 2026, Calendar.MAY, 15, 20, 0) // Friday
        val trigger = AlarmTimeCalculator.computeNextTriggerMillis(7, 30, DaysOfWeek.WEEKDAYS, now, utc)
        assertEquals(millis(utc, 2026, Calendar.MAY, 18, 7, 30), trigger) // Monday
    }

    @Test fun repeatingWeekendsWrapsFromSundayToSaturday() {
        val now = millis(utc, 2026, Calendar.MAY, 17, 10, 0) // Sunday
        val trigger = AlarmTimeCalculator.computeNextTriggerMillis(9, 0, DaysOfWeek.WEEKENDS, now, utc)
        assertEquals(millis(utc, 2026, Calendar.MAY, 23, 9, 0), trigger) // Saturday
    }

    @Test fun dstSpringForwardKeepsWallClockHourInBerlin() {
        val berlin = TimeZone.getTimeZone("Europe/Berlin")
        // 2026-03-29 02:00 jumps to 03:00 CEST in Europe/Berlin.
        val now = millis(berlin, 2026, Calendar.MARCH, 28, 22, 0)
        val trigger = AlarmTimeCalculator.computeNextTriggerMillis(7, 0, 0, now, berlin)
        val cal = Calendar.getInstance(berlin).apply { timeInMillis = trigger }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.MARCH, cal.get(Calendar.MONTH))
        assertEquals(29, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(0, cal.get(Calendar.MINUTE))
    }

    @Test fun dstFallBackKeepsWallClockHourInNewYork() {
        val ny = TimeZone.getTimeZone("America/New_York")
        // 2026-11-01 clocks fall back from 02:00 EDT to 01:00 EST.
        val now = millis(ny, 2026, Calendar.OCTOBER, 31, 22, 0)
        val trigger = AlarmTimeCalculator.computeNextTriggerMillis(7, 15, 0, now, ny)
        val cal = Calendar.getInstance(ny).apply { timeInMillis = trigger }
        assertEquals(2026, cal.get(Calendar.YEAR))
        assertEquals(Calendar.NOVEMBER, cal.get(Calendar.MONTH))
        assertEquals(1, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(7, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(15, cal.get(Calendar.MINUTE))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidHourRejected() {
        AlarmTimeCalculator.computeNextTriggerMillis(24, 0, 0, 0L, utc)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidMinuteRejected() {
        AlarmTimeCalculator.computeNextTriggerMillis(7, 60, 0, 0L, utc)
    }

    @Test fun snoozeClampsDurationToValidBounds() {
        assertEquals(60_000L, AlarmTimeCalculator.computeSnoozeTriggerMillis(0L, 0))
        assertEquals(600_000L, AlarmTimeCalculator.computeSnoozeTriggerMillis(0L, 10))
        assertEquals(7_200_000L, AlarmTimeCalculator.computeSnoozeTriggerMillis(0L, 240))
    }
}
