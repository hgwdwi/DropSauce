package org.koitharu.kotatsu.reader.ui.epub

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException

class EpubReadLimitsTest {
    @Test fun boundedReaderPreservesExactBytesAndAcceptsUnknownSize() {
        val bytes = byteArrayOf(1, 2, 3, 4)
        assertArrayEquals(bytes, EpubReadLimits.read(ByteArrayInputStream(bytes), -1, 4))
        assertArrayEquals(bytes, EpubReadLimits.read(ByteArrayInputStream(bytes), 4, 4))
    }

    @Test fun rejectsBothDeclaredAndActualOversizedEntries() {
        assertThrows(IOException::class.java) {
            EpubReadLimits.read(ByteArrayInputStream(byteArrayOf(1)), 5, 4)
        }
        assertThrows(IOException::class.java) {
            EpubReadLimits.read(ByteArrayInputStream(ByteArray(5)), -1, 4)
        }
    }

    @Test fun samplingUsesPowerOfTwoAndRejectsInvalidDimensions() {
        assertEquals(1, EpubReadLimits.sampleSize(1000, 1000))
        assertEquals(2, EpubReadLimits.sampleSize(3000, 3000))
        assertEquals(8, EpubReadLimits.sampleSize(16000, 16000))
        assertNull(EpubReadLimits.sampleSize(0, 100))
        assertNull(EpubReadLimits.sampleSize(Int.MAX_VALUE, 100))
    }
}
