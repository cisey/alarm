package com.cisey.alarm

/** Pure identity guard shared by the receiver and its local JVM tests. */
internal object TestTriggerPolicy {
    fun accepts(expected: String?, received: String?, state: String?): Boolean =
        !expected.isNullOrBlank() && expected == received && state == "pending"
}
