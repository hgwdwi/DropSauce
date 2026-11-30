package org.koitharu.kotatsu.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ComicQuickNavigationTest {
    @Test fun pageNumberIsOneBasedAndBounded() {
        assertEquals(0, ComicQuickNavigation.pageIndex("1", 50))
        assertEquals(49, ComicQuickNavigation.pageIndex(" 50 ", 50))
        assertEquals(0, ComicQuickNavigation.pageIndex("1", 1))
        assertNull(ComicQuickNavigation.pageIndex("0", 50))
        assertNull(ComicQuickNavigation.pageIndex("51", 50))
        assertNull(ComicQuickNavigation.pageIndex("1", 0))
    }

    @Test fun invalidAndOverflowingInputCannotNavigate() {
        for (input in listOf("", "abc", "1.5", "-1", "9999999999")) {
            assertNull(ComicQuickNavigation.pageIndex(input, 50))
        }
    }
}
