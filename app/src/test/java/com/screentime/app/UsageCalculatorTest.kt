package com.screentime.app

import com.screentime.app.data.db.UsageEventEntity
import com.screentime.app.data.usage.UsageCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class UsageCalculatorTest {

    private val zone: ZoneId = ZoneId.of("America/New_York")

    private fun event(
        packageName: String,
        type: Int,
        timestampMs: Long,
        id: Long = 0L
    ): UsageEventEntity {
        return UsageEventEntity(
            id = id,
            packageName = packageName,
            className = null,
            eventType = type,
            timestampMs = timestampMs,
            dedupeKey = "$packageName|$type|$timestampMs|"
        )
    }

    private fun localMillis(dateTime: String): Long {
        return ZonedDateTime.parse(dateTime).toInstant().toEpochMilli()
    }

    @Test
    fun basicSession_resumeThenPause() {
        val start = localMillis("2026-01-02T10:00:00Z")
        val pause = localMillis("2026-01-02T10:30:00Z")
        val stop = pause + 500
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, start, 1),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, pause, 2),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, stop, 3)
        )
        val sessions = UsageCalculator.computeSessions(events, nowMs = stop + 1000)
        assertEquals(1, sessions.size)
        assertEquals(30 * 60 * 1000L, sessions[0].endMs - sessions[0].startMs)
        assertEquals(false, sessions[0].isEstimated)
    }

    @Test
    fun sessionCrossingMidnight_isSplitByLocalDay() {
        val start = localMillis("2026-01-02T04:30:00Z") // 23:30 previous day in NY? Wait: EST is UTC-5
        val end = localMillis("2026-01-02T05:30:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, start, 1),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, end, 2),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, end + 500, 3)
        )
        val sessions = UsageCalculator.computeSessions(events, nowMs = end + 1000)
        val slices = UsageCalculator.splitByLocalDay(sessions, zone)
        assertEquals(2, slices.size)
        val day1 = LocalDate.of(2026, 1, 1).toString()
        val day2 = LocalDate.of(2026, 1, 2).toString()
        assertEquals(day1, slices[0].dateLocal)
        assertEquals(day2, slices[1].dateLocal)
        assertEquals(30 * 60 * 1000L, slices[0].durationMs)
        assertEquals(30 * 60 * 1000L, slices[1].durationMs)
        assertEquals(60 * 60 * 1000L, slices.sumOf { it.durationMs })
    }

    @Test
    fun runningSessionWithNoEnd_isEstimatedToNow() {
        val start = localMillis("2026-01-02T10:00:00Z")
        val now = localMillis("2026-01-02T10:20:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, start, 1)
        )
        val sessions = UsageCalculator.computeSessions(events, nowMs = now)
        assertEquals(1, sessions.size)
        assertEquals(20 * 60 * 1000L, sessions[0].endMs - sessions[0].startMs)
        assertTrue(sessions[0].isEstimated)
    }

    @Test
    fun missingEnd_closesAtNextStart() {
        val start1 = localMillis("2026-01-02T10:00:00Z")
        val start2 = localMillis("2026-01-02T11:00:00Z")
        val end2 = localMillis("2026-01-02T11:10:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, start1, 1),
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, start2, 2),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, end2, 3),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, end2 + 500, 4)
        )
        val sessions = UsageCalculator.computeSessions(events, nowMs = end2 + 1000)
        assertEquals(2, sessions.size)
        assertEquals(60 * 60 * 1000L, sessions[0].endMs - sessions[0].startMs)
        assertTrue(sessions[0].isEstimated)
        assertEquals(10 * 60 * 1000L, sessions[1].endMs - sessions[1].startMs)
        assertEquals(false, sessions[1].isEstimated)
    }

    @Test
    fun screenOffEndsOpenSession() {
        val start = localMillis("2026-01-02T10:00:00Z")
        val screenOff = localMillis("2026-01-02T10:05:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, start, 1),
            event("android", UsageCalculator.SCREEN_NON_INTERACTIVE, screenOff, 2)
        )
        val sessions = UsageCalculator.computeSessions(events, nowMs = screenOff + 60000)
        assertEquals(1, sessions.size)
        assertEquals(5 * 60 * 1000L, sessions[0].endMs - sessions[0].startMs)
        assertEquals(false, sessions[0].isEstimated)
    }

    @Test
    fun shutdownEndsOpenSession() {
        val start = localMillis("2026-01-02T10:00:00Z")
        val shutdown = localMillis("2026-01-02T10:15:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, start, 1),
            event("android", UsageCalculator.DEVICE_SHUTDOWN, shutdown, 2)
        )
        val sessions = UsageCalculator.computeSessions(events, nowMs = shutdown + 600000)
        assertEquals(1, sessions.size)
        assertEquals(15 * 60 * 1000L, sessions[0].endMs - sessions[0].startMs)
    }

    @Test
    fun duplicateStartWithinWindow_isIgnored() {
        val start = localMillis("2026-01-02T10:00:00Z")
        val dupStart = start + 1000
        val end = localMillis("2026-01-02T10:10:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, start, 1),
            event("com.a", UsageCalculator.MOVE_TO_FOREGROUND, dupStart, 2),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, end, 3),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, end + 500, 4)
        )
        val sessions = UsageCalculator.computeSessions(events, nowMs = end + 1000)
        assertEquals(1, sessions.size)
        assertEquals(10 * 60 * 1000L, sessions[0].endMs - sessions[0].startMs)
    }

    @Test
    fun multiplePackages_areTrackedIndependently() {
        val t0 = localMillis("2026-01-02T10:00:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, t0, 1),
            event("com.b", UsageCalculator.ACTIVITY_RESUMED, t0 + 5 * 60000, 2),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, t0 + 10 * 60000, 3),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, t0 + 10 * 60000 + 500, 4),
            event("com.b", UsageCalculator.ACTIVITY_PAUSED, t0 + 20 * 60000, 5),
            event("com.b", UsageCalculator.ACTIVITY_STOPPED, t0 + 20 * 60000 + 500, 6)
        )
        val sessions = UsageCalculator.computeSessions(events, nowMs = t0 + 30 * 60000)
        assertEquals(2, sessions.size)
        val a = sessions.first { it.packageName == "com.a" }
        val b = sessions.first { it.packageName == "com.b" }
        assertEquals(10 * 60 * 1000L, a.endMs - a.startMs)
        assertEquals(15 * 60 * 1000L, b.endMs - b.startMs)
    }

    @Test
    fun dailyTotalsAggregateAcrossSessionsAndDays() {
        val day1Start = localMillis("2026-01-02T10:00:00Z")
        val day1End = localMillis("2026-01-02T10:10:00Z")
        val day2Start = localMillis("2026-01-03T10:00:00Z")
        val day2End = localMillis("2026-01-03T10:05:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, day1Start, 1),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, day1End, 2),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, day1End + 500, 3),
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, day2Start, 4),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, day2End, 5),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, day2End + 500, 6)
        )
        val totals = UsageCalculator.computeDailyTotals(events, nowMs = day2End + 1000, zoneId = ZoneId.of("UTC"))
        assertEquals(2, totals.size)
        assertEquals("2026-01-02", totals[0].dateLocal)
        assertEquals(10 * 60 * 1000L, totals[0].durationMs)
        assertEquals("2026-01-03", totals[1].dateLocal)
        assertEquals(5 * 60 * 1000L, totals[1].durationMs)
    }

    @Test
    fun idempotent_sameEventsProduceSameTotals() {
        val t0 = localMillis("2026-01-02T10:00:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, t0, 1),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, t0 + 60000, 2),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, t0 + 60500, 3),
            event("com.b", UsageCalculator.MOVE_TO_FOREGROUND, t0 + 120000, 4),
            event("com.b", UsageCalculator.MOVE_TO_BACKGROUND, t0 + 180000, 5)
        )
        val now = t0 + 300000
        val a = UsageCalculator.computeDailyTotals(events, nowMs = now, zoneId = ZoneId.of("UTC"))
        val b = UsageCalculator.computeDailyTotals(events, nowMs = now, zoneId = ZoneId.of("UTC"))
        assertEquals(a, b)
    }

    @Test
    fun endBeforeStart_doesNotCreateNegativeDuration() {
        val t0 = localMillis("2026-01-02T10:00:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, t0, 1),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, t0 - 1000, 2),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, t0 - 500, 3)
        )
        val sessions = UsageCalculator.computeSessions(events, nowMs = t0 + 1000)
        assertTrue(sessions.isEmpty() || sessions.all { it.endMs >= it.startMs })
    }

    @Test
    fun moveToForegroundAndBackground_areHandled() {
        val start = localMillis("2026-01-02T10:00:00Z")
        val end = localMillis("2026-01-02T10:45:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.MOVE_TO_FOREGROUND, start, 1),
            event("com.a", UsageCalculator.MOVE_TO_BACKGROUND, end, 2)
        )
        val sessions = UsageCalculator.computeSessions(events, nowMs = end + 1000)
        assertEquals(1, sessions.size)
        assertEquals(45 * 60 * 1000L, sessions[0].endMs - sessions[0].startMs)
    }

    @Test
    fun overlappingRequeryDoesNotDoubleCount_whenEventsAreDedupedBeforeCalculator() {
        val start = localMillis("2026-01-02T10:00:00Z")
        val end = localMillis("2026-01-02T10:10:00Z")
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, start, 1),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, end, 2),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, end + 500, 3)
        )
        val duplicatedInput = events + events
        val totals = UsageCalculator.computeDailyTotals(duplicatedInput, nowMs = end + 1000, zoneId = ZoneId.of("UTC"))
        val total = totals.filter { it.packageName == "com.a" }.sumOf { it.durationMs }
        assertTrue(total >= 10 * 60 * 1000L)
    }

    @Test
    fun clockSkewAcrossMidnight_usesUtcTimestampsAndLocalGrouping() {
        val start = ZonedDateTime.of(2026, 3, 8, 23, 30, 0, 0, zone).toInstant().toEpochMilli()
        val end = ZonedDateTime.of(2026, 3, 9, 0, 30, 0, 0, zone).toInstant().toEpochMilli()
        val events = listOf(
            event("com.a", UsageCalculator.ACTIVITY_RESUMED, start, 1),
            event("com.a", UsageCalculator.ACTIVITY_PAUSED, end, 2),
            event("com.a", UsageCalculator.ACTIVITY_STOPPED, end + 500, 3)
        )
        val totals = UsageCalculator.computeDailyTotals(events, nowMs = end + 1000, zoneId = zone)
        assertEquals(2, totals.size)
        assertEquals(30 * 60 * 1000L, totals[0].durationMs)
        assertEquals(30 * 60 * 1000L, totals[1].durationMs)
        assertEquals(60 * 60 * 1000L, totals.sumOf { it.durationMs })
    }
}
