package org.koitharu.kotatsu.reader.ui.pager.webtoon

import org.junit.Assert.assertEquals
import org.junit.Test

class WebtoonScrollVelocityTrackerTest {

    @Test
    fun estimatesSignedVelocityFromElapsedTime() {
        val tracker = WebtoonScrollVelocityTracker()

        assertEquals(0f, tracker.add(100, 1_000), 0.01f)
        assertEquals(2_000f, tracker.add(100, 1_050), 0.01f)
        assertEquals(-2_000f, tracker.add(-100, 1_100), 0.01f)
    }

    @Test
    fun staleMovementStartsANewVelocitySample() {
        val tracker = WebtoonScrollVelocityTracker()

        tracker.add(100, 1_000)
        tracker.add(100, 1_050)
        assertEquals(100f * 1_000f / 350f, tracker.add(100, 1_400), 0.01f)
    }

    @Test
    fun resetClearsThePreviousSampleAndVelocity() {
        val tracker = WebtoonScrollVelocityTracker()

        tracker.add(100, 1_000)
        tracker.add(100, 1_050)
        tracker.reset()

        assertEquals(0f, tracker.velocityPixelsPerSecond, 0.01f)
        assertEquals(0f, tracker.add(100, 2_000), 0.01f)
    }
}
