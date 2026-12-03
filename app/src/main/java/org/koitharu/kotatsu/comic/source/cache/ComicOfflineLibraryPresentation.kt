package org.koitharu.kotatsu.comic.source.cache

import java.util.Locale

internal enum class ComicOfflineLibrarySortOrder {
    RECENT,
    LARGEST,
    TITLE,
}

/**
 * Filters and orders offline chapters by work while preserving natural chapter order inside
 * each work. Search is deliberately limited to catalog metadata; source URLs and credentials
 * are never exposed to the presentation layer.
 */
internal fun filterAndSortComicOfflineChapters(
    records: List<ComicOfflineChapterRecord>,
    query: String,
    sortOrder: ComicOfflineLibrarySortOrder,
): List<ComicOfflineChapterRecord> {
    val normalizedQuery = query.trim()
    val matching = if (normalizedQuery.isEmpty()) {
        records
    } else {
        records.filter { record ->
            record.workTitle.contains(normalizedQuery, ignoreCase = true) ||
                record.chapterTitle.contains(normalizedQuery, ignoreCase = true)
        }
    }
    val groups = matching.groupBy { Triple(it.sourceId, it.sourceScopeHash, it.workKey) }.values
    val orderedGroups = when (sortOrder) {
        ComicOfflineLibrarySortOrder.RECENT ->
            groups.sortedByDescending { group -> group.maxOfOrNull { it.lastModified } ?: 0L }
        ComicOfflineLibrarySortOrder.LARGEST ->
            groups.sortedByDescending { group -> group.sumOf { it.totalBytes } }
        ComicOfflineLibrarySortOrder.TITLE ->
            groups.sortedBy { group -> group.firstOrNull()?.workTitle.orEmpty().lowercase(Locale.ROOT) }
    }
    return orderedGroups.flatMap { group -> group.sortedBy(ComicOfflineChapterRecord::chapterOrdinal) }
}


/** A bounded page of the offline library, keeping large catalogs out of the composition tree. */
internal data class ComicOfflineLibraryPage<T>(
    val items: List<T>,
    val pageIndex: Int,
    val pageCount: Int,
    val firstItemNumber: Int,
    val lastItemNumber: Int,
    val totalItems: Int,
)

/**
 * Returns at most [pageSize] items. The requested page is clamped so a refresh that removes
 * records cannot leave the library pointing at an empty page beyond the end of the catalog.
 */
internal fun <T> paginateComicOfflineLibrary(
    items: List<T>,
    requestedPage: Int,
    pageSize: Int,
): ComicOfflineLibraryPage<T> {
    require(pageSize > 0) { "pageSize must be positive" }
    val pageCount = items.size / pageSize + if (items.size % pageSize == 0) 0 else 1
    val pageIndex = if (pageCount == 0) 0 else requestedPage.coerceIn(0, pageCount - 1)
    val start = pageIndex * pageSize
    val end = start + (items.size - start).coerceAtMost(pageSize)
    val pageItems = items.subList(start, end).toList()
    return ComicOfflineLibraryPage(
        items = pageItems,
        pageIndex = pageIndex,
        pageCount = pageCount,
        firstItemNumber = if (pageItems.isEmpty()) 0 else start + 1,
        lastItemNumber = end,
        totalItems = items.size,
    )
}


/** Stable work identity; titles alone are not unique across sources or source configurations. */
internal data class ComicOfflineWorkKey(
    val sourceId: String,
    val sourceScopeHash: String,
    val workKey: String,
)

internal fun comicOfflineWorkKey(record: ComicOfflineChapterRecord) = ComicOfflineWorkKey(
    sourceId = record.sourceId,
    sourceScopeHash = record.sourceScopeHash,
    workKey = record.workKey,
)

/** Groups chapters without merging same-title works from different source identities. */
internal fun groupComicOfflineChaptersByWork(
    records: List<ComicOfflineChapterRecord>,
): Map<ComicOfflineWorkKey, List<ComicOfflineChapterRecord>> =
    records.groupBy(::comicOfflineWorkKey)

/** Returns every stored chapter ID for a work, including chapters outside the current page/filter. */
internal fun comicOfflineWorkChapterIds(
    records: List<ComicOfflineChapterRecord>,
    workKey: ComicOfflineWorkKey,
): Set<String> = records.asSequence()
    .filter { comicOfflineWorkKey(it) == workKey }
    .mapTo(linkedSetOf()) { it.id }

/** Counts a partially selected work once, regardless of how many of its chapters are selected. */
internal fun countSelectedComicOfflineWorks(
    workGroups: Map<ComicOfflineWorkKey, List<ComicOfflineChapterRecord>>,
    selectedChapterIds: Set<String>,
): Int = workGroups.values.count { chapters ->
    chapters.any { it.id in selectedChapterIds }
}
