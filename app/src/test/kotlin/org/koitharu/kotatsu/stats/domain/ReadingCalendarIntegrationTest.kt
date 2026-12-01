package org.koitharu.kotatsu.stats.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ReadingCalendarIntegrationTest {
    @Test fun timerIntervalsAndNativePagesShareOneCalendarGoalAcrossMidnight() {
        val zone = ZoneId.of("Asia/Tokyo")
        val day = LocalDate.of(2026, 11, 30)
        val midnight = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val timer = OnlineReadingTimer()
        timer.begin(midnight - 30_000, 1_000)
        val online = requireNotNull(timer.finish(midnight + 30_000, 61_000))
        // One native interval overlaps the online segment, and another extends it.
        val rows = listOf(ReadingInterval(midnight - 60_000, 90_000), online,
            ReadingInterval(midnight + 20_000, 80_000))
        val now = midnight + 60_000
        val accumulator = ReadingCalendarAccumulator(day, day.plusDays(1), zone, now)
        rows.forEach { accumulator.addPage(listOf(it)) }
        val result = accumulator.result()
        assertEquals(ReadingCalendar.aggregate(rows, day, day.plusDays(1), zone, now), result)
        assertEquals(listOf(60_000L, 60_000L), result.map { it.durationMillis })
        assertTrue(result.all { ReadingCalendar.goalReached(it.durationMillis, 1) })
        assertFalse(ReadingCalendar.goalReached(result.last().durationMillis, 2))
    }

    @Test fun discontinuousOnlineTimerCannotAddPhantomReadingTime() {
        val zone = ZoneId.of("UTC")
        val day = LocalDate.of(2026, 12, 1)
        val start = Instant.parse("2026-12-01T00:00:00Z").toEpochMilli()
        val timer = OnlineReadingTimer()
        timer.begin(start, 1_000)
        assertNull(timer.finish(start + 90_000, 2_000))
        assertNull(timer.finish(start + 1_000, 2_000))
        val accumulator = ReadingCalendarAccumulator(day, day, zone, start + 100_000)
        assertEquals(0L, accumulator.result().single().durationMillis)
    }
}
