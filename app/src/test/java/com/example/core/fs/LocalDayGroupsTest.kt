package com.example.core.fs

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class LocalDayGroupsTest {
    private fun ms(time: String) = Instant.parse(time).toEpochMilli()

    @Test fun limaMidnightAndUnknownDates() {
        val before = ms("2026-12-28T04:59:59Z")
        val after = before + 1000
        val files = listOf(0L, after, before, after + 1)
        val zone = ZoneId.of("America/Lima")
        val groups = groupByLocalDay(files, zone, true) { it }
        assertEquals(listOf(LocalDate.parse("2026-12-28"), LocalDate.parse("2026-12-27"), null), groups.keys.toList())
        assertEquals(listOf(after + 1, after, before, 0L), groups.values.flatten())
        assertEquals(listOf(before, after, after + 1, 0L), groupByLocalDay(files, zone, false) { it }.values.flatten())
    }

    @Test fun daylightSavingAndStableTies() {
        val start = ms("2026-11-01T04:00:00Z")
        val end = ms("2026-11-02T04:59:59Z")
        val files = listOf("a" to start, "b" to end, "c" to end)
        val groups = groupByLocalDay(files, ZoneId.of("America/New_York"), true) { it.second }
        assertEquals(listOf("b", "c", "a"), groups.values.single().map { it.first })
    }
}
