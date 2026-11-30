package org.koitharu.kotatsu.reader.ui.epub

import org.junit.Assert.assertEquals
import org.junit.Test

class EpubNavigationTest {
    private val chapters = listOf(
        EpubNavigation.Chapter(10, "序章"),
        EpubNavigation.Chapter(22, "Ｃｈａｐｔｅｒ 1"),
        EpubNavigation.Chapter(39, "第三章"),
    )

    @Test fun matchesNormalizedTitlesAndOneBasedNumbersWithoutChangingIds() {
        assertEquals(listOf(22L), EpubNavigation.filter(chapters, "chapter").map { it.chapter.id })
        assertEquals(listOf(2), EpubNavigation.filter(chapters, "３").map { it.index })
        assertEquals(emptyList<EpubNavigation.Hit>(), EpubNavigation.filter(chapters, "0"))
        assertEquals(chapters, EpubNavigation.filter(chapters, "").map { it.chapter })
    }

    @Test fun clampsPositionAndAvoidsSurrogateInterior() {
        assertEquals(0, EpubNavigation.offset("", 1000))
        assertEquals(0, EpubNavigation.offset("abc", -1))
        assertEquals(2, EpubNavigation.offset("abc", 1001))
        assertEquals(1, EpubNavigation.offset("a😀b", 667))
        assertEquals(3, EpubNavigation.offset("a😀b", 1000))
    }
}
