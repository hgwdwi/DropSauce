package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelDirectoryQueryTest {
    private val chapters = listOf(
        LegadoCssReader.Chapter("序章", "https://example.com/1"),
        LegadoCssReader.Chapter("ＡＢＣ 第一章", "https://example.com/2"),
        LegadoCssReader.Chapter("終章", "https://example.com/3"),
    )
    private val cached = setOf(chapters[0].url, chapters[2].url)
    private val all = OnlineNovelDirectoryQuery.Scope.ALL
    private val offline = OnlineNovelDirectoryQuery.Scope.CACHED

    @Test fun normalizedTitleAndFullWidthNumberMatchOriginalIndices() {
        assertEquals(listOf(1), OnlineNovelDirectoryQuery.select(chapters, " abc ", all, cached))
        assertEquals(listOf(1), OnlineNovelDirectoryQuery.select(chapters, "２", all, cached))
        assertEquals(emptyList<Int>(), OnlineNovelDirectoryQuery.select(chapters, "0", all, cached))
    }

    @Test fun volumeSearchPreservesChapterIndicesAndCachedScope() {
        val volumes = chapters.mapIndexed { index, chapter ->
            chapter.copy(volumeTitle = if (index < 2) "第一卷" else "第二卷")
        }
        assertEquals(listOf(0, 1), OnlineNovelDirectoryQuery.select(volumes, "第一卷", all, cached))
        assertEquals(listOf(0), OnlineNovelDirectoryQuery.select(volumes, "第一卷", offline, cached))
        assertEquals(listOf(1), OnlineNovelDirectoryQuery.select(volumes, "２", all, cached))
    }

    @Test fun cachedFilterDoesNotRenumberChapters() {
        assertEquals(listOf(0, 2), OnlineNovelDirectoryQuery.select(chapters, "", offline, cached))
        assertEquals(listOf(2), OnlineNovelDirectoryQuery.select(chapters, "3", offline, cached))
        assertEquals(emptyList<Int>(), OnlineNovelDirectoryQuery.select(chapters, "2", offline, cached))
    }

    @Test fun initialScrollMapsCurrentIndexToFilteredList() {
        assertEquals(1, OnlineNovelDirectoryQuery.initialIndex(listOf(0, 2), 2))
        assertEquals(1, OnlineNovelDirectoryQuery.initialIndex(listOf(0, 2), 1))
        assertEquals(1, OnlineNovelDirectoryQuery.initialIndex(listOf(0, 2), 9))
        assertEquals(0, OnlineNovelDirectoryQuery.initialIndex(emptyList(), 2))
    }
}
