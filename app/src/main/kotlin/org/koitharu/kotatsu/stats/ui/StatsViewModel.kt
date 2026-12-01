package org.koitharu.kotatsu.stats.ui

import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.model.FavouriteCategory
import org.koitharu.kotatsu.core.ui.BaseViewModel
import org.koitharu.kotatsu.core.ui.util.ReversibleAction
import org.koitharu.kotatsu.core.util.ext.MutableEventFlow
import org.koitharu.kotatsu.core.util.ext.call
import org.koitharu.kotatsu.favourites.domain.FavouritesRepository
import org.koitharu.kotatsu.stats.data.StatsRepository
import org.koitharu.kotatsu.stats.domain.ReadingStats
import org.koitharu.kotatsu.stats.domain.StatsPeriod
import javax.inject.Inject

@HiltViewModel
class StatsViewModel @Inject constructor(
	private val repository: StatsRepository,
	favouritesRepository: FavouritesRepository,
) : BaseViewModel() {

	val period = MutableStateFlow(StatsPeriod.ALL)
	val selectedCategories = MutableStateFlow<Set<Long>>(emptySet())
	val onActionDone = MutableEventFlow<ReversibleAction>()
	val favoriteCategories = favouritesRepository.observeCategories()

	val stats = MutableStateFlow(ReadingStats())

	internal val calendar = MutableStateFlow(ReadingCalendarUiState())
	internal val goal = MutableStateFlow(ReadingGoalUiState(repository.getReadingGoalMinutes()))
	private var calendarJob: Job? = null
	private val clearing = MutableStateFlow(false)

	internal fun refreshCalendar(requestedMonth: YearMonth = calendar.value.month) {
		if (clearing.value) return
		val now = System.currentTimeMillis()
		val zone = ZoneId.systemDefault()
		val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
		val currentMonth = YearMonth.from(today)
		val month = requestedMonth.coerceIn(YearMonth.of(1970, 1), currentMonth)
		calendarJob?.cancel()
		calendar.value = ReadingCalendarUiState(month = month, today = today)
		calendarJob = launchJob {
			try {
				val result = withContext(Dispatchers.IO) {
					val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
					val week = repository.getReadingCalendar(monday, monday.plusDays(6), zone, now)
					val days = repository.getReadingCalendar(month.atDay(1), month.atEndOfMonth(), zone, now)
					ReadingCalendarUiState(
						month = month, today = today, days = days,
						todayMillis = week.firstOrNull { it.date == today }?.durationMillis ?: 0L,
						weekMillis = week.sumOf { it.durationMillis }, loading = false,
					)
				}
				calendar.value = result
			} catch (e: CancellationException) {
				throw e
			} catch (_: Exception) {
				calendar.value = ReadingCalendarUiState(month = month, today = today, loading = false, failed = true)
			}
		}
	}

	internal fun moveCalendarMonth(delta: Long) {
		require(delta in -1L..1L)
		refreshCalendar(calendar.value.month.plusMonths(delta))
	}

	internal fun saveReadingGoal(minutes: Int) {
		if (minutes !in 0..600 || goal.value.saving) return
		val previous = goal.value.minutes
		goal.value = ReadingGoalUiState(previous, saving = true)
		launchJob {
			val saved = try {
				repository.setReadingGoalMinutes(minutes)
			} catch (e: CancellationException) {
				throw e
			} catch (_: Exception) {
				false
			}
			goal.value = ReadingGoalUiState(if (saved) minutes else previous, failed = !saved)
		}
	}

	init {
		launchJob {
			combine(period, selectedCategories, clearing) { p, categories, isClearing ->
				Triple(p, categories, isClearing)
			}.collectLatest { (p, categories, isClearing) ->
				if (!isClearing) {
					val result = withLoading { withContext(Dispatchers.Default) { repository.getStatsSnapshot(p, categories) } }
					if (!clearing.value) stats.value = result
				}
			}
		}
	}

	fun toggleCategory(category: FavouriteCategory) {
		val snapshot = selectedCategories.value
		selectedCategories.value = if (category.id in snapshot) {
			snapshot - category.id
		} else {
			snapshot + category.id
		}
	}

	fun clearCategories() {
		selectedCategories.value = emptySet()
	}

	fun clearStats() {
		if (clearing.value) return
		clearing.value = true
		launchLoadingJob {
			try {
				calendarJob?.cancelAndJoin()
				calendar.value = calendar.value.copy(days = emptyList(), loading = true, failed = false)
				withContext(Dispatchers.IO) { repository.clearStats() }
				stats.value = ReadingStats(period = period.value)
				onActionDone.call(ReversibleAction(R.string.stats_cleared, null))
			} finally {
				clearing.value = false
				refreshCalendar()
			}
		}
	}
}
