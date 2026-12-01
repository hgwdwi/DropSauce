package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineCacheEvictionTest {
    private val rows = listOf(
        OnlineCacheEviction.Entry("dir", 20, 0),
        OnlineCacheEviction.Entry("b", 30, 1),
        OnlineCacheEviction.Entry("a", 30, 1),
        OnlineCacheEviction.Entry("c", 20, 2),
    )

    @Test fun noEvictionWhenBothBudgetsAllowWrite() {
        assertTrue(OnlineCacheEviction.victims(rows, 10, 110, 5, "dir").isEmpty())
        assertTrue(OnlineCacheEviction.fits(100, 4, 10, 110, 5))
        assertFalse(OnlineCacheEviction.fits(100, 4, 10, 110, 4))
    }

    @Test fun preservesDirectoryPriorityAndStableFilenameTieBreak() {
        assertEquals(listOf("a", "b"), OnlineCacheEviction.victims(rows, 50, 100, 5, "dir").map { it.name })
        assertEquals(listOf("a"), OnlineCacheEviction.victims(rows, 1, 200, 4, "dir").map { it.name })
        assertEquals(listOf("a", "b", "c", "dir"),
            OnlineCacheEviction.victims(rows, 100, 100, 1, "dir").map { it.name })
    }

    @Test fun optimizedPlanMatchesOriginalAcrossBudgetCombinations() {
        for (byteBudget in listOf(100L, 110L, 200L))
            for (fileBudget in 1..6)
                for (incoming in listOf(1L, 10L, 50L, 100L)) {
                    var size = rows.sumOf { it.bytes }
                    var count = rows.size
                    val expected = ArrayList<OnlineCacheEviction.Entry>()
                    for (row in rows.sortedWith(compareBy<OnlineCacheEviction.Entry> { it.name == "dir" }
                        .thenBy { it.modified }.thenBy { it.name })) {
                        if (size + incoming <= byteBudget && count + 1 <= fileBudget) break
                        expected.add(row)
                        size -= row.bytes
                        count--
                    }
                    assertEquals(expected, OnlineCacheEviction.victims(rows, incoming, byteBudget, fileBudget, "dir"))
                }
    }
}
