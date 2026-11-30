package org.koitharu.kotatsu.local.domain

import org.junit.Assert.*
import org.junit.Test

class NovelSeriesTest {
    @Test fun identifiesExplicitMetadataAndNumberedTitles() {
        assertEquals(NovelSeries.Identity("系列", 2.5), NovelSeries.identify("別題", "系列", "2.5"))
        assertEquals(NovelSeries.Identity("作品", 10.0), NovelSeries.identify("作品 第１０巻"))
        assertEquals(NovelSeries.Identity("Novel", 2.0), NovelSeries.identify("Novel Vol. 2"))
        assertNull(NovelSeries.identify("1984"))
        assertNull(NovelSeries.identify("作品 第一巻"))
    }

    @Test fun groupsOnlySameAuthorsAndSortsNumerically() {
        fun item(id: Int, title: String, author: String) = NovelSeries.Entry(id, title, setOf(author), NovelSeries.identify(title))
        val groups = NovelSeries.group(listOf(item(10,"作品 第10巻","A"),item(2,"作品 第2巻","A"),item(1,"作品 第1巻","B"),item(3,"作品 第3巻","")))
        assertEquals(1, groups.size)
        assertEquals(listOf(2,10), groups.single().volumes.map { it.item })
    }

    @Test fun keepsStandaloneAndUnknownAuthorBooksSeparate() {
        val entries = listOf("作品 第1巻","作品 第2巻").map { NovelSeries.Entry(it,it,emptySet(),NovelSeries.identify(it)) }
        assertTrue(NovelSeries.group(entries).isEmpty())
    }
}
