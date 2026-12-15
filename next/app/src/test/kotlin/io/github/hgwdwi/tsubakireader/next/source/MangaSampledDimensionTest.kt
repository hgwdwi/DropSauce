package io.github.hgwdwi.tsubakireader.next.source

import org.junit.Assert.assertEquals
import org.junit.Test

class MangaSampledDimensionTest {
    @Test fun oddDimensionsRoundUpConservatively() {
        assertEquals(2049, sampledDimensionUpperBound(4097, 2))
        assertEquals(1025, sampledDimensionUpperBound(4097, 4))
        assertEquals(4096, sampledDimensionUpperBound(8192, 2))
        assertEquals(1, sampledDimensionUpperBound(1, 8))
    }

    @Test fun arithmeticDoesNotOverflowAtIntLimit() {
        assertEquals(Int.MAX_VALUE, sampledDimensionUpperBound(Int.MAX_VALUE, 1))
        assertEquals(1073741824, sampledDimensionUpperBound(Int.MAX_VALUE, 2))
    }

    @Test fun exactAndNonExactSamplingNeverUnderestimate() {
        for (size in 1..10000) {
            for (sample in listOf(1, 2, 4, 8, 16, 32)) {
                val bound = sampledDimensionUpperBound(size, sample)
                assertEquals((size + sample - 1) / sample, bound)
            }
        }
    }
}
