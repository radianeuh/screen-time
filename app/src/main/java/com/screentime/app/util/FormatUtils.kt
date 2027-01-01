package com.screentime.app.util

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

object FormatUtils {
    private val dateTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm", Locale.getDefault())
    private val dateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("EEE, MMM d, yyyy", Locale.getDefault())

    fun formatDuration(ms: Long): String {
        val totalMinutes = TimeUnit.MILLISECONDS.toMinutes(ms.coerceAtLeast(0L))
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return when {
            hours > 0 -> "${hours}h ${minutes}m"
            totalMinutes > 0 -> "${minutes}m"
            ms > 0 -> "<1m"
            else -> "0m"
        }
    }

    fun formatDateTime(ms: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        return Instant.ofEpochMilli(ms).atZone(zoneId).format(dateTimeFormatter)
    }

    fun formatDate(dateIso: String): String {
        return try {
            val date = java.time.LocalDate.parse(dateIso)
            date.format(dateFormatter)
        } catch (_: Exception) {
            dateIso
        }
    }
}
