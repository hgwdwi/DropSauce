package org.koitharu.kotatsu.stats.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class ReadingCalendarAccumulatorTest {
    private val zone = ZoneId.of("UTC")
    private val date = LocalDate.of(2026, 12, 1)
    private val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    private val minute = 60_000L

    @Test fun pagesPreserveUnionAcrossOverlappingAndEqualStarts() {
        val rows = listOf(
            ReadingInterval(start - 5 * minute, 10 * minute),
            ReadingInterval(start, 20 * minute),
            ReadingInterval(start, 30 * minute),
            ReadingInterval(start + 15 * minute, 5 * minute),
            ReadingInterval(start + 40 * minute, 10 * minute),
        )
        val accumulator = ReadingCalendarAccumulator(date, date, zone, start + 45 * minute)
        rows.chunked(2).forEach(accumulator::addPage)
        assertEquals(35 * minute, accumulator.result().single().durationMillis)
        assertEquals(
            ReadingCalendar.aggregate(rows, date, date, zone, start + 45 * minute),
            accumulator.result(),
        )
    }

    @Test fun pagesMatchUnpagedCalendarOverMidnightAndDst() {
        val zone = ZoneId.of("America/New_York")
        val first = LocalDate.of(2026, 11, 1)
        val midnight = first.atStartOfDay(zone).toInstant().toEpochMilli()
        val next = first.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val rows = listOf(
            ReadingInterval(midnight - minute, 2 * minute),
            ReadingInterval(midnight, next - midnight + minute),
            ReadingInterval(next - minute, 3 * minute),
        )
        val now = next + 10 * minute
        val accumulator = ReadingCalendarAccumulator(first, first.plusDays(1), zone, now)
        rows.forEach { accumulator.addPage(listOf(it)) }
        assertEquals(listOf(1500 * minute, 2 * minute), accumulator.result().map { it.durationMillis })
        assertEquals(ReadingCalendar.aggregate(rows, first, first.plusDays(1), zone, now), accumulator.result())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsOutOfOrderPages() {
        val accumulator = ReadingCalendarAccumulator(date, date, zone, start + 60 * minute)
        accumulator.addPage(listOf(ReadingInterval(start + minute, minute)))
        accumulator.addPage(listOf(ReadingInterval(start, minute)))
    }
}
