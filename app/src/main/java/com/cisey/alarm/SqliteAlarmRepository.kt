package com.cisey.alarm

import android.content.ContentValues
import android.content.Context
import android.database.Cursor

internal class SqliteAlarmRepository(context: Context) : AlarmRepository {
    private val dbHelper = AlarmDatabaseHelper.getInstance(context)

    override fun listAll(): List<AlarmEntry> {
        val db = dbHelper.readableDatabase
        val results = mutableListOf<AlarmEntry>()
        db.query(
            AlarmDatabaseHelper.TABLE_ALARMS,
            null,
            null,
            null,
            null,
            null,
            "${AlarmDatabaseHelper.COL_HOUR} ASC, ${AlarmDatabaseHelper.COL_MINUTE} ASC, ${AlarmDatabaseHelper.COL_ID} ASC"
        ).use { cursor ->
            while (cursor.moveToNext()) {
                results += cursor.toAlarmEntry()
            }
        }
        return results
    }

    override fun getById(id: Long): AlarmEntry? {
        if (id <= 0L) return null
        val db = dbHelper.readableDatabase
        db.query(
            AlarmDatabaseHelper.TABLE_ALARMS,
            null,
            "${AlarmDatabaseHelper.COL_ID} = ?",
            arrayOf(id.toString()),
            null,
            null,
            null,
            "1"
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.toAlarmEntry() else null
        }
    }

    override fun save(entry: AlarmEntry): Long {
        val db = dbHelper.writableDatabase
        val values = entry.toContentValues()
        return if (entry.id > 0L) {
            db.update(
                AlarmDatabaseHelper.TABLE_ALARMS,
                values,
                "${AlarmDatabaseHelper.COL_ID} = ?",
                arrayOf(entry.id.toString())
            )
            entry.id
        } else {
            db.insert(AlarmDatabaseHelper.TABLE_ALARMS, null, values)
        }
    }

    override fun delete(id: Long): Boolean {
        if (id <= 0L) return false
        val db = dbHelper.writableDatabase
        return db.delete(
            AlarmDatabaseHelper.TABLE_ALARMS,
            "${AlarmDatabaseHelper.COL_ID} = ?",
            arrayOf(id.toString())
        ) > 0
    }

    override fun replaceAll(entries: List<AlarmEntry>) {
        if (entries.isEmpty()) return
        val db = dbHelper.writableDatabase
        db.beginTransaction()
        try {
            for (entry in entries) {
                db.update(
                    AlarmDatabaseHelper.TABLE_ALARMS,
                    entry.toContentValues(),
                    "${AlarmDatabaseHelper.COL_ID} = ?",
                    arrayOf(entry.id.toString())
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun AlarmEntry.toContentValues(): ContentValues = ContentValues().apply {
        put(AlarmDatabaseHelper.COL_HOUR, hour)
        put(AlarmDatabaseHelper.COL_MINUTE, minute)
        put(AlarmDatabaseHelper.COL_DAYS_MASK, daysMask and DaysOfWeek.ALL_DAYS)
        put(AlarmDatabaseHelper.COL_ENABLED, if (enabled) 1 else 0)
        put(AlarmDatabaseHelper.COL_LABEL, label)
        if (ringtoneUri == null) {
            putNull(AlarmDatabaseHelper.COL_RINGTONE_URI)
        } else {
            put(AlarmDatabaseHelper.COL_RINGTONE_URI, ringtoneUri)
        }
        put(AlarmDatabaseHelper.COL_VIBRATE, if (vibrate) 1 else 0)
        put(AlarmDatabaseHelper.COL_GENTLE_WAKE, if (gentleWake) 1 else 0)
        put(
            AlarmDatabaseHelper.COL_SNOOZE_MINUTES,
            snoozeMinutes.coerceIn(AlarmEntry.MIN_SNOOZE_MINUTES, AlarmEntry.MAX_SNOOZE_MINUTES)
        )
        put(AlarmDatabaseHelper.COL_NEXT_TRIGGER_UTC, nextTriggerUtc)
        put(AlarmDatabaseHelper.COL_SNOOZE_UNTIL_UTC, snoozeUntilUtc)
    }

    private fun Cursor.toAlarmEntry(): AlarmEntry {
        val ringtoneIdx = getColumnIndexOrThrow(AlarmDatabaseHelper.COL_RINGTONE_URI)
        return AlarmEntry(
            id = getLong(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_ID)),
            hour = getInt(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_HOUR)),
            minute = getInt(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_MINUTE)),
            daysMask = getInt(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_DAYS_MASK)),
            enabled = getInt(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_ENABLED)) != 0,
            label = getString(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_LABEL)).orEmpty(),
            ringtoneUri = if (isNull(ringtoneIdx)) null else getString(ringtoneIdx),
            vibrate = getInt(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_VIBRATE)) != 0,
            gentleWake = getInt(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_GENTLE_WAKE)) != 0,
            snoozeMinutes = getInt(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_SNOOZE_MINUTES)),
            nextTriggerUtc = getLong(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_NEXT_TRIGGER_UTC)),
            snoozeUntilUtc = getLong(getColumnIndexOrThrow(AlarmDatabaseHelper.COL_SNOOZE_UNTIL_UTC))
        )
    }
}
