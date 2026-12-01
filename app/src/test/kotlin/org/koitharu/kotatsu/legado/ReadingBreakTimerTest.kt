package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class ReadingBreakTimerTest {
    @Test fun supportedIntervalsAndDisabledMode() {
        assertEquals(listOf(0, 20, 30, 45, 60), ReadingBreakTimer.choices)
        assertEquals(0, ReadingBreakTimer.normalize(19))
        assertEquals(0L, ReadingBreakTimer.advance(1000, 1000, 0))
        assertFalse(ReadingBreakTimer.due(Long.MAX_VALUE, 0))
    }

    @Test fun boundedElapsedAndThreshold() {
        assertEquals(0L, ReadingBreakTimer.advance(-1, -1, 20))
        assertEquals(2000L, ReadingBreakTimer.advance(0, Long.MAX_VALUE, 20))
        assertEquals(1_200_000L, ReadingBreakTimer.advance(1_199_900, 1000, 20))
        assertFalse(ReadingBreakTimer.due(1_199_999, 20))
        assertTrue(ReadingBreakTimer.due(1_200_000, 20))
    }
}
