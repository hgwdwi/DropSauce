package org.koitharu.kotatsu.search.domain

/** Presentation filters only; never change the source selection or request another page. */
internal object MangaGroupFilter {
    const val UNKNOWN_LANGUAGE = ""
    const val MAX_HITS = 500
    const val PAGE_SIZE = 50

    data class Filter(val language: String? = null, val multipleSources: Boolean = false)

    fun <T> languages(entries: List<T>, hit: (T) -> UnifiedSearchHit): List<String> =
        entries.map { UnifiedCandidateGroups.language(hit(it)) ?: UNKNOWN_LANGUAGE }.distinct().sorted()

    fun <T> apply(entries: List<T>, filter: Filter, hit: (T) -> UnifiedSearchHit): List<UnifiedCandidateGroups.Group<T>> {
        val selected = entries.filter {
            val metadata = hit(it)
            // Unknown media stays visible as an independent result from the manga search scope.
            metadata.media != SearchMedia.NOVEL &&
                (filter.language == null || (UnifiedCandidateGroups.language(metadata) ?: UNKNOWN_LANGUAGE) == filter.language)
        }
        return UnifiedCandidateGroups.group(selected, hit).filter { !filter.multipleSources || it.sourceCount > 1 }
    }
}
