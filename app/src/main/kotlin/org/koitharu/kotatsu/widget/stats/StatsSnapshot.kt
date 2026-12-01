package org.koitharu.kotatsu.widget.stats

import android.content.Context
import org.koitharu.kotatsu.core.db.MangaDatabase
import org.koitharu.kotatsu.stats.data.calculateStreaks
import org.koitharu.kotatsu.stats.data.loadNativeReadingDays
import org.koitharu.kotatsu.stats.data.loadUnifiedReadingDays
import java.time.Instant
import java.time.ZoneId

data class StatsSnapshot(
	val todayMillis: Long,
	val weekMillis: Long,
	val streakDays: Int,
	val longestStreakDays: Int,
	val dailyMillis: LongArray,
	val todayBucket: Int,
) {
	val hasAny: Boolean get() = weekMillis > 0 || todayMillis > 0
}

suspend fun MangaDatabase.loadStatsSnapshot(context: Context? = null): StatsSnapshot {
	val now = System.currentTimeMillis()
	val zone = ZoneId.systemDefault()
	val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
	val todayBucket = today.dayOfWeek.value - 1
	val monday = today.minusDays(todayBucket.toLong())
	// Actual civil-day boundaries; share the calendar's overlap and history filtering policy.
	val days = if (context == null) loadNativeReadingDays(monday, monday.plusDays(6), zone, now)
		else loadUnifiedReadingDays(context, monday, monday.plusDays(6), zone, now)
	val daily = days.map { it.durationMillis }.toLongArray()
	// Preserve legacy all-time streak semantics, shared with the existing statistics screen.
	val (streak, longest) = calculateStreaks(getStatsDao().getSessions(0L, emptySet()), zone)
	return StatsSnapshot(
		todayMillis = daily[todayBucket],
		weekMillis = daily.sum(),
		streakDays = streak,
		longestStreakDays = longest,
		dailyMillis = daily,
		todayBucket = todayBucket,
	)
}
