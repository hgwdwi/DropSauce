package org.koitharu.kotatsu.download.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadChapterIntegrityTest {
    @Test fun requiresAllExpectedPages() {
        assertTrue(DownloadChapterIntegrity.isComplete(10, 10))
        assertFalse(DownloadChapterIntegrity.isComplete(10, 9))
        assertFalse(DownloadChapterIntegrity.isComplete(10, 0))
    }

    @Test fun invalidOrEmptyCountsAreNotComplete() {
        assertFalse(DownloadChapterIntegrity.isComplete(0, 0))
        assertFalse(DownloadChapterIntegrity.isComplete(-1, -1))
        assertFalse(DownloadChapterIntegrity.isComplete(10, 11))
    }
}
