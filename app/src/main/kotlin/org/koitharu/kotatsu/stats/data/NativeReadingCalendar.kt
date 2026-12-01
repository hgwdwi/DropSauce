package org.koitharu.kotatsu.stats.data

import androidx.room.withTransaction
import org.koitharu.kotatsu.core.db.MangaDatabase
import org.koitharu.kotatsu.stats.domain.ReadingCalendarAccumulator
import org.koitharu.kotatsu.stats.domain.ReadingDay
import org.koitharu.kotatsu.stats.domain.ReadingInterval
import java.time.LocalDate
import java.time.ZoneId

/**
 * Shared native calendar source for goal progress and widgets. Reads one consistent snapshot,
 * in bounded pages; does not retain all the raw rows in memory.
 */
internal suspend fun MangaDatabase.loadNativeReadingDays(
    firstDay: LocalDate,
    lastDay: LocalDate,
    zone: ZoneId,
    nowMillis: Long,
): List<ReadingDay> {
    val accumulator = ReadingCalendarAccumulator(firstDay, lastDay, zone, nowMillis)
    val from = firstDay.atStartOfDay(zone).toInstant().toEpochMilli().coerceAtLeast(0L)
    val until = minOf(lastDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), nowMillis)
    if (from >= until) return accumulator.result()
    withTransaction {
        var offset = 0L
        while (true) {
            val rows = getStatsDao().getCalendarDurationPage(from, until, PAGE_SIZE, offset)
            accumulator.addPage(rows.map { ReadingInterval(it.startedAt, it.duration) })
            if (rows.size < PAGE_SIZE) break
            offset += rows.size
        }
    }
    return accumulator.result()
}

private const val PAGE_SIZE = 1024
