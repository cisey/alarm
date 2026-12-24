package com.cisey.alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class NextAlarmFormatterTest {
    private val days = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")

    @Test fun formats24HourWithLeadingZeros() {
        assertEquals("00:05", NextAlarmFormatter.formatClockTime(0, 5, is24Hour = true, locale = Locale.US))
        assertEquals("07:30", NextAlarmFormatter.formatClockTime(7, 30, is24Hour = true, locale = Locale.US))
        assertEquals("23:59", NextAlarmFormatter.formatClockTime(23, 59, is24Hour = true, locale = Locale.US))
    }

    @Test fun formats12HourMidnightNoonAndAfternoon() {
        assertEquals("12:00 AM", NextAlarmFormatter.formatClockTime(0, 0, is24Hour = false, locale = Locale.US))
        assertEquals("12:15 PM", NextAlarmFormatter.formatClockTime(12, 15, is24Hour = false, locale = Locale.US))
        assertEquals("1:05 PM", NextAlarmFormatter.formatClockTime(13, 5, is24Hour = false, locale = Locale.US))
        assertEquals("9:45 AM", NextAlarmFormatter.formatClockTime(9, 45, is24Hour = false, locale = Locale.US))
    }

    @Test fun formatsOnceEveryDayWeekdaysWeekends() {
        assertEquals(
            "Tek seferlik",
            NextAlarmFormatter.formatDaysSummary(0, days, "Tek seferlik", "Her gün", "Hafta içi", "Hafta sonu")
        )
        assertEquals(
            "Her gün",
            NextAlarmFormatter.formatDaysSummary(DaysOfWeek.ALL_DAYS, days, "Tek seferlik", "Her gün", "Hafta içi", "Hafta sonu")
        )
        assertEquals(
            "Hafta içi",
            NextAlarmFormatter.formatDaysSummary(DaysOfWeek.WEEKDAYS, days, "Tek seferlik", "Her gün", "Hafta içi", "Hafta sonu")
        )
        assertEquals(
            "Hafta sonu",
            NextAlarmFormatter.formatDaysSummary(DaysOfWeek.WEEKENDS, days, "Tek seferlik", "Her gün", "Hafta içi", "Hafta sonu")
        )
    }

    @Test fun formatsCustomDaysMaskInOrder() {
        val mask = DaysOfWeek.MON or DaysOfWeek.WED or DaysOfWeek.FRI
        assertEquals(
            "Pzt, Çar, Cum",
            NextAlarmFormatter.formatDaysSummary(mask, days, "Tek seferlik", "Her gün", "Hafta içi", "Hafta sonu")
        )
    }

    @Test fun countdownUnderOneMinuteOrPastReportsLessThanOneMinute() {
        assertTrue(NextAlarmFormatter.computeCountdown(45_000L, 0L).lessThanOneMinute)
        assertTrue(NextAlarmFormatter.computeCountdown(0L, 10_000L).lessThanOneMinute)
    }

    @Test fun countdownMinutesOnly() {
        val parts = NextAlarmFormatter.computeCountdown(45 * 60_000L, 0L)
        assertFalse(parts.lessThanOneMinute)
        assertEquals(0, parts.days)
        assertEquals(0, parts.hours)
        assertEquals(45, parts.minutes)
    }

    @Test fun countdownHoursAndMinutes() {
        val parts = NextAlarmFormatter.computeCountdown((7 * 60L + 20L) * 60_000L, 0L)
        assertEquals(0, parts.days)
        assertEquals(7, parts.hours)
        assertEquals(20, parts.minutes)
    }

    @Test fun countdownDaysHoursAndMinutes() {
        val parts = NextAlarmFormatter.computeCountdown((3 * 24 * 60L + 4 * 60L + 12L) * 60_000L, 0L)
        assertEquals(3, parts.days)
        assertEquals(4, parts.hours)
        assertEquals(12, parts.minutes)
    }

    @Test fun toggleDaysOfWeekAddsAndClearsBits() {
        val added = DaysOfWeek.toggle(0, 0)
        assertEquals(DaysOfWeek.MON, added)
        assertEquals(0, DaysOfWeek.toggle(added, 0))
    }
}
