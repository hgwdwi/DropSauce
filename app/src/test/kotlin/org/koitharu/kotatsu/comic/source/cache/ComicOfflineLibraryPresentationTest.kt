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

    @Test
    fun largeLibraryPagesKeepTheRenderedWindowBoundedAndPreserveOrder() {
        val catalog = (0 until 100_003).toList()

        val first = paginateComicOfflineLibrary(catalog, requestedPage = 0, pageSize = 60)
        assertEquals((0 until 60).toList(), first.items)
        assertEquals(1, first.firstItemNumber)
        assertEquals(60, first.lastItemNumber)
        assertEquals(1_667, first.pageCount)
        assertEquals(100_003, first.totalItems)

        val middle = paginateComicOfflineLibrary(catalog, requestedPage = 800, pageSize = 60)
        assertEquals((48_000 until 48_060).toList(), middle.items)
        assertEquals(48_001, middle.firstItemNumber)
        assertEquals(48_060, middle.lastItemNumber)

        val last = paginateComicOfflineLibrary(catalog, requestedPage = 99_999, pageSize = 60)
        assertEquals((99_960 until 100_003).toList(), last.items)
        assertEquals(1_667, last.pageIndex + 1)
        assertEquals(100_003, last.lastItemNumber)
        assertEquals(43, last.items.size)
    }

    @Test
    fun pageIndexIsClampedAfterFilteringOrCatalogShrink() {
        val catalog = listOf("a", "b", "c", "d", "e")

        val previousPage = paginateComicOfflineLibrary(catalog, requestedPage = -10, pageSize = 2)
        assertEquals(0, previousPage.pageIndex)
        assertEquals(listOf("a", "b"), previousPage.items)

        val removedLastPage = paginateComicOfflineLibrary(catalog, requestedPage = 99, pageSize = 2)
        assertEquals(2, removedLastPage.pageIndex)
        assertEquals(listOf("e"), removedLastPage.items)
    }

    @Test
    fun emptyLibraryHasNoPhantomPage() {
        val page = paginateComicOfflineLibrary(emptyList<String>(), requestedPage = 10, pageSize = 60)

        assertEquals(emptyList<String>(), page.items)
        assertEquals(0, page.pageIndex)
        assertEquals(0, page.pageCount)
        assertEquals(0, page.firstItemNumber)
        assertEquals(0, page.lastItemNumber)
        assertEquals(0, page.totalItems)
    }

    @Test(expected = IllegalArgumentException::class)
    fun pageSizeMustBePositive() {
        paginateComicOfflineLibrary(listOf(1), requestedPage = 0, pageSize = 0)
    }

    @Test
    fun workGroupingNeverMergesSameTitleAcrossSourceOrScopeIdentity() {
        val records = sampleRecords() + listOf(
            record("other-source", "Alpha", "Chapter 1", 1, 400L, 40L).copy(sourceId = "other-source"),
            record("other-scope", "Alpha", "Chapter 1", 1, 500L, 50L).copy(sourceScopeHash = "other-scope"),
            record("other-work-key", "Alpha", "Chapter 1", 1, 600L, 60L).copy(workKey = "different-key"),
        )

        val groups = groupComicOfflineChaptersByWork(records)

        assertEquals(6, groups.size)
        assertEquals(
            setOf("a1", "a2"),
            groups[ComicOfflineWorkKey("source", "scope", "Alpha")]?.map { it.id }?.toSet(),
        )
        assertEquals(
            listOf("other-source"),
            groups[ComicOfflineWorkKey("other-source", "scope", "Alpha")]?.map { it.id },
        )
        assertEquals(
            listOf("other-scope"),
            groups[ComicOfflineWorkKey("source", "other-scope", "Alpha")]?.map { it.id },
        )
    }

    @Test
    fun selectingAWorkIncludesChaptersOutsideCurrentPageAndSearchResult() {
        val records = sampleRecords() + record("a3", "Alpha", "Chapter 3", 3, 100L, 70L)
        val matchingPage = filterAndSortComicOfflineChapters(
            records,
            "Chapter 1",
            ComicOfflineLibrarySortOrder.TITLE,
        )
        val alphaKey = ComicOfflineWorkKey("source", "scope", "Alpha")

        assertEquals(listOf("a1", "c1"), matchingPage.map { it.id })
        assertEquals(setOf("a1", "a2", "a3"), comicOfflineWorkChapterIds(records, alphaKey))
    }

    @Test
    fun partiallySelectedChaptersCountAsOneSelectedWork() {
        val records = sampleRecords()
        val groups = groupComicOfflineChaptersByWork(records)

        assertEquals(2, countSelectedComicOfflineWorks(groups, setOf("a1", "a2", "b1")))
        assertEquals(0, countSelectedComicOfflineWorks(groups, emptySet()))
        assertEquals(3, countSelectedComicOfflineWorks(groups, setOf("a1", "b1", "c1")))
    }

    @Test
    fun storageOverviewAggregatesWorksAndRanksLargestFirst() {
        val records = sampleRecords() + record("a3", "Alpha", "Chapter 3", 3, 100L, 70L)

        val overview = buildComicOfflineStorageOverview(
            records = records,
            usedBytes = 900L,
            budgetBytes = 1_000L,
            topWorkLimit = 2,
        )

        assertEquals(900L, overview.usedBytes)
        assertEquals(1_000L, overview.budgetBytes)
        assertEquals(100L, overview.remainingBytes)
        assertEquals(0.9f, overview.usedFraction, 0.0001f)
        assertEquals(5, overview.chapterCount)
        assertEquals(3, overview.workCount)
        assertEquals(ComicOfflineStorageWarning.CRITICAL, overview.warning)
        assertEquals(listOf("Alpha", "Gamma"), overview.largestWorks.map { it.title })
        assertEquals(setOf("a1", "a2", "a3"), overview.largestWorks.first().chapterIds)
        assertEquals(470L, overview.largestWorks.first().pageBytes)
    }

    @Test
    fun storageWarningsUseSeventyFiveAndNinetyPercentThresholds() {
        assertEquals(
            ComicOfflineStorageWarning.NORMAL,
            buildComicOfflineStorageOverview(emptyList(), 749L, 1_000L).warning,
        )
        assertEquals(
            ComicOfflineStorageWarning.APPROACHING_LIMIT,
            buildComicOfflineStorageOverview(emptyList(), 750L, 1_000L).warning,
        )
        assertEquals(
            ComicOfflineStorageWarning.CRITICAL,
            buildComicOfflineStorageOverview(emptyList(), 900L, 1_000L).warning,
        )
    }

    @Test
    fun storageOverviewClampsOverBudgetUsageAndSupportsEmptyCatalog() {
        val overview = buildComicOfflineStorageOverview(
            records = emptyList(),
            usedBytes = 1_500L,
            budgetBytes = 1_000L,
        )

        assertEquals(0L, overview.remainingBytes)
        assertEquals(1f, overview.usedFraction, 0.0001f)
        assertEquals(0, overview.chapterCount)
        assertEquals(0, overview.workCount)
        assertEquals(emptyList<ComicOfflineWorkStorageUsage>(), overview.largestWorks)
        assertEquals(ComicOfflineStorageWarning.CRITICAL, overview.warning)
    }

    @Test(expected = IllegalArgumentException::class)
    fun storageOverviewRequiresPositiveBudget() {
        buildComicOfflineStorageOverview(emptyList(), 0L, 0L)
    }

    @Test(expected = IllegalArgumentException::class)
    fun storageOverviewRejectsNegativeLargestWorkLimit() {
        buildComicOfflineStorageOverview(emptyList(), 0L, 1L, topWorkLimit = -1)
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
