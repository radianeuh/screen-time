package com.screentime.app.data.usage

import com.screentime.app.data.db.UsageEventEntity
import java.time.Instant
import java.time.ZoneId

data class UsageSession(
    val packageName: String,
    val startMs: Long,
    val endMs: Long,
    val isEstimated: Boolean
)

data class DailySlice(
    val packageName: String,
    val dateLocal: String,
    val durationMs: Long,
    val isEstimated: Boolean
)

object UsageCalculator {
    const val MOVE_TO_FOREGROUND = 1
    const val MOVE_TO_BACKGROUND = 2
    const val ACTIVITY_RESUMED = 7
    const val ACTIVITY_PAUSED = 8
    const val ACTIVITY_STOPPED = 23
    const val SCREEN_NON_INTERACTIVE = 16
    const val DEVICE_SHUTDOWN = 26

    private val START_TYPES = setOf(MOVE_TO_FOREGROUND, ACTIVITY_RESUMED)
    private val END_TYPES = setOf(MOVE_TO_BACKGROUND, ACTIVITY_PAUSED, ACTIVITY_STOPPED)
    private val GLOBAL_END_TYPES = setOf(SCREEN_NON_INTERACTIVE, DEVICE_SHUTDOWN)

    private const val MAX_EXPLICIT_SESSION_MS = 24L * 60L * 60L * 1000L
    private const val MAX_INFERRED_SESSION_MS = 12L * 60L * 60L * 1000L
    private const val DUPLICATE_START_WINDOW_MS = 5_000L

    fun computeSessions(
        events: List<UsageEventEntity>,
        nowMs: Long,
        maxInferredEndMs: Long = nowMs
    ): List<UsageSession> {
        val sorted = events
            .filter { it.timestampMs > 0L }
            .sortedWith(compareBy<UsageEventEntity> { it.timestampMs }.thenBy { it.id })
        val open = mutableMapOf<String, Long>()
        val result = mutableListOf<UsageSession>()

        fun closePackage(pkg: String, endMs: Long, estimated: Boolean, maxMs: Long) {
            val start = open.remove(pkg) ?: return
            val rawEnd = if (endMs >= start) endMs else start
            val cappedEnd = minOf(rawEnd, start + maxMs)
            val duration = (cappedEnd - start).coerceAtLeast(0L)
            val isEstimated = estimated || cappedEnd != rawEnd
            if (duration > 0L) {
                result.add(
                    UsageSession(
                        packageName = pkg,
                        startMs = start,
                        endMs = start + duration,
                        isEstimated = isEstimated
                    )
                )
            }
        }

        fun closeAll(endMs: Long, estimated: Boolean, maxMs: Long) {
            val keys = open.keys.toList()
            for (pkg in keys) {
                closePackage(pkg, endMs, estimated, maxMs)
            }
        }

        fun isTransientPause(packageName: String, index: Int): Boolean {
            val pauseTs = sorted[index].timestampMs
            val limitTs = pauseTs + 30L * 60L * 1000L
            for (j in (index + 1) until sorted.size) {
                val next = sorted[j]
                if (next.timestampMs > limitTs) return false
                if (next.packageName != packageName) continue
                when (next.eventType) {
                    in START_TYPES -> return true
                    ACTIVITY_STOPPED, MOVE_TO_BACKGROUND -> return false
                }
            }
            return false
        }

        for (i in sorted.indices) {
            val event = sorted[i]
            val pkg = event.packageName
            val ts = event.timestampMs
            when (event.eventType) {
                in START_TYPES -> {
                    val existingStart = open[pkg]
                    if (existingStart == null) {
                        open[pkg] = ts
                    } else {
                        val gap = ts - existingStart
                        if (gap > DUPLICATE_START_WINDOW_MS) {
                            closePackage(pkg, ts, estimated = true, maxMs = MAX_INFERRED_SESSION_MS)
                            open[pkg] = ts
                        }
                    }
                }
                ACTIVITY_PAUSED -> {
                    if (open.containsKey(pkg) && !isTransientPause(pkg, i)) {
                        closePackage(pkg, ts, estimated = false, maxMs = MAX_EXPLICIT_SESSION_MS)
                    }
                }
                MOVE_TO_BACKGROUND, ACTIVITY_STOPPED -> {
                    if (open.containsKey(pkg)) {
                        closePackage(pkg, ts, estimated = false, maxMs = MAX_EXPLICIT_SESSION_MS)
                    }
                }
                in GLOBAL_END_TYPES -> {
                    closeAll(ts, estimated = false, maxMs = MAX_EXPLICIT_SESSION_MS)
                }
            }
        }

        val endForOpen = maxInferredEndMs.coerceAtLeast(sorted.lastOrNull()?.timestampMs ?: 0L)
        val keys = open.keys.toList()
        for (pkg in keys) {
            closePackage(pkg, minOf(endForOpen, nowMs), estimated = true, maxMs = MAX_INFERRED_SESSION_MS)
        }

        return result.sortedWith(compareBy<UsageSession> { it.startMs }.thenBy { it.packageName })
    }

    fun splitByLocalDay(
        sessions: List<UsageSession>,
        zoneId: ZoneId
    ): List<DailySlice> {
        val slices = mutableListOf<DailySlice>()
        for (session in sessions) {
            if (session.endMs <= session.startMs) continue
            var cursor = session.startMs
            while (cursor < session.endMs) {
                val localDate = Instant.ofEpochMilli(cursor).atZone(zoneId).toLocalDate()
                val nextMidnight = localDate.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
                val sliceEnd = minOf(session.endMs, nextMidnight)
                val duration = (sliceEnd - cursor).coerceAtLeast(0L)
                if (duration > 0L) {
                    slices.add(
                        DailySlice(
                            packageName = session.packageName,
                            dateLocal = localDate.toString(),
                            durationMs = duration,
                            isEstimated = session.isEstimated
                        )
                    )
                }
                cursor = sliceEnd
            }
        }
        return slices
    }

    fun aggregateDaily(slices: List<DailySlice>): List<DailySlice> {
        return slices
            .groupBy { it.packageName to it.dateLocal }
            .map { (key, items) ->
                DailySlice(
                    packageName = key.first,
                    dateLocal = key.second,
                    durationMs = items.sumOf { it.durationMs },
                    isEstimated = items.any { it.isEstimated }
                )
            }
            .sortedWith(compareBy<DailySlice> { it.packageName }.thenBy { it.dateLocal })
    }

    fun computeDailyTotals(
        events: List<UsageEventEntity>,
        nowMs: Long,
        zoneId: ZoneId
    ): List<DailySlice> {
        val sessions = computeSessions(events, nowMs)
        val slices = splitByLocalDay(sessions, zoneId)
        return aggregateDaily(slices)
    }
}
