package com.cisey.alarm

/** Pure Kotlin bitmask helper for ISO weekday selection (Monday = bit 0 .. Sunday = bit 6). */
internal object DaysOfWeek {
    const val MON = 1 shl 0
    const val TUE = 1 shl 1
    const val WED = 1 shl 2
    const val THU = 1 shl 3
    const val FRI = 1 shl 4
    const val SAT = 1 shl 5
    const val SUN = 1 shl 6
    const val WEEKDAYS = MON or TUE or WED or THU or FRI
    const val WEEKENDS = SAT or SUN
    const val ALL_DAYS = WEEKDAYS or WEEKENDS

    fun isRepeating(mask: Int): Boolean = (mask and ALL_DAYS) != 0

    fun isSelected(mask: Int, isoDayIndex0To6: Int): Boolean {
        if (isoDayIndex0To6 !in 0..6) return false
        return (mask and (1 shl isoDayIndex0To6)) != 0
    }

    fun toggle(mask: Int, isoDayIndex0To6: Int): Int {
        if (isoDayIndex0To6 !in 0..6) return mask and ALL_DAYS
        return (mask xor (1 shl isoDayIndex0To6)) and ALL_DAYS
    }
}

/** Persistent alarm definition stored in SQLite (device-protected storage on API 24+). */
internal data class AlarmEntry(
    val id: Long = 0L,
    val hour: Int,
    val minute: Int,
    val daysMask: Int = 0,
    val enabled: Boolean = true,
    val label: String = "",
    /** null = system default alarm tone, "silent" = vibration only, otherwise URI string. */
    val ringtoneUri: String? = null,
    val vibrate: Boolean = true,
    val gentleWake: Boolean = true,
    val snoozeMinutes: Int = DEFAULT_SNOOZE_MINUTES,
    val nextTriggerUtc: Long = 0L,
    val snoozeUntilUtc: Long = 0L,
    val snoozeElapsedDeadline: Long = 0L,
    val snoozeBootCount: Int = -1
) {
    fun effectiveDueUtc(): Long = if (snoozeUntilUtc > 0L) snoozeUntilUtc else nextTriggerUtc

    companion object {
        const val SILENT_URI = "silent"
        const val DEFAULT_SNOOZE_MINUTES = 10
        const val MIN_SNOOZE_MINUTES = 1
        const val MAX_SNOOZE_MINUTES = 120
    }
}
