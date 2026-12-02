package org.koitharu.kotatsu.legado

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicPrefetchPlanTest {

    @Test
    fun returnsPreviousPagesNearestFirstThenNextPagesNearestFirst() {
        assertEquals(
            listOf(4, 3, 6, 7),
            ComicPrefetchPlan.indices(
                currentIndex = 5,
                pageCount = 10,
                previousDepth = 2,
                nextDepth = 2,
            ),
        )
    }

    @Test
    fun clipsTargetsAtChapterBoundaries() {
        assertEquals(
            listOf(1, 2),
            ComicPrefetchPlan.indices(
                currentIndex = 0,
                pageCount = 3,
                previousDepth = 3,
                nextDepth = 3,
            ),
        )
        assertEquals(
            listOf(2, 1),
            ComicPrefetchPlan.indices(
                currentIndex = 2,
                pageCount = 3,
                previousDepth = 3,
                nextDepth = 3,
            ),
        )
    }

    @Test
    fun zeroDepthDisablesThatDirection() {
        assertEquals(
            listOf(3, 4),
            ComicPrefetchPlan.indices(
                currentIndex = 2,
                pageCount = 6,
                previousDepth = 0,
                nextDepth = 2,
            ),
        )
        assertTrue(
            ComicPrefetchPlan.indices(
                currentIndex = 2,
                pageCount = 6,
                previousDepth = 0,
                nextDepth = 0,
            ).isEmpty(),
        )
    }

    @Test
    fun depthCannotExceedThreePagesPerDirection() {
        try {
            ComicPrefetchPlan.indices(2, 8, 4, 0)
            throw AssertionError("Expected previous depth validation")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
        try {
            ComicPrefetchPlan.indices(2, 8, 0, 4)
            throw AssertionError("Expected next depth validation")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }

    @Test
    fun sequentialRunnerNeverHasMoreThanOneLoadInFlight() = runBlocking {
        var active = 0
        var maximumActive = 0
        val loaded = mutableListOf<Int>()

        ComicPrefetchPlan.runSequentially(listOf(2, 1, 3, 4)) { page ->
            active++
            maximumActive = maxOf(maximumActive, active)
            delay(5)
            loaded += page
            active--
        }

        assertEquals(listOf(2, 1, 3, 4), loaded)
        assertEquals(1, maximumActive)
        assertEquals(0, active)
    }
}
