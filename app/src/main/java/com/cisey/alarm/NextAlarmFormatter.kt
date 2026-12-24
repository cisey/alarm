package com.cisey.alarm

import java.util.Locale

internal data class CountdownParts(
    val days: Int,
    val hours: Int,
    val minutes: Int,
    val lessThanOneMinute: Boolean
)

/** Pure Kotlin formatting helpers for alarm clock time, repeat-day summaries, and countdowns. */
internal object NextAlarmFormatter {
    fun formatClockTime(
        hour: Int,
        minute: Int,
        is24Hour: Boolean,
        amLabel: String = "AM",
        pmLabel: String = "PM",
        locale: Locale = Locale.getDefault()
    ): String {
        require(hour in 0..23) { "hour must be 0..23, got $hour" }
        require(minute in 0..59) { "minute must be 0..59, got $minute" }
        if (is24Hour) {
            return String.format(locale, "%02d:%02d", hour, minute)
        }
        val period = if (hour < 12) amLabel else pmLabel
        val hour12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        return String.format(locale, "%d:%02d %s", hour12, minute, period)
    }

    fun formatDaysSummary(
        daysMask: Int,
        dayShortNames: List<String>,
        onceLabel: String,
        everyDayLabel: String,
        weekdaysLabel: String,
        weekendsLabel: String
    ): String {
        require(dayShortNames.size == 7) { "Expected 7 day short names" }
        val masked = daysMask and DaysOfWeek.ALL_DAYS
        return when (masked) {
            0 -> onceLabel
            DaysOfWeek.ALL_DAYS -> everyDayLabel
            DaysOfWeek.WEEKDAYS -> weekdaysLabel
            DaysOfWeek.WEEKENDS -> weekendsLabel
            else -> (0..6)
                .filter { DaysOfWeek.isSelected(masked, it) }
                .joinToString(", ") { dayShortNames[it] }
        }
    }

    fun computeCountdown(dueUtcMillis: Long, nowUtcMillis: Long): CountdownParts {
        val diff = dueUtcMillis - nowUtcMillis
        if (diff < 60_000L) {
            return CountdownParts(days = 0, hours = 0, minutes = 0, lessThanOneMinute = true)
        }
        val totalMinutes = diff / 60_000L
        val days = (totalMinutes / (24L * 60L)).toInt()
        val hours = ((totalMinutes % (24L * 60L)) / 60L).toInt()
        val minutes = (totalMinutes % 60L).toInt()
        return CountdownParts(days = days, hours = hours, minutes = minutes, lessThanOneMinute = false)
    }
}
