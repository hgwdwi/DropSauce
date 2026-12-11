package org.koitharu.kotatsu.comic.source

/**
 * Adapter-owned page. The continuation token is opaque to the engine and must be interpreted
 * only by the adapter that issued it.
 */
internal data class ComicAdapterSearchPage(
    val works: List<ComicWork>,
    val nextToken: String? = null,
    val totalCount: Int? = null,
)

/**
 * Engine-owned continuation handle. It is intentionally source- and query-scoped and is valid
 * only for the engine instance that produced it.
 */
internal data class ComicSearchContinuation internal constructor(
    internal val sourceId: String,
    internal val query: String,
    internal val adapterToken: String,
    internal val engineGeneration: String,
    internal val seenWorkUrls: Set<String> = emptySet(),
    internal val seenAdapterTokens: Set<String> = emptySet(),
)

internal data class ComicSourcePageResult(
    val source: ComicSourceDescriptor,
    val works: List<ComicWork>,
    val next: ComicSearchContinuation? = null,
    val totalCount: Int? = null,
    val failure: ComicSourceFailure? = null,
)
