package com.screentime.app.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {
    @Query("SELECT * FROM apps ORDER BY label COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<AppEntity>>

    @Query("SELECT * FROM apps WHERE packageName = :packageName LIMIT 1")
    suspend fun get(packageName: String): AppEntity?

    @Query("SELECT * FROM apps WHERE packageName = :packageName LIMIT 1")
    fun observe(packageName: String): Flow<AppEntity?>

    @Upsert
    suspend fun upsert(app: AppEntity)

    @Upsert
    suspend fun upsertAll(apps: List<AppEntity>)

    @Query("UPDATE apps SET isInstalled = :installed WHERE packageName = :packageName")
    suspend fun setInstalled(packageName: String, installed: Boolean)

    @Query("SELECT packageName FROM apps")
    suspend fun allPackageNames(): List<String>

    @Query("SELECT * FROM apps")
    suspend fun getAllApps(): List<AppEntity>
}

@Dao
interface EventDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(events: List<UsageEventEntity>): List<Long>

    @Query("SELECT * FROM usage_events ORDER BY timestampMs ASC, id ASC")
    suspend fun getAll(): List<UsageEventEntity>

    @Query("SELECT * FROM usage_events WHERE timestampMs >= :startMs ORDER BY timestampMs ASC, id ASC")
    suspend fun getSince(startMs: Long): List<UsageEventEntity>

    @Query("SELECT MIN(timestampMs) FROM usage_events")
    suspend fun minTimestamp(): Long?

    @Query("SELECT MAX(timestampMs) FROM usage_events")
    suspend fun maxTimestamp(): Long?

    @Query("SELECT COUNT(*) FROM usage_events")
    suspend fun count(): Long

    @Query("SELECT * FROM usage_events WHERE packageName = :packageName ORDER BY timestampMs ASC, id ASC")
    suspend fun getForPackage(packageName: String): List<UsageEventEntity>

    @Query("DELETE FROM usage_events")
    suspend fun clearAll()

    @Query("DELETE FROM usage_events WHERE timestampMs < :beforeMs")
    suspend fun deleteBefore(beforeMs: Long)
}

@Dao
interface SessionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(sessions: List<SessionEntity>)

    @Query("DELETE FROM sessions")
    suspend fun clearAll()

    @Query("DELETE FROM sessions WHERE dateLocal >= :fromDateLocal")
    suspend fun deleteFromDate(fromDateLocal: String)

    @Query("SELECT MIN(dateLocal) FROM sessions")
    suspend fun minDateLocal(): String?

    @Query("SELECT packageName, SUM(durationMs) as totalMs FROM sessions GROUP BY packageName")
    suspend fun lifetimeTotals(): List<PackageTotal>

    @Query("SELECT packageName, SUM(durationMs) as totalMs FROM sessions GROUP BY packageName")
    fun observeLifetimeTotals(): Flow<List<PackageTotal>>

    @Query("SELECT dateLocal, SUM(durationMs) as totalMs, MAX(CASE WHEN isEstimated THEN 1 ELSE 0 END) as hasEstimated FROM sessions WHERE packageName = :packageName GROUP BY dateLocal ORDER BY dateLocal DESC")
    fun observeDailyTotals(packageName: String): Flow<List<DailyTotalRow>>

    @Query("SELECT dateLocal, SUM(durationMs) as totalMs, MAX(CASE WHEN isEstimated THEN 1 ELSE 0 END) as hasEstimated FROM sessions WHERE packageName = :packageName GROUP BY dateLocal ORDER BY dateLocal DESC")
    suspend fun getDailyTotals(packageName: String): List<DailyTotalRow>

    @Query("SELECT SUM(durationMs) FROM sessions WHERE packageName = :packageName")
    fun observePackageTotal(packageName: String): Flow<Long?>

    @Query("SELECT SUM(durationMs) FROM sessions WHERE packageName = :packageName")
    suspend fun getPackageTotal(packageName: String): Long?

    @Query("SELECT MAX(endMs) FROM sessions WHERE packageName = :packageName")
    suspend fun lastEndForPackage(packageName: String): Long?

    @Query("SELECT * FROM sessions ORDER BY startMs DESC")
    suspend fun getAll(): List<SessionEntity>
}

data class PackageTotal(
    val packageName: String,
    val totalMs: Long
)

data class DailyTotalRow(
    val dateLocal: String,
    val totalMs: Long,
    val hasEstimated: Int
)

@Dao
interface SyncStateDao {
    @Query("SELECT * FROM sync_state WHERE id = 1")
    suspend fun get(): SyncStateEntity?

    @Query("SELECT * FROM sync_state WHERE id = 1")
    fun observe(): Flow<SyncStateEntity?>

    @Upsert
    suspend fun upsert(state: SyncStateEntity)
}

@Dao
interface LegacyDao {
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(rows: List<LegacyDailyUsageEntity>)

    @Query("SELECT * FROM legacy_daily_usage")
    suspend fun getAll(): List<LegacyDailyUsageEntity>

    @Query("SELECT packageName, SUM(totalMs) as totalMs FROM legacy_daily_usage GROUP BY packageName")
    suspend fun lifetimeTotals(): List<PackageTotal>

    @Query("SELECT dateLocal, totalMs FROM legacy_daily_usage WHERE packageName = :packageName ORDER BY dateLocal DESC")
    suspend fun getForPackage(packageName: String): List<LegacyDailyRow>

    @Query("SELECT COUNT(*) FROM legacy_daily_usage WHERE packageName = :packageName AND dateLocal = :dateLocal")
    suspend fun exists(packageName: String, dateLocal: String): Int

    @Query("DELETE FROM legacy_daily_usage")
    suspend fun clearAll()
}

data class LegacyDailyRow(
    val dateLocal: String,
    val totalMs: Long
)

@Dao
interface PrefDao {
    @Query("SELECT value FROM app_prefs WHERE `key` = :key")
    suspend fun get(key: String): String?

    @Upsert
    suspend fun put(pref: PrefEntity)
}
