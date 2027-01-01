package com.screentime.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "legacy_daily_usage",
    indices = [Index(value = ["packageName", "dateLocal"], unique = true)]
)
data class LegacyDailyUsageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val dateLocal: String,
    val totalMs: Long,
    val importedAtMs: Long
)

@Entity(
    tableName = "app_prefs",
    primaryKeys = ["key"]
)
data class PrefEntity(
    val key: String,
    val value: String
)
