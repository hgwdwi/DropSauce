package org.koitharu.kotatsu.reader.domain

import org.junit.Assert.*
import org.junit.Test

class ReaderPreloadBudgetTest {
    @Test fun normalPagedReaderRetainsExistingBatchSizes() {
        assertEquals(ReaderPreloadBudget(4, 3, 4, 5), ReaderPreloadBudget.forMode(false, false))
    }
    @Test fun webtoonUsesSmallerBackgroundBatches() {
        assertEquals(ReaderPreloadBudget(4, 2, 2, 3), ReaderPreloadBudget.forMode(true, false))
        assertEquals(ReaderPreloadBudget(2, 1, 1, 2), ReaderPreloadBudget.forMode(true, true))
    }
}
