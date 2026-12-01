package org.koitharu.kotatsu.stats.data

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.core.db.MangaDatabase
import org.koitharu.kotatsu.stats.domain.ReadingCalendarAccumulator
import org.koitharu.kotatsu.stats.domain.ReadingDay
import org.koitharu.kotatsu.stats.domain.ReadingInterval
import java.time.LocalDate
import java.time.ZoneId

internal suspend fun MangaDatabase.loadNativeReadingDays(
    firstDay: LocalDate,
    lastDay: LocalDate,
    zone: ZoneId,
    nowMillis: Long,
): List<ReadingDay> = loadReadingDays(firstDay, lastDay, zone, nowMillis, emptyList())

/** Merge anonymous online intervals and native sessions before taking their union. */
internal suspend fun MangaDatabase.loadUnifiedReadingDays(
    context: Context,
    firstDay: LocalDate,
    lastDay: LocalDate,
    zone: ZoneId,
    nowMillis: Long,
): List<ReadingDay> {
    // Validate window before reading either database.
    ReadingCalendarAccumulator(firstDay, lastDay, zone, nowMillis)
    val from = firstDay.atStartOfDay(zone).toInstant().toEpochMilli().coerceAtLeast(0L)
    val until = minOf(lastDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), nowMillis)
    val online = withContext(Dispatchers.IO) { OnlineReadingStore(context).intervals(from, until) }
    return loadReadingDays(firstDay, lastDay, zone, nowMillis, online)
}

/** Native rows use one consistent Room transaction; online rows are a separate snapshot. */
private suspend fun MangaDatabase.loadReadingDays(
    firstDay: LocalDate,
    lastDay: LocalDate,
    zone: ZoneId,
    nowMillis: Long,
    online: List<ReadingInterval>,
): List<ReadingDay> {
    val accumulator = ReadingCalendarAccumulator(firstDay, lastDay, zone, nowMillis)
    val from = firstDay.atStartOfDay(zone).toInstant().toEpochMilli().coerceAtLeast(0L)
    val until = minOf(lastDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), nowMillis)
    if (from >= until) return accumulator.result()
    var onlineIndex = 0
    val batch = ArrayList<ReadingInterval>(PAGE_SIZE)
    fun add(row: ReadingInterval) {
        batch.add(row)
        if (batch.size == PAGE_SIZE) {
            accumulator.addPage(batch)
            batch.clear()
        }
    }
    withTransaction {
        var offset = 0L
        while (true) {
            val rows = getStatsDao().getCalendarDurationPage(from, until, PAGE_SIZE, offset)
            for (row in rows) {
                while (onlineIndex < online.size && online[onlineIndex].startMillis <= row.startedAt) {
                    add(online[onlineIndex++])
                }
                add(ReadingInterval(row.startedAt, row.duration))
            }
            if (rows.size < PAGE_SIZE) break
            offset += rows.size
        }
        while (onlineIndex < online.size) add(online[onlineIndex++])
        accumulator.addPage(batch)
    }
    return accumulator.result()
}

private const val PAGE_SIZE = 1024
