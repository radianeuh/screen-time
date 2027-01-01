package com.screentime.app.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "apps")
data class AppEntity(
    @PrimaryKey val packageName: String,
    val label: String,
    val iconPath: String?,
    val firstSeenMs: Long,
    val lastSeenMs: Long,
    val isInstalled: Boolean,
    val isUninstalledLegacy: Boolean = false
)

@Entity(
    tableName = "usage_events",
    indices = [
        Index(value = ["dedupeKey"], unique = true),
        Index(value = ["timestampMs"]),
        Index(value = ["packageName", "timestampMs"])
    ]
)
data class UsageEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val className: String?,
    val eventType: Int,
    val timestampMs: Long,
    val dedupeKey: String
)

@Entity(
    tableName = "sessions",
    indices = [
        Index(value = ["packageName", "startMs"]),
        Index(value = ["startMs"]),
        Index(value = ["packageName", "dateLocal", "isEstimated"], unique = true)
    ]
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
    val durationMs: Long,
    val dateLocal: String,
    val isEstimated: Boolean = false
)

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val id: Int = 1,
    val trackingStartedMs: Long?,
    val lastSyncMs: Long?,
    val lastEventCursorMs: Long?,
    val lastImportedAggregatedUntilMs: Long?
)

data class AppUsageSummary(
    val packageName: String,
    val label: String,
    val iconPath: String?,
    val totalMs: Long,
    val isInstalled: Boolean,
    val lastUsedMs: Long?
)

data class DailyUsageRow(
    val dateLocal: String,
    val totalMs: Long,
    val isEstimated: Boolean
)
