package org.koitharu.kotatsu.stats.ui

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class CalendarPresentationTest {
    @Test fun gridRequiresFullSizeTargetsAndOrdinaryFontScale() {
        assertFalse(CalendarPresentation.useGrid(347f, 1f))
        assertTrue(CalendarPresentation.useGrid(348f, 1.3f))
        assertFalse(CalendarPresentation.useGrid(480f, 1.31f))
        assertFalse(CalendarPresentation.useGrid(Float.POSITIVE_INFINITY, 1f))
        assertFalse(CalendarPresentation.useGrid(400f, Float.NaN))
        assertFalse(CalendarPresentation.useGrid(400f, 0f))
    }

    @Test fun availableDatesExcludeFutureDatesAndHandleLeapYears() {
        val today = LocalDate.of(2024, 2, 15)
        val current = YearMonth.from(today)
        assertEquals(15, CalendarPresentation.availableDates(current, today).size)
        assertEquals(today, CalendarPresentation.initialDate(current, today))
        assertEquals(29, CalendarPresentation.availableDates(current, today.plusMonths(1)).size)
        assertEquals(current.atDay(1), CalendarPresentation.initialDate(current, today.plusMonths(1)))
        assertTrue(CalendarPresentation.availableDates(current.plusMonths(1), today).isEmpty())
        assertNull(CalendarPresentation.initialDate(current.plusMonths(1), today))
    }
}
