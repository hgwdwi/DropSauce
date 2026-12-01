package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Test

class NativeScrollAccumulatorTest {
    @Test
    fun subpixelStepsAccumulateWithoutLosingDistance() {
        val accumulator = NativeScrollAccumulator()
        assertEquals(0, accumulator.advance(0.25f))
        assertEquals(0, accumulator.advance(0.25f))
        assertEquals(0, accumulator.advance(0.25f))
        assertEquals(1, accumulator.advance(0.25f))
        assertEquals(0, accumulator.advance(0.25f))
        assertEquals(2, accumulator.advance(1.75f))
    }

    @Test
    fun invalidInputDoesNotPoisonCarry() {
        val accumulator = NativeScrollAccumulator()
        assertEquals(0, accumulator.advance(0.5f))
        assertEquals(0, accumulator.advance(Float.NaN))
        assertEquals(0, accumulator.advance(-1f))
        assertEquals(1, accumulator.advance(0.5f))
    }
}
