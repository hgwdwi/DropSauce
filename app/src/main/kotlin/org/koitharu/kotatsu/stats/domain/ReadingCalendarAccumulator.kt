package org.koitharu.kotatsu.stats.domain

import java.time.LocalDate
import java.time.ZoneId

/** Accumulates pages of intervals ordered by start; retains only per-day totals and one frontier. */
internal class ReadingCalendarAccumulator(
    private val firstDay: LocalDate,
    private val lastDay: LocalDate,
    private val zone: ZoneId,
    private val nowMillis: Long,
) {
    private val emptyDays = ReadingCalendar.aggregate(emptyList(), firstDay, lastDay, zone, nowMillis)
    private val totals = LongArray(emptyDays.size)
    private val windowStart = firstDay.atStartOfDay(zone).toInstant().toEpochMilli()
    private val windowEnd = minOf(lastDay.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), nowMillis)
    private var frontier = windowStart
    private var previousStart = Long.MIN_VALUE

    fun addPage(intervals: List<ReadingInterval>) {
        val disjoint = ArrayList<ReadingInterval>(intervals.size)
        for (row in intervals) {
            require(row.startMillis >= previousStart) { "Calendar intervals must be sorted" }
            previousStart = row.startMillis
            if (row.startMillis < 0 || row.durationMillis <= 0) continue
            val safeEnd = row.startMillis + minOf(row.durationMillis, Long.MAX_VALUE - row.startMillis)
            val left = maxOf(frontier, row.startMillis)
            val right = minOf(windowEnd, safeEnd)
            if (left >= right) continue
            disjoint += ReadingInterval(left, right - left)
            frontier = right
        }
        if (disjoint.isNotEmpty()) {
            ReadingCalendar.aggregate(disjoint, firstDay, lastDay, zone, nowMillis)
                .forEachIndexed { index, day -> totals[index] += day.durationMillis }
        }
    }

    fun result(): List<ReadingDay> =
        emptyDays.mapIndexed { index, day -> day.copy(durationMillis = totals[index]) }
}
