package com.minipass.core.util

import kotlin.time.Clock
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

object RelativeTimeFormatter {
    fun format(
        rawSqliteTimestamp: String?,
        clock: Clock = Clock.System,
        displayTimeZone: TimeZone = TimeZone.currentSystemDefault(),
    ): String {
        if (rawSqliteTimestamp.isNullOrBlank()) return "Unknown"
        val parsedUtc = parseSqliteDateTime(rawSqliteTimestamp.trim()) ?: return rawSqliteTimestamp

        // SQLite CURRENT_TIMESTAMP always stores UTC ("YYYY-MM-DD HH:MM:SS").
        val instant = parsedUtc.toInstant(TimeZone.UTC)
        val diff = clock.now() - instant

        val seconds = diff.inWholeSeconds
        if (seconds in -5..59) return "Just now"
        val minutes = diff.inWholeMinutes
        if (minutes in 1..59) return "${minutes}m ago"
        val hours = diff.inWholeHours
        if (hours in 1..23) return "${hours}h ago"

        val local = instant.toLocalDateTime(displayTimeZone)
        val monthName = local.month.name.lowercase().replaceFirstChar(Char::uppercaseChar).take(3)
        val hh = local.hour.toString().padStart(2, '0')
        val mm = local.minute.toString().padStart(2, '0')
        return "$monthName ${local.day}, ${local.year}, $hh:$mm"
    }

    private fun parseSqliteDateTime(raw: String): LocalDateTime? = runCatching {
        val iso = if (raw.contains(' ')) raw.replace(' ', 'T') else raw
        LocalDateTime.parse(iso)
    }.getOrNull()
}
