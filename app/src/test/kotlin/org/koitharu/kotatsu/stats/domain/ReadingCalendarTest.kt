package org.koitharu.kotatsu.stats.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReadingCalendarTest {
    private val utc = ZoneId.of("UTC")
    private val day = LocalDate.of(2026, 12, 1)
    private val minute = 60_000L

    private fun start(date: LocalDate, zone: ZoneId = utc): Long =
        date.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test fun midnightAndOverlapsAreAllocatedWithoutDoubleCounting() {
        val midnight = start(day)
        val rows = listOf(
            ReadingInterval(midnight - 10 * minute, 30 * minute),
            ReadingInterval(midnight + 5 * minute, 30 * minute),
            ReadingInterval(midnight + 35 * minute, 5 * minute),
        )
        val result = ReadingCalendar.aggregate(rows, day.minusDays(1), day, utc, midnight + 60 * minute)
        assertEquals(listOf(10 * minute, 40 * minute), result.map { it.durationMillis })
    }

    @Test fun nowClipsFutureAndInvalidIntervals() {
        val midnight = start(day)
        val rows = listOf(
            ReadingInterval(midnight, Long.MAX_VALUE),
            ReadingInterval(midnight + 60 * minute, minute),
            ReadingInterval(midnight, -minute),
            ReadingInterval(-1, Long.MAX_VALUE),
        )
        val result = ReadingCalendar.aggregate(rows, day, day.plusDays(1), utc, midnight + 25 * minute)
        assertEquals(listOf(25 * minute, 0L), result.map { it.durationMillis })
    }

    @Test fun springAndAutumnDayLengthsAreNotFixedAt24Hours() {
        val zone = ZoneId.of("America/New_York")
        for ((date, hours) in listOf(LocalDate.of(2026, 3, 8) to 23, LocalDate.of(2026, 11, 1) to 25)) {
            val from = start(date, zone)
            val until = start(date.plusDays(1), zone)
            val result = ReadingCalendar.aggregate(
                listOf(ReadingInterval(from, until - from)), date, date, zone, until,
            )
            assertEquals(hours * 60 * minute, result.single().durationMillis)
        }
    }

    @Test fun skippedCivilDateHasZeroDuration() {
        val zone = ZoneId.of("Pacific/Apia")
        val first = LocalDate.of(2011, 12, 29)
        val last = first.plusDays(2)
        val from = start(first, zone)
        val until = start(last.plusDays(1), zone)
        val result = ReadingCalendar.aggregate(
            listOf(ReadingInterval(from, until - from)), first, last, zone, until,
        )
        assertEquals(listOf(1440 * minute, 0L, 1440 * minute), result.map { it.durationMillis })
    }

    @Test fun emptyCalendarAndExactGoalThreshold() {
        val result = ReadingCalendar.aggregate(emptyList(), day, day, utc, start(day))
        assertEquals(0L, result.single().durationMillis)
        assertFalse(ReadingCalendar.goalReached(30 * minute - 1, 30))
        assertTrue(ReadingCalendar.goalReached(30 * minute, 30))
        assertFalse(ReadingCalendar.goalReached(30 * minute, 0))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOversizedDateRange() {
        ReadingCalendar.aggregate(emptyList(), day, day.plusDays(366), utc, start(day))
    }
}
