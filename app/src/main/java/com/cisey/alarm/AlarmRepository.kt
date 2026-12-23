package com.cisey.alarm

/** Pure Kotlin storage contract for alarm definitions. */
internal interface AlarmRepository {
    fun listAll(): List<AlarmEntry>
    fun getById(id: Long): AlarmEntry?
    fun save(entry: AlarmEntry): Long
    fun delete(id: Long): Boolean
    fun replaceAll(entries: List<AlarmEntry>)
}
