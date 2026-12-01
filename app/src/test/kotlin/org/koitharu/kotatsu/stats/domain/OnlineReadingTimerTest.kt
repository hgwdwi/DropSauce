package org.koitharu.kotatsu.stats.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnlineReadingTimerTest {
    @Test fun monotonicElapsedTimeAnchorsToWallStart() {
        val timer = OnlineReadingTimer()
        timer.begin(1_000_000L, 500L)
        assertEquals(ReadingInterval(1_000_000L, 30_000L), timer.finish(1_030_000L, 30_500L))
        assertNull(timer.finish(1_031_000L, 31_500L))
    }

    @Test fun rejectsVeryShortOrUnexpectedlyDelayedSegments() {
        val timer = OnlineReadingTimer()
        timer.begin(1_000_000L, 500L)
        assertNull(timer.finish(1_000_999L, 1_499L))
        timer.begin(1_000_000L, 500L)
        assertNull(timer.finish(1_090_001L, 90_501L))
    }

    @Test fun rejectsClockChangesAndBackwardElapsedTime() {
        val timer = OnlineReadingTimer()
        timer.begin(1_000_000L, 500L)
        assertNull(timer.finish(1_040_000L, 30_500L))
        timer.begin(1_000_000L, 500L)
        assertNull(timer.finish(999_000L, 30_500L))
        timer.begin(1_000_000L, 500L)
        assertNull(timer.finish(1_001_000L, 400L))
    }

    @Test fun independentSegmentsDoNotIncludePauseGap() {
        val timer = OnlineReadingTimer()
        timer.begin(1_000_000L, 500L)
        assertEquals(ReadingInterval(1_000_000L, 5_000L), timer.finish(1_005_000L, 5_500L))
        timer.begin(1_065_000L, 65_500L)
        assertEquals(ReadingInterval(1_065_000L, 2_000L), timer.finish(1_067_000L, 67_500L))
    }
}
