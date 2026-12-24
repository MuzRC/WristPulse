package com.muzrc.wristpulse.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.muzrc.wristpulse.model.HealthSnapshot
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class HealthDatabaseHelper(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DB_NAME,
    null,
    DB_VERSION
) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_SNAPSHOTS (
                $COL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_DATE_KEY TEXT NOT NULL UNIQUE,
                $COL_STEPS INTEGER,
                $COL_HEART_RATE INTEGER,
                $COL_SPO2 INTEGER,
                $COL_SLEEP_MINUTES INTEGER,
                $COL_FIRMWARE TEXT,
                $COL_UPDATED_AT INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        onCreate(db)
    }

    @Synchronized
    fun upsertToday(
        steps: Int? = null,
        heartRateBpm: Int? = null,
        spo2Percent: Int? = null,
        sleepMinutes: Int? = null,
        firmwareVersion: String? = null
    ): HealthSnapshot {
        return upsertForDate(
            dateKey = todayDateKey(),
            steps = steps,
            heartRateBpm = heartRateBpm,
            spo2Percent = spo2Percent,
            sleepMinutes = sleepMinutes,
            firmwareVersion = firmwareVersion
        )
    }

    @Synchronized
    fun upsertForDate(
        dateKey: String,
        steps: Int? = null,
        heartRateBpm: Int? = null,
        spo2Percent: Int? = null,
        sleepMinutes: Int? = null,
        firmwareVersion: String? = null
    ): HealthSnapshot {
        val safeDateKey = dateKey.trim().ifBlank { todayDateKey() }
        val existing = getByDate(safeDateKey)
        val now = System.currentTimeMillis()
        val resolvedFw = firmwareVersion ?: existing?.firmwareVersion ?: getLatestFirmwareVersion()

        val merged = HealthSnapshot(
            dateKey = safeDateKey,
            steps = steps ?: existing?.steps,
            heartRateBpm = heartRateBpm ?: existing?.heartRateBpm,
            spo2Percent = spo2Percent ?: existing?.spo2Percent,
            sleepMinutes = sleepMinutes ?: existing?.sleepMinutes,
            firmwareVersion = resolvedFw,
            updatedAtMs = now
        )

        val values = ContentValues().apply {
            put(COL_DATE_KEY, merged.dateKey)
            if (merged.steps != null) put(COL_STEPS, merged.steps) else putNull(COL_STEPS)
            if (merged.heartRateBpm != null) put(COL_HEART_RATE, merged.heartRateBpm) else putNull(COL_HEART_RATE)
            if (merged.spo2Percent != null) put(COL_SPO2, merged.spo2Percent) else putNull(COL_SPO2)
            if (merged.sleepMinutes != null) put(COL_SLEEP_MINUTES, merged.sleepMinutes) else putNull(COL_SLEEP_MINUTES)
            if (merged.firmwareVersion != null) put(COL_FIRMWARE, merged.firmwareVersion) else putNull(COL_FIRMWARE)
            put(COL_UPDATED_AT, merged.updatedAtMs)
        }

        writableDatabase.insertWithOnConflict(
            TABLE_SNAPSHOTS,
            null,
            values,
            SQLiteDatabase.CONFLICT_REPLACE
        )
        return merged
    }

    @Synchronized
    fun getByDate(dateKey: String): HealthSnapshot? {
        readableDatabase.query(
            TABLE_SNAPSHOTS,
            null,
            "$COL_DATE_KEY = ?",
            arrayOf(dateKey),
            null,
            null,
            null,
            "1"
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return readRow(cursor)
        }
    }

    @Synchronized
    fun getLatestSnapshot(): HealthSnapshot? {
        readableDatabase.query(
            TABLE_SNAPSHOTS,
            null,
            null,
            null,
            null,
            null,
            "$COL_DATE_KEY DESC, $COL_UPDATED_AT DESC",
            "1"
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return readRow(cursor)
        }
    }

    @Synchronized
    fun getLatestFirmwareVersion(): String? {
        readableDatabase.query(
            TABLE_SNAPSHOTS,
            arrayOf(COL_FIRMWARE),
            "$COL_FIRMWARE IS NOT NULL AND $COL_FIRMWARE != ''",
            null,
            null,
            null,
            "$COL_UPDATED_AT DESC",
            "1"
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return cursor.getString(0)?.takeIf { it.isNotBlank() }
        }
    }

    @Synchronized
    fun getRecentHistory(limit: Int = 7): List<HealthSnapshot> {
        val list = mutableListOf<HealthSnapshot>()
        readableDatabase.query(
            TABLE_SNAPSHOTS,
            null,
            null,
            null,
            null,
            null,
            "$COL_DATE_KEY DESC",
            limit.coerceAtLeast(1).toString()
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(readRow(cursor))
            }
        }
        return list
    }

    @Synchronized
    fun getAllHistory(): List<HealthSnapshot> {
        val list = mutableListOf<HealthSnapshot>()
        readableDatabase.query(
            TABLE_SNAPSHOTS,
            null,
            null,
            null,
            null,
            null,
            "$COL_DATE_KEY DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(readRow(cursor))
            }
        }
        return list
    }

    private fun readRow(cursor: android.database.Cursor): HealthSnapshot {
        fun getIntOrNull(column: String): Int? {
            val idx = cursor.getColumnIndex(column)
            return if (idx >= 0 && !cursor.isNull(idx)) cursor.getInt(idx) else null
        }

        fun getStringOrNull(column: String): String? {
            val idx = cursor.getColumnIndex(column)
            return if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
        }

        return HealthSnapshot(
            dateKey = getStringOrNull(COL_DATE_KEY).orEmpty(),
            steps = getIntOrNull(COL_STEPS),
            heartRateBpm = getIntOrNull(COL_HEART_RATE),
            spo2Percent = getIntOrNull(COL_SPO2),
            sleepMinutes = getIntOrNull(COL_SLEEP_MINUTES),
            firmwareVersion = getStringOrNull(COL_FIRMWARE),
            updatedAtMs = cursor.getLong(cursor.getColumnIndexOrThrow(COL_UPDATED_AT))
        )
    }

    fun todayDateKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    companion object {
        private const val DB_NAME = "wristpulse_health.db"
        private const val DB_VERSION = 1

        private const val TABLE_SNAPSHOTS = "health_snapshots"
        private const val COL_ID = "id"
        private const val COL_DATE_KEY = "date_key"
        private const val COL_STEPS = "steps"
        private const val COL_HEART_RATE = "heart_rate_bpm"
        private const val COL_SPO2 = "spo2_percent"
        private const val COL_SLEEP_MINUTES = "sleep_minutes"
        private const val COL_FIRMWARE = "firmware_version"
        private const val COL_UPDATED_AT = "updated_at_ms"
    }
}
