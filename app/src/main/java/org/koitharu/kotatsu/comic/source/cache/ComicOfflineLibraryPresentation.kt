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
