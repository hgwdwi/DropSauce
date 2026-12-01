package org.koitharu.kotatsu.stats.ui

import java.time.LocalDate
import java.time.YearMonth

/** Seven 48dp targets plus six 2dp gaps; large text uses the full-width date selector. */
internal object CalendarPresentation {
    const val MIN_GRID_WIDTH_DP = 348f
    const val MAX_GRID_FONT_SCALE = 1.3f

    fun useGrid(widthDp: Float, fontScale: Float): Boolean =
        widthDp.isFinite() && fontScale.isFinite() && widthDp >= MIN_GRID_WIDTH_DP &&
            fontScale > 0f && fontScale <= MAX_GRID_FONT_SCALE

    fun availableDates(month: YearMonth, today: LocalDate): List<LocalDate> =
        (1..month.lengthOfMonth()).map(month::atDay).filter { it <= today }

    fun initialDate(month: YearMonth, today: LocalDate): LocalDate? =
        availableDates(month, today).let { dates -> if (YearMonth.from(today) == month) dates.lastOrNull() else dates.firstOrNull() }
}
