package org.koitharu.kotatsu.stats.domain

import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Recorded elapsed wall-time interval; not proof of continuous attention. */
internal data class ReadingInterval(val startMillis: Long, val durationMillis: Long)

internal data class ReadingDay(val date: LocalDate, val durationMillis: Long)

/**
 * Calendar/goal totals use the union of elapsed intervals, preventing overlapping reader
 * sessions from counting twice. The existing per-title totals retain their original semantics.
 * Dates use actual local midnight boundaries, including DST and skipped civil dates.
 */
internal object ReadingCalendar {

    fun aggregate(
        intervals: Iterable<ReadingInterval>,
        firstDay: LocalDate,
        lastDay: LocalDate,
        zone: ZoneId,
        nowMillis: Long,
    ): List<ReadingDay> {
        val count = ChronoUnit.DAYS.between(firstDay, lastDay) + 1
        require(count in 1L..366L)
        val dates = List(count.toInt()) { firstDay.plusDays(it.toLong()) }
        val boundaries = LongArray(dates.size + 1) { i ->
            firstDay.plusDays(i.toLong()).atStartOfDay(zone).toInstant().toEpochMilli()
        }
        val start = boundaries.first()
        val end = minOf(boundaries.last(), nowMillis)
        val totals = LongArray(dates.size)
        if (end > start) {
            val clipped = intervals.mapNotNull { interval ->
                if (interval.durationMillis <= 0 || interval.startMillis < 0) return@mapNotNull null
                val safeEnd = interval.startMillis + minOf(interval.durationMillis, Long.MAX_VALUE - interval.startMillis)
                val left = maxOf(start, interval.startMillis)
                val right = minOf(end, safeEnd)
                if (left < right) left to right else null
            }.sortedBy { it.first }
            var mergedStart = start
            var mergedEnd = start
            var bucket = 0
            fun distribute(left: Long, right: Long) {
                while (bucket < totals.size && boundaries[bucket + 1] <= left) bucket++
                var cursor = bucket
                while (cursor < totals.size && boundaries[cursor] < right) {
                    val overlap = minOf(right, boundaries[cursor + 1]) - maxOf(left, boundaries[cursor])
                    if (overlap > 0) totals[cursor] += overlap
                    cursor++
                }
            }
            for ((left, right) in clipped) {
                if (left > mergedEnd) {
                    distribute(mergedStart, mergedEnd)
                    mergedStart = left
                    mergedEnd = right
                } else {
                    mergedEnd = maxOf(mergedEnd, right)
                }
            }
            distribute(mergedStart, mergedEnd)
        }
        return dates.mapIndexed { i, date -> ReadingDay(date, totals[i]) }
    }

    /** Zero disables the goal; comparison is in milliseconds, not rounded minutes. */
    fun goalReached(durationMillis: Long, goalMinutes: Int): Boolean {
        require(goalMinutes in 0..600)
        return goalMinutes > 0 && durationMillis >= goalMinutes * 60_000L
    }
}
