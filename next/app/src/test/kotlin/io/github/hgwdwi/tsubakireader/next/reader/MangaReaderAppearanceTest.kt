package io.github.hgwdwi.tsubakireader.next.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class MangaReaderAppearanceTest {
    @Test fun brightnessIsBoundedAndInvalidValuesFallBack() {
        assertEquals(0.05f, normalizeReaderBrightness(-1f), 0f)
        assertEquals(0.05f, normalizeReaderBrightness(0f), 0f)
        assertEquals(0.37f, normalizeReaderBrightness(0.37f), 0f)
        assertEquals(1f, normalizeReaderBrightness(2f), 0f)
        assertEquals(0.5f, normalizeReaderBrightness(Float.NaN), 0f)
        assertEquals(0.5f, normalizeReaderBrightness(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0.5f, normalizeReaderBrightness(Float.NEGATIVE_INFINITY), 0f)
    }
}
