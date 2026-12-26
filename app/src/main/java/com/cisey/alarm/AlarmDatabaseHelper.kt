package com.cisey.alarm

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Lightweight SQLiteOpenHelper database placed in device-protected storage (API 24+)
 * so alarms remain readable and schedulable before the user unlocks after reboot.
 */
internal class AlarmDatabaseHelper private constructor(context: Context) : SQLiteOpenHelper(
    context,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_ALARMS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_HOUR INTEGER NOT NULL,
                $COL_MINUTE INTEGER NOT NULL,
                $COL_DAYS_MASK INTEGER NOT NULL DEFAULT 0,
                $COL_ENABLED INTEGER NOT NULL DEFAULT 1,
                $COL_LABEL TEXT NOT NULL DEFAULT '',
                $COL_RINGTONE_URI TEXT,
                $COL_VIBRATE INTEGER NOT NULL DEFAULT 1,
                $COL_GENTLE_WAKE INTEGER NOT NULL DEFAULT 1,
                $COL_SNOOZE_MINUTES INTEGER NOT NULL DEFAULT 10,
                $COL_NEXT_TRIGGER_UTC INTEGER NOT NULL DEFAULT 0,
                $COL_SNOOZE_UNTIL_UTC INTEGER NOT NULL DEFAULT 0,
                $COL_SNOOZE_ELAPSED INTEGER NOT NULL DEFAULT 0,
                $COL_SNOOZE_BOOT INTEGER NOT NULL DEFAULT -1
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX idx_alarms_enabled_next ON $TABLE_ALARMS ($COL_ENABLED, $COL_NEXT_TRIGGER_UTC)"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $TABLE_ALARMS ADD COLUMN $COL_SNOOZE_ELAPSED INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE $TABLE_ALARMS ADD COLUMN $COL_SNOOZE_BOOT INTEGER NOT NULL DEFAULT -1")
        }
    }

    companion object {
        @Volatile
        private var instance: AlarmDatabaseHelper? = null

        fun getInstance(context: Context): AlarmDatabaseHelper =
            instance ?: synchronized(this) {
                instance ?: AlarmDatabaseHelper(
                    context.applicationContext.deviceStorageContext()
                ).also { instance = it }
            }

        const val DATABASE_NAME = "alarms.db"
        const val DATABASE_VERSION = 2
        const val TABLE_ALARMS = "alarms"
        const val COL_ID = "_id"
        const val COL_HOUR = "hour"
        const val COL_MINUTE = "minute"
        const val COL_DAYS_MASK = "days_mask"
        const val COL_ENABLED = "enabled"
        const val COL_LABEL = "label"
        const val COL_RINGTONE_URI = "ringtone_uri"
        const val COL_VIBRATE = "vibrate"
        const val COL_GENTLE_WAKE = "gentle_wake"
        const val COL_SNOOZE_MINUTES = "snooze_minutes"
        const val COL_NEXT_TRIGGER_UTC = "next_trigger_utc"
        const val COL_SNOOZE_UNTIL_UTC = "snooze_until_utc"
        const val COL_SNOOZE_ELAPSED = "snooze_elapsed_deadline"
        const val COL_SNOOZE_BOOT = "snooze_boot_count"
    }
}
