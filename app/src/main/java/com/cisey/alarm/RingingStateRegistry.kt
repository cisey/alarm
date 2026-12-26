package com.cisey.alarm

import java.util.concurrent.CopyOnWriteArraySet

internal data class ActiveRingInfo(
    val alarmId: Long,
    val label: String,
    val snoozeMinutes: Int,
    val gentleWake: Boolean,
    val vibrate: Boolean,
    val sessionToken: String,
    val memberCount: Int
)

/** In-process observable state for active ringing, keeping Alert/Main UI synchronized with the service. */
internal object RingingStateRegistry {
    @Volatile
    var current: ActiveRingInfo? = null
        private set

    private val listeners = CopyOnWriteArraySet<(ActiveRingInfo?) -> Unit>()

    fun update(info: ActiveRingInfo?) {
        current = info
        for (listener in listeners) {
            listener(info)
        }
    }

    fun addListener(listener: (ActiveRingInfo?) -> Unit) {
        listeners += listener
        listener(current)
    }

    fun removeListener(listener: (ActiveRingInfo?) -> Unit) {
        listeners -= listener
    }
}
