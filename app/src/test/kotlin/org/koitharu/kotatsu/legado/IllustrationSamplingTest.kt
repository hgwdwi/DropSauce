package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class IllustrationSamplingTest {
    @Test fun preservesSmallImagesAndRoundsUpNonDivisibleDimensions() {
        assertEquals(1, IllustrationSampling.sampleSize(1600, 1200))
        assertEquals(2, IllustrationSampling.sampleSize(1601, 1200))
        assertEquals(4, IllustrationSampling.sampleSize(3201, 1200))
        assertEquals(8, IllustrationSampling.sampleSize(8192, 1000))
        assertEquals(8, IllustrationSampling.sampleSize(1000, 8192))
    }

    @Test fun rejectsInvalidDimensionsAndPixelBudget() {
        for ((w, h) in listOf(0 to 100, 8193 to 1, 4096 to 4096, -1 to 1)) {
            assertTrue(runCatching { IllustrationSampling.sampleSize(w, h) }.isFailure)
        }
        assertEquals(4, IllustrationSampling.sampleSize(4000, 4000))
    }
}
