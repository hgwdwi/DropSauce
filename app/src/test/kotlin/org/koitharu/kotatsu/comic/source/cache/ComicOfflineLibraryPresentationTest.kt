package org.koitharu.kotatsu.comic.source.cache

import org.junit.Assert.assertEquals
import org.junit.Test

class ComicOfflineLibraryPresentationTest {

    @Test
    fun searchMatchesWorkAndChapterTitlesCaseInsensitively() {
        val records = sampleRecords()

        assertEquals(
            listOf("a1", "a2"),
            filterAndSortComicOfflineChapters(
                records,
                "ALPHA",
                ComicOfflineLibrarySortOrder.RECENT,
            ).map { it.id },
        )
        assertEquals(
            listOf("b1"),
            filterAndSortComicOfflineChapters(
                records,
                "special",
                ComicOfflineLibrarySortOrder.RECENT,
            ).map { it.id },
        )
    }

    @Test
    fun recentSortOrdersWorksByLatestChapterUpdateAndKeepsNaturalChapterOrder() {
        assertEquals(
            listOf("b1", "c1", "a1", "a2"),
            filterAndSortComicOfflineChapters(
                sampleRecords(),
                "",
                ComicOfflineLibrarySortOrder.RECENT,
            ).map { it.id },
        )
    }

    @Test
    fun largestSortOrdersWorksByAggregateOfflineBytes() {
        assertEquals(
            listOf("a1", "a2", "c1", "b1"),
            filterAndSortComicOfflineChapters(
                sampleRecords(),
                "",
                ComicOfflineLibrarySortOrder.LARGEST,
            ).map { it.id },
        )
    }

    @Test
    fun titleSortIsCaseInsensitiveAndDeterministic() {
        assertEquals(
            listOf("a1", "a2", "b1", "c1"),
            filterAndSortComicOfflineChapters(
                sampleRecords(),
                "",
                ComicOfflineLibrarySortOrder.TITLE,
            ).map { it.id },
        )
    }

    private fun sampleRecords() = listOf(
        record("a2", "Alpha", "Chapter 2", 2, 100L, 100L),
        record("b1", "Beta", "Special Chapter", 1, 300L, 50L),
        record("a1", "Alpha", "Chapter 1", 1, 100L, 300L),
        record("c1", "Gamma", "Chapter 1", 1, 200L, 200L),
    )

    private fun record(
        id: String,
        workTitle: String,
        chapterTitle: String,
        ordinal: Int,
        lastModified: Long,
        totalBytes: Long,
    ) = ComicOfflineChapterRecord(
        id = id,
        sourceId = "source",
        sourceScopeHash = "scope",
        workKey = workTitle,
        workTitle = workTitle,
        chapterTitle = chapterTitle,
        chapterOrdinal = ordinal,
        pages = emptyList(),
        downloadedPages = 1,
        totalBytes = totalBytes,
        isComplete = true,
        lastPageIndex = 0,
        lastModified = lastModified,
    )
}
