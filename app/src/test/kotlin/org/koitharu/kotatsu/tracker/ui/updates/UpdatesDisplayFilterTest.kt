package org.koitharu.kotatsu.tracker.ui.updates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesDisplayFilterTest {
    @Test fun typesRemainIndependent() {
        for (novel in listOf(true,false)) {
            assertTrue(UpdatesDisplayFilter.ALL.accepts(novel))
            assertEquals(novel, UpdatesDisplayFilter.NOVELS.accepts(novel))
            assertEquals(!novel, UpdatesDisplayFilter.MANGA.accepts(novel))
        }
    }
    @Test fun mostNewSortIsStable() {
        val entries = listOf("a" to 1, "b" to 5, "c" to 5)
        assertEquals(entries, UpdatesDisplayOrder.ORIGINAL.apply(entries) { it.second })
        assertEquals(listOf("b","c","a"), UpdatesDisplayOrder.MOST_NEW.apply(entries) { it.second }.map { it.first })
    }
}
