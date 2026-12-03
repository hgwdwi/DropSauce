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


internal enum class ComicOfflineStorageWarning {
    NORMAL,
    APPROACHING_LIMIT,
    CRITICAL,
}

internal data class ComicOfflineWorkStorageUsage(
    val key: ComicOfflineWorkKey,
    val title: String,
    val chapterCount: Int,
    val pageBytes: Long,
    val chapterIds: Set<String>,
)

internal data class ComicOfflineStorageOverview(
    val usedBytes: Long,
    val budgetBytes: Long,
    val remainingBytes: Long,
    val usedFraction: Float,
    val chapterCount: Int,
    val workCount: Int,
    val warning: ComicOfflineStorageWarning,
    val largestWorks: List<ComicOfflineWorkStorageUsage>,
)

/**
 * Builds a storage dashboard from the dedicated offline comic store.
 * [usedBytes] includes manifests and verified page payloads; per-work sizes are the verified
 * page payload bytes exposed by the chapter catalog. The shared general-purpose PageCache is
 * intentionally excluded because it has no safe per-comic inventory or selective deletion API.
 */
internal fun buildComicOfflineStorageOverview(
    records: List<ComicOfflineChapterRecord>,
    usedBytes: Long,
    budgetBytes: Long,
    topWorkLimit: Int = 5,
): ComicOfflineStorageOverview {
    require(budgetBytes > 0L) { "budgetBytes must be positive" }
    require(topWorkLimit >= 0) { "topWorkLimit must not be negative" }

    val safeUsedBytes = usedBytes.coerceAtLeast(0L)
    val fraction = (safeUsedBytes.toDouble() / budgetBytes.toDouble())
        .coerceIn(0.0, 1.0)
        .toFloat()
    val warning = when {
        safeUsedBytes.toDouble() / budgetBytes.toDouble() >= 0.90 ->
            ComicOfflineStorageWarning.CRITICAL
        safeUsedBytes.toDouble() / budgetBytes.toDouble() >= 0.75 ->
            ComicOfflineStorageWarning.APPROACHING_LIMIT
        else -> ComicOfflineStorageWarning.NORMAL
    }
    val works = groupComicOfflineChaptersByWork(records).map { (key, chapters) ->
        ComicOfflineWorkStorageUsage(
            key = key,
            title = chapters.firstOrNull()?.workTitle.orEmpty(),
            chapterCount = chapters.size,
            pageBytes = chapters.sumOf { it.totalBytes.coerceAtLeast(0L) },
            chapterIds = chapters.mapTo(linkedSetOf()) { it.id },
        )
    }.sortedWith(
        compareByDescending<ComicOfflineWorkStorageUsage> { it.pageBytes }
            .thenBy { it.title.lowercase(Locale.ROOT) }
            .thenBy { it.key.sourceId }
            .thenBy { it.key.sourceScopeHash }
            .thenBy { it.key.workKey },
    )

    return ComicOfflineStorageOverview(
        usedBytes = safeUsedBytes,
        budgetBytes = budgetBytes,
        remainingBytes = (budgetBytes - safeUsedBytes).coerceAtLeast(0L),
        usedFraction = fraction,
        chapterCount = records.size,
        workCount = works.size,
        warning = warning,
        largestWorks = works.take(topWorkLimit),
    )
}
