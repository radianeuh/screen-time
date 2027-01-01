package com.screentime.app.data.repository

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import com.screentime.app.data.db.AppDatabase
import com.screentime.app.data.db.AppEntity
import com.screentime.app.data.db.AppUsageSummary
import com.screentime.app.data.db.LegacyDailyUsageEntity
import com.screentime.app.data.db.SessionEntity
import com.screentime.app.data.db.SyncStateEntity
import com.screentime.app.data.db.UsageEventEntity
import com.screentime.app.data.usage.DailySlice
import com.screentime.app.data.usage.UsageCalculator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import androidx.room.withTransaction
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class UsageRepository(private val context: Context) {
    private val db = AppDatabase.get(context)
    private val appDao = db.appDao()
    private val eventDao = db.eventDao()
    private val sessionDao = db.sessionDao()
    private val syncStateDao = db.syncStateDao()
    private val legacyDao = db.legacyDao()

    private val prefs = context.getSharedPreferences("screen_time_prefs", Context.MODE_PRIVATE)

    fun hasUsageAccess(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun observeSyncState(): Flow<SyncStateEntity?> = syncStateDao.observe()

    fun observeApps(): Flow<List<AppEntity>> = appDao.observeAll()

    fun observeSessionTotals(): Flow<List<com.screentime.app.data.db.PackageTotal>> = sessionDao.observeLifetimeTotals()

    suspend fun getSummaries(): List<AppUsageSummary> = withContext(Dispatchers.IO) {
        val apps = appDaoAll()
        val totals = sessionDao.lifetimeTotals().associate { it.packageName to it.totalMs }
        val earliestEvent = eventDao.minTimestamp()
        val zone = ZoneId.systemDefault()
        val earliestEventDate = earliestEvent?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        val legacyByPackage = legacyDao.getAll().groupBy { it.packageName }
        apps.mapNotNull { app ->
            val eventTotal = totals[app.packageName] ?: 0L
            val legacyRows = legacyByPackage[app.packageName].orEmpty()
            val legacyOnly = if (earliestEventDate == null) {
                legacyRows.sumOf { it.totalMs }
            } else {
                legacyRows.filter { row ->
                    val d = runCatching { LocalDate.parse(row.dateLocal) }.getOrNull()
                    d != null && d.isBefore(earliestEventDate)
                }.sumOf { it.totalMs }
            }
            val total = eventTotal + legacyOnly
            if (total <= 0L) return@mapNotNull null
            AppUsageSummary(
                packageName = app.packageName,
                label = app.label,
                iconPath = app.iconPath,
                totalMs = total,
                isInstalled = app.isInstalled,
                lastUsedMs = app.lastSeenMs
            )
        }.sortedByDescending { it.totalMs }
    }

    private suspend fun appDaoAll(): List<AppEntity> {
        // simple read via flow-less query through DAO is not exposed; use a direct query
        return db.appDao().getAllApps()
    }

    fun observeApp(packageName: String): Flow<AppEntity?> = appDao.observe(packageName)

    suspend fun getPackageTotal(packageName: String): Long = withContext(Dispatchers.IO) {
        val eventTotal = sessionDao.getPackageTotal(packageName) ?: 0L
        val earliestEvent = eventDao.minTimestamp()
        val zone = ZoneId.systemDefault()
        val legacyRows = legacyDao.getForPackage(packageName)
        val legacyOnly = if (earliestEvent == null) {
            legacyRows.sumOf { it.totalMs }
        } else {
            val earliestDate = Instant.ofEpochMilli(earliestEvent).atZone(zone).toLocalDate()
            legacyRows.filter { row ->
                val d = runCatching { LocalDate.parse(row.dateLocal) }.getOrNull()
                d != null && d.isBefore(earliestDate)
            }.sumOf { it.totalMs }
        }
        eventTotal + legacyOnly
    }

    suspend fun getDailyTotals(packageName: String): List<DailyDisplayRow> = withContext(Dispatchers.IO) {
        val eventRows = sessionDao.getDailyTotals(packageName).map {
            DailyDisplayRow(it.dateLocal, it.totalMs, it.hasEstimated == 1)
        }
        val earliestEvent = eventDao.minTimestamp()
        val zone = ZoneId.systemDefault()
        val legacyRows = legacyDao.getForPackage(packageName).mapNotNull { row ->
            val d = runCatching { LocalDate.parse(row.dateLocal) }.getOrNull() ?: return@mapNotNull null
            val include = if (earliestEvent == null) true else d.isBefore(
                Instant.ofEpochMilli(earliestEvent).atZone(zone).toLocalDate()
            )
            if (!include) return@mapNotNull null
            DailyDisplayRow(row.dateLocal, row.totalMs, true)
        }
        val byDate = linkedMapOf<String, DailyDisplayRow>()
        for (row in eventRows) byDate[row.dateLocal] = row
        for (row in legacyRows) {
            val existing = byDate[row.dateLocal]
            if (existing == null) byDate[row.dateLocal] = row
        }
        byDate.values.sortedByDescending { it.dateLocal }
    }

    suspend fun sync(): SyncResult = withContext(Dispatchers.IO) {
        if (!hasUsageAccess()) {
            return@withContext SyncResult(false, "Usage access not granted", 0)
        }
        val now = System.currentTimeMillis()
        val state = syncStateDao.get() ?: SyncStateEntity(
            id = 1,
            trackingStartedMs = now,
            lastSyncMs = null,
            lastEventCursorMs = null,
            lastImportedAggregatedUntilMs = null
        )
        val trackingStarted = state.trackingStartedMs ?: now

        val usm = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
        val cursor = state.lastEventCursorMs
        val overlapMs = 6L * 60L * 60L * 1000L
        val initialLookbackMs = 10L * 24L * 60L * 60L * 1000L
        val begin =
            if (cursor == null) (now - initialLookbackMs).coerceAtLeast(0L) else (cursor - overlapMs).coerceAtLeast(0L)
        val end = now

        val events = queryEvents(usm, begin, end)
        val inserted = insertEvents(events)
        val maxEventTs = events.maxOfOrNull { it.timestampMs } ?: cursor

        upsertAppsFromEvents(events)
        refreshInstalledFlags()

        if (cursor == null) {
            importLegacyAggregated(usm, trackingStarted, events.minOfOrNull { it.timestampMs } ?: now, now)
        }

        if (inserted > 0 || cursor == null) {
            rebuildDerived(now)
        } else {
            compactOldEvents(now)
        }

        val newState = state.copy(
            trackingStartedMs = trackingStarted,
            lastSyncMs = now,
            lastEventCursorMs = maxOf(cursor ?: 0L, maxEventTs ?: 0L),
            lastImportedAggregatedUntilMs = state.lastImportedAggregatedUntilMs
                ?: (events.minOfOrNull { it.timestampMs } ?: now)
        )
        syncStateDao.upsert(newState)

        SyncResult(true, null, inserted)
    }

    private fun queryEvents(usm: UsageStatsManager, begin: Long, end: Long): List<RawEvent> {
        val result = mutableListOf<RawEvent>()
        var cursor = begin
        val step = 24L * 60L * 60L * 1000L
        while (cursor < end) {
            val chunkEnd = minOf(end, cursor + step)
            val usageEvents = usm.queryEvents(cursor, chunkEnd) ?: break
            val event = UsageEvents.Event()
            while (usageEvents.hasNextEvent()) {
                usageEvents.getNextEvent(event)
                val pkg = event.packageName ?: continue
                if (pkg.isBlank()) continue
                if (!isRelevantEvent(event.eventType)) continue
                result.add(
                    RawEvent(
                        packageName = pkg,
                        className = event.className,
                        eventType = event.eventType,
                        timestampMs = event.timeStamp
                    )
                )
            }
            cursor = chunkEnd
        }
        return result
    }

    private fun isRelevantEvent(type: Int): Boolean {
        return type == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                type == UsageEvents.Event.MOVE_TO_BACKGROUND ||
                type == UsageEvents.Event.ACTIVITY_RESUMED ||
                type == UsageEvents.Event.ACTIVITY_PAUSED ||
                type == UsageEvents.Event.ACTIVITY_STOPPED ||
                type == UsageEvents.Event.SCREEN_NON_INTERACTIVE ||
                type == UsageEvents.Event.DEVICE_SHUTDOWN
    }

    private suspend fun insertEvents(events: List<RawEvent>): Int {
        if (events.isEmpty()) return 0
        val entities = events.map { e ->
            val dedupe = "${e.packageName}|${e.eventType}|${e.timestampMs}|${e.className.orEmpty()}"
            UsageEventEntity(
                packageName = e.packageName,
                className = e.className,
                eventType = e.eventType,
                timestampMs = e.timestampMs,
                dedupeKey = dedupe
            )
        }
        val results = eventDao.insertAll(entities)
        return results.count { it != -1L }
    }

    private suspend fun upsertAppsFromEvents(events: List<RawEvent>) {
        val byPackage = events.groupBy { it.packageName }.filterKeys { it.isNotBlank() }
        for ((pkg, pkgEvents) in byPackage) {
            val existing = appDao.get(pkg)
            val lastSeen = maxOf(existing?.lastSeenMs ?: 0L, pkgEvents.maxOfOrNull { it.timestampMs } ?: 0L)
            val firstSeen = minOf(
                existing?.firstSeenMs ?: Long.MAX_VALUE,
                pkgEvents.minOfOrNull { it.timestampMs } ?: Long.MAX_VALUE)
                .let { if (it == Long.MAX_VALUE) lastSeen else it }
            val installed = isInstalled(pkg)
            val label = if (installed) {
                resolveLabel(pkg).takeIf { it.isNotBlank() } ?: existing?.label ?: pkg
            } else {
                existing?.label?.takeIf { it.isNotBlank() } ?: pkg
            }
            val iconPath = if (installed) {
                cacheIcon(pkg) ?: existing?.iconPath
            } else {
                existing?.iconPath
            }
            appDao.upsert(
                AppEntity(
                    packageName = pkg,
                    label = label,
                    iconPath = iconPath,
                    firstSeenMs = if (existing == null) firstSeen else minOf(existing.firstSeenMs, firstSeen),
                    lastSeenMs = if (existing == null) lastSeen else maxOf(existing.lastSeenMs, lastSeen),
                    isInstalled = installed,
                    isUninstalledLegacy = existing?.isUninstalledLegacy == true || !installed
                )
            )
        }
    }

    private suspend fun refreshInstalledFlags() {
        val names = appDao.allPackageNames()
        for (pkg in names) {
            val installed = isInstalled(pkg)
            val existing = appDao.get(pkg) ?: continue
            if (existing.isInstalled != installed) {
                if (installed) {
                    val label = resolveLabel(pkg).takeIf { it.isNotBlank() } ?: existing.label
                    val icon = existing.iconPath ?: cacheIcon(pkg)
                    appDao.upsert(existing.copy(isInstalled = true, label = label, iconPath = icon, isUninstalledLegacy = existing.isUninstalledLegacy))
                } else {
                    appDao.upsert(existing.copy(isInstalled = false, isUninstalledLegacy = true))
                }
            } else if (installed && existing.iconPath == null) {
                val icon = cacheIcon(pkg)
                if (icon != null) appDao.upsert(existing.copy(iconPath = icon))
            }
        }
    }

    private fun isInstalled(packageName: String): Boolean {
        return try {
            context.packageManager.getApplicationInfo(packageName, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun resolveLabel(packageName: String): String {
        return try {
            val pm = context.packageManager
            val ai = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(ai)?.toString()?.takeIf { it.isNotBlank() } ?: packageName
        } catch (_: Exception) {
            packageName
        }
    }

    private fun cacheIcon(packageName: String): String? {
        return try {
            val pm = context.packageManager
            val drawable = pm.getApplicationIcon(packageName)
            val bmp = drawableToBitmap(drawable)
            val dir = File(context.filesDir, "app_icons")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "${packageName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.png")
            FileOutputStream(file).use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            file.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    private fun drawableToBitmap(drawable: Drawable): Bitmap {
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            val src = drawable.bitmap
            val size = 96
            return Bitmap.createScaledBitmap(src, size, size, true)
        }
        val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: 96
        val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: 96
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bmp
    }

    private suspend fun rebuildDerived(nowMs: Long) {
        val events = eventDao.getAll()
        val zone = ZoneId.systemDefault()
        val sessions = UsageCalculator.computeSessions(events, nowMs)
        val slices = UsageCalculator.splitByLocalDay(sessions, zone)
        val rebuilt = aggregateSlicesToSessionRows(slices)

        val minDate = slices.minOfOrNull { it.dateLocal }

        db.withTransaction {
            if (minDate != null) {
                sessionDao.deleteFromDate(minDate)
                sessionDao.insertAll(rebuilt)
            } else if (events.isEmpty()) {
                // no event-derived data to rebuild; keep compacted sessions
            }
        }

        compactOldEvents(nowMs)

        val aggregated = UsageCalculator.aggregateDaily(slices)
        for ((pkg, _) in aggregated.groupBy { it.packageName }) {
            val existing = appDao.get(pkg)
            if (existing == null) {
                val label = resolveLabel(pkg)
                val icon = cacheIcon(pkg)
                val installed = isInstalled(pkg)
                val pkgEvents = events.filter { it.packageName == pkg }
                val first = pkgEvents.minOfOrNull { it.timestampMs } ?: nowMs
                val last = pkgEvents.maxOfOrNull { it.timestampMs } ?: nowMs
                appDao.upsert(
                    AppEntity(
                        packageName = pkg,
                        label = label,
                        iconPath = icon,
                        firstSeenMs = first,
                        lastSeenMs = last,
                        isInstalled = installed,
                        isUninstalledLegacy = !installed
                    )
                )
            }
        }
    }

    private suspend fun compactOldEvents(nowMs: Long) {
        val cutoffMs = nowMs - 14L * 24L * 60L * 60L * 1000L
        val minRemaining = eventDao.minTimestamp() ?: return
        if (minRemaining >= cutoffMs) return
        eventDao.deleteBefore(cutoffMs)
        runCatching { db.openHelper.writableDatabase.execSQL("VACUUM") }
    }

    private fun aggregateSlicesToSessionRows(slices: List<DailySlice>): List<SessionEntity> {
        return slices
            .groupBy { Triple(it.packageName, it.dateLocal, it.isEstimated) }
            .map { (key, items) ->
                SessionEntity(
                    packageName = key.first,
                    startMs = 0L,
                    endMs = 0L,
                    durationMs = items.sumOf { it.durationMs },
                    dateLocal = key.second,
                    isEstimated = key.third
                )
            }
    }

    private suspend fun importLegacyAggregated(
        usm: UsageStatsManager,
        trackingStartedMs: Long,
        earliestEventMs: Long,
        nowMs: Long
    ) {
        val zone = ZoneId.systemDefault()
        val earliestEventDate = Instant.ofEpochMilli(earliestEventMs).atZone(zone).toLocalDate()
        val from = (earliestEventMs - 365L * 24L * 60L * 60L * 1000L).coerceAtLeast(0L)
        val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, from, earliestEventMs)
            ?: return
        if (stats.isEmpty()) return

        val importedAt = nowMs
        val rows = mutableListOf<LegacyDailyUsageEntity>()
        for (stat in stats) {
            val pkg = stat.packageName ?: continue
            val total = stat.totalTimeInForeground
            if (total <= 0L) continue
            val bucketStart = stat.firstTimeStamp
            if (bucketStart <= 0L) continue
            val date = Instant.ofEpochMilli(bucketStart).atZone(zone).toLocalDate()
            if (!date.isBefore(earliestEventDate)) continue
            rows.add(
                LegacyDailyUsageEntity(
                    packageName = pkg,
                    dateLocal = date.toString(),
                    totalMs = total,
                    importedAtMs = importedAt
                )
            )
            val existing = appDao.get(pkg)
            if (existing == null) {
                appDao.upsert(
                    AppEntity(
                        packageName = pkg,
                        label = resolveLabel(pkg),
                        iconPath = cacheIcon(pkg),
                        firstSeenMs = bucketStart,
                        lastSeenMs = bucketStart + total,
                        isInstalled = isInstalled(pkg),
                        isUninstalledLegacy = !isInstalled(pkg)
                    )
                )
            }
        }
        if (rows.isNotEmpty()) {
            legacyDao.insertAll(rows)
        }
    }

    suspend fun exportBackup(uri: android.net.Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(context.cacheDir, "screen-time-backup.db")
            if (tmp.exists()) tmp.delete()
            db.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").close()
            db.openHelper.writableDatabase.execSQL("VACUUM INTO ?", arrayOf(tmp.absolutePath))
            context.contentResolver.openOutputStream(uri)?.use { out ->
                tmp.inputStream().use { input -> input.copyTo(out) }
            } ?: error("Unable to open output stream")
            tmp.delete()
            Unit
        }
    }

    suspend fun importBackup(uri: android.net.Uri): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: error("Unable to open input stream")
            val isSqlite = bytes.size >= 16 && String(bytes.copyOfRange(0, 15), Charsets.US_ASCII) == "SQLite format 3"
            if (isSqlite) {
                importFromSqlite(bytes)
            } else {
                importFromJson(String(bytes, Charsets.UTF_8))
            }
        }
    }

    private suspend fun importFromSqlite(bytes: ByteArray): Int {
        val tmp = File(context.cacheDir, "screen-time-import.db")
        if (tmp.exists()) tmp.delete()
        tmp.writeBytes(bytes)
        val sqlite = android.database.sqlite.SQLiteDatabase.openDatabase(
            tmp.absolutePath,
            null,
            android.database.sqlite.SQLiteDatabase.OPEN_READONLY
        )
        var importedEvents = 0
        try {
            if (tableExists(sqlite, "apps")) {
                sqlite.rawQuery(
                    "SELECT packageName,label,iconPath,firstSeenMs,lastSeenMs,isInstalled,isUninstalledLegacy FROM apps",
                    null
                ).use { c ->
                    while (c.moveToNext()) {
                        val pkg = c.getString(0) ?: continue
                        val existing = appDao.get(pkg)
                        val incoming = AppEntity(
                            packageName = pkg,
                            label = c.getString(1) ?: pkg,
                            iconPath = existing?.iconPath ?: c.getStringOrNullSafe(2),
                            firstSeenMs = c.getLong(3),
                            lastSeenMs = c.getLong(4),
                            isInstalled = isInstalled(pkg),
                            isUninstalledLegacy = (c.getInt(6) != 0) || !isInstalled(pkg)
                        )
                        if (existing == null) {
                            appDao.upsert(incoming)
                        } else {
                            appDao.upsert(
                                existing.copy(
                                    label = if (existing.label != existing.packageName) existing.label else incoming.label,
                                    firstSeenMs = minOf(existing.firstSeenMs, incoming.firstSeenMs).takeIf { it > 0 }
                                        ?: existing.firstSeenMs,
                                    lastSeenMs = maxOf(existing.lastSeenMs, incoming.lastSeenMs),
                                    isUninstalledLegacy = existing.isUninstalledLegacy || incoming.isUninstalledLegacy,
                                    iconPath = existing.iconPath ?: incoming.iconPath
                                )
                            )
                        }
                    }
                }
            }

            if (tableExists(sqlite, "usage_events")) {
                val batch = mutableListOf<UsageEventEntity>()
                sqlite.rawQuery("SELECT packageName,className,eventType,timestampMs,dedupeKey FROM usage_events", null)
                    .use { c ->
                        while (c.moveToNext()) {
                            val pkg = c.getString(0) ?: continue
                            val type = c.getInt(2)
                            val ts = c.getLong(3)
                            if (ts <= 0L) continue
                            val className = c.getStringOrNullSafe(1)
                            val dedupe = c.getString(4) ?: "$pkg|$type|$ts|${className.orEmpty()}"
                            batch.add(
                                UsageEventEntity(
                                    packageName = pkg,
                                    className = className,
                                    eventType = type,
                                    timestampMs = ts,
                                    dedupeKey = dedupe
                                )
                            )
                            importedEvents++
                            if (batch.size >= 1000) {
                                eventDao.insertAll(batch.toList())
                                batch.clear()
                            }
                        }
                    }
                if (batch.isNotEmpty()) eventDao.insertAll(batch)
            }

            if (tableExists(sqlite, "legacy_daily_usage")) {
                val legacyRows = mutableListOf<LegacyDailyUsageEntity>()
                sqlite.rawQuery("SELECT packageName,dateLocal,totalMs,importedAtMs FROM legacy_daily_usage", null)
                    .use { c ->
                        while (c.moveToNext()) {
                            legacyRows.add(
                                LegacyDailyUsageEntity(
                                    packageName = c.getString(0) ?: continue,
                                    dateLocal = c.getString(1) ?: continue,
                                    totalMs = c.getLong(2),
                                    importedAtMs = c.getLong(3)
                                )
                            )
                        }
                    }
                if (legacyRows.isNotEmpty()) legacyDao.insertAll(legacyRows)
            }

            if (tableExists(sqlite, "sync_state")) {
                sqlite.rawQuery("SELECT trackingStartedMs FROM sync_state WHERE id = 1", null).use { c ->
                    if (c.moveToFirst()) {
                        val importedTracking = if (c.isNull(0)) null else c.getLong(0)
                        val state = syncStateDao.get() ?: SyncStateEntity(
                            id = 1,
                            trackingStartedMs = null,
                            lastSyncMs = null,
                            lastEventCursorMs = null,
                            lastImportedAggregatedUntilMs = null
                        )
                        val mergedTracking = listOfNotNull(state.trackingStartedMs, importedTracking).minOrNull()
                        syncStateDao.upsert(state.copy(trackingStartedMs = mergedTracking ?: state.trackingStartedMs))
                    }
                }
            }
        } finally {
            sqlite.close()
            tmp.delete()
        }

        rebuildDerived(System.currentTimeMillis())
        return importedEvents
    }

    private suspend fun importFromJson(text: String): Int {
        val root = JSONObject(text)
        val appsArr = root.optJSONArray("apps") ?: JSONArray()
        for (i in 0 until appsArr.length()) {
            val o = appsArr.getJSONObject(i)
            val pkg = o.getString("packageName")
            val existing = appDao.get(pkg)
            val incoming = AppEntity(
                packageName = pkg,
                label = o.optString("label", pkg),
                iconPath = existing?.iconPath ?: o.optString("iconPath", null),
                firstSeenMs = o.optLong("firstSeenMs", 0L),
                lastSeenMs = o.optLong("lastSeenMs", 0L),
                isInstalled = isInstalled(pkg),
                isUninstalledLegacy = o.optBoolean("isUninstalledLegacy", false) || !isInstalled(pkg)
            )
            if (existing == null) {
                appDao.upsert(incoming)
            } else {
                appDao.upsert(
                    existing.copy(
                        label = if (existing.label != existing.packageName) existing.label else incoming.label,
                        firstSeenMs = minOf(existing.firstSeenMs, incoming.firstSeenMs).takeIf { it > 0 }
                            ?: existing.firstSeenMs,
                        lastSeenMs = maxOf(existing.lastSeenMs, incoming.lastSeenMs),
                        isUninstalledLegacy = existing.isUninstalledLegacy || incoming.isUninstalledLegacy,
                        iconPath = existing.iconPath ?: incoming.iconPath
                    )
                )
            }
        }

        val eventsArr = root.optJSONArray("events") ?: JSONArray()
        val batch = mutableListOf<UsageEventEntity>()
        for (i in 0 until eventsArr.length()) {
            val o = eventsArr.getJSONObject(i)
            val pkg = o.optString("packageName", "")
            if (pkg.isBlank()) continue
            val type = o.optInt("eventType", 0)
            val ts = o.optLong("timestampMs", 0L)
            if (ts <= 0L) continue
            val className = if (o.isNull("className")) null else o.optString("className", null)
            val dedupe = o.optString("dedupeKey", "$pkg|$type|$ts|${className.orEmpty()}")
            batch.add(
                UsageEventEntity(
                    packageName = pkg,
                    className = className,
                    eventType = type,
                    timestampMs = ts,
                    dedupeKey = dedupe
                )
            )
            if (batch.size >= 1000) {
                eventDao.insertAll(batch.toList())
                batch.clear()
            }
        }
        if (batch.isNotEmpty()) eventDao.insertAll(batch)

        val legacyArr = root.optJSONArray("legacyDailyUsage") ?: JSONArray()
        val legacyRows = mutableListOf<LegacyDailyUsageEntity>()
        for (i in 0 until legacyArr.length()) {
            val o = legacyArr.getJSONObject(i)
            legacyRows.add(
                LegacyDailyUsageEntity(
                    packageName = o.getString("packageName"),
                    dateLocal = o.getString("dateLocal"),
                    totalMs = o.getLong("totalMs"),
                    importedAtMs = o.optLong("importedAtMs", System.currentTimeMillis())
                )
            )
        }
        if (legacyRows.isNotEmpty()) legacyDao.insertAll(legacyRows)

        val state = syncStateDao.get() ?: SyncStateEntity(
            id = 1,
            trackingStartedMs = null,
            lastSyncMs = null,
            lastEventCursorMs = null,
            lastImportedAggregatedUntilMs = null
        )
        val importedTracking = if (root.isNull("trackingStartedMs")) null else root.optLong("trackingStartedMs")
        val mergedTracking = listOfNotNull(state.trackingStartedMs, importedTracking).minOrNull()
        syncStateDao.upsert(state.copy(trackingStartedMs = mergedTracking ?: state.trackingStartedMs))

        rebuildDerived(System.currentTimeMillis())
        return eventsArr.length()
    }

    private fun tableExists(db: android.database.sqlite.SQLiteDatabase, name: String): Boolean {
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name)).use { c ->
            return c.moveToFirst()
        }
    }

    private fun android.database.Cursor.getStringOrNullSafe(index: Int): String? {
        return if (isNull(index)) null else getString(index)
    }

    suspend fun getTrackingStartedMs(): Long? = withContext(Dispatchers.IO) {
        val eventMin = eventDao.minTimestamp()
        val legacyMin = legacyDao.getAll().minOfOrNull { row ->
            runCatching {
                java.time.LocalDate.parse(row.dateLocal)
                    .atStartOfDay(java.time.ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            }.getOrNull() ?: Long.MAX_VALUE
        }?.takeIf { it != Long.MAX_VALUE }
        val appMin = db.appDao().getAllApps().minOfOrNull { it.firstSeenMs }?.takeIf { it > 0L }
        listOfNotNull(eventMin, legacyMin, appMin).minOrNull()
    }

    suspend fun getLastSyncMs(): Long? = withContext(Dispatchers.IO) {
        syncStateDao.get()?.lastSyncMs
    }
}

data class SyncResult(
    val ok: Boolean,
    val error: String?,
    val insertedEvents: Int
)

data class DailyDisplayRow(
    val dateLocal: String,
    val totalMs: Long,
    val isEstimated: Boolean
)

private data class RawEvent(
    val packageName: String,
    val className: String?,
    val eventType: Int,
    val timestampMs: Long
)
