package org.koitharu.kotatsu.reader.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderPreloadOrderTest {

    @Test
    fun forwardMotionPrioritizesHigherPageIndices() {
        assertEquals(
            listOf(3, 4, 5, 2, 1, 0),
            ReaderPreloadOrder.indices(6, 3, ReaderScrollDirection.FORWARD),
        )
    }

    @Test
    fun backwardMotionPrioritizesLowerPageIndices() {
        assertEquals(
            listOf(3, 2, 1, 0, 4, 5),
            ReaderPreloadOrder.indices(6, 3, ReaderScrollDirection.BACKWARD),
        )
    }

    @Test
    fun idleMotionPreservesTheExistingNearbyPageOrder() {
        assertEquals(
            listOf(3, 2, 4, 5),
            ReaderPreloadOrder.indices(6, 3, ReaderScrollDirection.IDLE),
        )
    }

    @Test
    fun invalidPositionsReturnAnEmptyOrder() {
        assertTrue(ReaderPreloadOrder.indices(0, 0, ReaderScrollDirection.FORWARD).isEmpty())
        assertTrue(ReaderPreloadOrder.indices(4, 4, ReaderScrollDirection.FORWARD).isEmpty())
    }
}
