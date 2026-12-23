package com.cisey.alarm

/** Pure Kotlin Gentle Wake linear volume ramp calculator. */
internal object GentleWakeController {
    const val DEFAULT_RAMP_MILLIS = 30_000L
    const val MIN_VOLUME = 0.05f
    const val STEP_INTERVAL_MILLIS = 500L

    fun volumeAt(
        elapsedMillis: Long,
        rampDurationMillis: Long = DEFAULT_RAMP_MILLIS,
        enabled: Boolean = true
    ): Float {
        if (!enabled || rampDurationMillis <= 0L || elapsedMillis >= rampDurationMillis) {
            return 1.0f
        }
        val clampedElapsed = if (elapsedMillis < 0L) 0L else elapsedMillis
        val fraction = clampedElapsed.toFloat() / rampDurationMillis.toFloat()
        return (MIN_VOLUME + (1.0f - MIN_VOLUME) * fraction).coerceIn(MIN_VOLUME, 1.0f)
    }
}
