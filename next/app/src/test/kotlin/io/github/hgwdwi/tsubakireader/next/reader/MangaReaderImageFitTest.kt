package io.github.hgwdwi.tsubakireader.next.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class MangaReaderImageFitTest {
    @Test fun tallImageFitsScreenOrWidthWithoutChangingAspectRatio() {
        assertEquals(0.4f, readerImageScale(MangaReaderImageFit.SCREEN, 1000, 2000, 600f, 800f), 0.0001f)
        assertEquals(0.6f, readerImageScale(MangaReaderImageFit.WIDTH, 1000, 2000, 600f, 800f), 0.0001f)
    }

    @Test fun originalModeDoesNotUpscaleSmallDecodedImages() {
        assertEquals(1f, readerImageScale(MangaReaderImageFit.ORIGINAL, 100, 200, 600f, 800f), 0.0001f)
        assertEquals(0.4f, readerImageScale(MangaReaderImageFit.ORIGINAL, 1000, 2000, 600f, 800f), 0.0001f)
    }

    @Test fun doublePageHalfViewportAndInvalidViewportAreHandled() {
        assertEquals(0.3f, readerImageScale(MangaReaderImageFit.WIDTH, 1000, 2000, 300f, 800f), 0.0001f)
        assertEquals(1f, readerImageScale(MangaReaderImageFit.SCREEN, 1000, 2000, 0f, 800f), 0.0001f)
        assertEquals(1f, readerImageScale(MangaReaderImageFit.WIDTH, 1000, 2000, Float.NaN, 800f), 0.0001f)
    }
}
