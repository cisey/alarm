package com.cisey.alarm

import java.util.Calendar
import java.util.TimeZone

/**
 * DST-safe next-trigger calculator using java.util.Calendar (API 23+, zero desugaring dependency).
 */
internal object AlarmTimeCalculator {
    fun computeNextTriggerMillis(
        hour: Int,
        minute: Int,
        daysMask: Int,
        nowMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        require(hour in 0..23) { "hour must be 0..23, got $hour" }
        require(minute in 0..59) { "minute must be 0..59, got $minute" }

        val masked = daysMask and DaysOfWeek.ALL_DAYS
        if (masked == 0) {
            val candidate = calendarAt(nowMillis, timeZone, 0, hour, minute)
            if (candidate.timeInMillis > nowMillis) {
                return candidate.timeInMillis
            }
            return calendarAt(nowMillis, timeZone, 1, hour, minute).timeInMillis
        }

        for (dayOffset in 0..7) {
            val candidate = calendarAt(nowMillis, timeZone, dayOffset, hour, minute)
            val isoIndex = calendarDayToIsoIndex(candidate.get(Calendar.DAY_OF_WEEK))
            if (DaysOfWeek.isSelected(masked, isoIndex) && candidate.timeInMillis > nowMillis) {
                return candidate.timeInMillis
            }
        }
        error("Unable to compute next repeating trigger for mask=$masked")
    }

    fun computeSnoozeTriggerMillis(nowMillis: Long, snoozeMinutes: Int): Long {
        val clamped = snoozeMinutes.coerceIn(AlarmEntry.MIN_SNOOZE_MINUTES, AlarmEntry.MAX_SNOOZE_MINUTES)
        return nowMillis + clamped * 60_000L
    }

    private fun calendarAt(
        baseMillis: Long,
        timeZone: TimeZone,
        dayOffset: Int,
        hour: Int,
        minute: Int
    ): Calendar = Calendar.getInstance(timeZone).apply {
        timeInMillis = baseMillis
        set(Calendar.HOUR_OF_DAY, 12)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        if (dayOffset != 0) {
            add(Calendar.DAY_OF_YEAR, dayOffset)
        }
        // Re-apply wall clock time after advancing the calendar date to stay DST-safe.
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    private fun calendarDayToIsoIndex(calendarDayOfWeek: Int): Int = when (calendarDayOfWeek) {
        Calendar.MONDAY -> 0
        Calendar.TUESDAY -> 1
        Calendar.WEDNESDAY -> 2
        Calendar.THURSDAY -> 3
        Calendar.FRIDAY -> 4
        Calendar.SATURDAY -> 5
        Calendar.SUNDAY -> 6
        else -> error("Unexpected Calendar.DAY_OF_WEEK: $calendarDayOfWeek")
    }
}
