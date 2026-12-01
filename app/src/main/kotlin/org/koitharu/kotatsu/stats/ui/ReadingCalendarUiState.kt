package org.koitharu.kotatsu.stats.ui

import org.koitharu.kotatsu.stats.domain.ReadingDay
import java.time.LocalDate
import java.time.YearMonth

internal data class ReadingCalendarUiState(
    val month: YearMonth = YearMonth.now(),
    val today: LocalDate = LocalDate.now(),
    val days: List<ReadingDay> = emptyList(),
    val todayMillis: Long = 0L,
    val weekMillis: Long = 0L,
    val loading: Boolean = true,
    val failed: Boolean = false,
)

internal data class ReadingGoalUiState(
    val minutes: Int = 0,
    val saving: Boolean = false,
    val failed: Boolean = false,
)
