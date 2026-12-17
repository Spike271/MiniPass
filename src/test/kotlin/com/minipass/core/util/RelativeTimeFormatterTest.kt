package com.minipass.core.util

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class RelativeTimeFormatterTest {
    private val ist = TimeZone.of("UTC+05:30")

    private fun fixedClock(isoUtc: String): Clock = object : Clock {
        override fun now(): Instant = Instant.parse(isoUtc)
    }

    @Test
    fun freshSqliteUtcTimestampIsJustNowEvenInNonUtcTimezone() {
        val formatted = RelativeTimeFormatter.format(
            rawSqliteTimestamp = "2026-12-14 14:45:00",
            clock = fixedClock("2026-12-14T14:45:20Z"),
            displayTimeZone = ist,
        )
        assertEquals("Just now", formatted)
    }

    @Test
    fun formatsMinutesAndHoursRelativeToUtc() {
        assertEquals(
            "12m ago",
            RelativeTimeFormatter.format(
                rawSqliteTimestamp = "2026-12-14 14:33:00",
                clock = fixedClock("2026-12-14T14:45:00Z"),
                displayTimeZone = ist,
            ),
        )
        assertEquals(
            "3h ago",
            RelativeTimeFormatter.format(
                rawSqliteTimestamp = "2026-12-14 11:45:00",
                clock = fixedClock("2026-12-14T14:45:00Z"),
                displayTimeZone = ist,
            ),
        )
    }

    @Test
    fun olderTimestampsConvertFromUtcToDisplayTimezone() {
        // 2026-12-10 20:00:00 UTC == 2026-12-11 01:30 in UTC+05:30
        val formatted = RelativeTimeFormatter.format(
            rawSqliteTimestamp = "2026-12-10 20:00:00",
            clock = fixedClock("2026-12-14T14:45:00Z"),
            displayTimeZone = ist,
        )
        assertEquals("Dec 11, 2026, 01:30", formatted)
    }

    @Test
    fun blankAndMalformedInputsFallbackGracefully() {
        assertEquals("Unknown", RelativeTimeFormatter.format(null))
        assertEquals("Unknown", RelativeTimeFormatter.format("   "))
        assertEquals("not-a-date", RelativeTimeFormatter.format("not-a-date"))
    }
}
