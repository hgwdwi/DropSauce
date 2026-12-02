package org.koitharu.kotatsu.comic.source

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

internal enum class ComicSourceFailure {
    DISABLED,
    REQUEST_FAILED,
    TIMEOUT,
}

internal data class ComicSourceSearchSection(
    val source: ComicSourceDescriptor,
    val works: List<ComicWork>,
    val totalCount: Int,
    val failure: ComicSourceFailure? = null,
)

/**
 * Coordinates source adapters without knowing how any particular source is implemented.
 *
 * Search is bounded and concurrent. One source failure does not discard results
 * from another source, and coroutine cancellation is never converted into a source failure.
 */
internal class ComicSourceEngine(
    adapters: Collection<ComicSourceAdapter>,
    private val maxSources: Int = DEFAULT_MAX_SOURCES,
    private val maxResultsPerSource: Int = DEFAULT_MAX_RESULTS_PER_SOURCE,
    private val sourceSearchTimeoutMs: Long = SOURCE_SEARCH_TIMEOUT_MS,
) {
    private val adaptersById: Map<String, ComicSourceAdapter>

    init {
        require(maxSources > 0 && maxResultsPerSource > 0)
        val indexed = LinkedHashMap<String, ComicSourceAdapter>()
        adapters.forEach { adapter ->
            val id = adapter.descriptor.id
            require(indexed.put(id, adapter) == null) { "Duplicate comic source ID" }
        }
        adaptersById = indexed
    }

    fun sources(): List<ComicSourceDescriptor> = adaptersById.values.map { it.descriptor }

    /** Native results can continue through the app's existing details and reader pipeline. */
    fun nativeManga(work: ComicWork) = adaptersById[work.sourceId]?.nativeManga(work)

    suspend fun search(query: String, selectedSourceIds: List<String>): List<ComicSourceSearchSection> {
        require(query.isNotBlank() && query.length <= MAX_QUERY_LENGTH) { "Invalid comic search query" }
        require(selectedSourceIds.size in 1..maxSources) { "Select between 1 and $maxSources comic sources" }
        require(selectedSourceIds.distinct().size == selectedSourceIds.size) { "Duplicate comic source selection" }

        val selected = selectedSourceIds.map { id ->
            adaptersById[id] ?: error("Unknown comic source")
        }
        val semaphore = Semaphore(MAX_PARALLEL_SEARCHES)

        // Run independent sources concurrently, but retain the caller's selected-source order.
        // Each source has its own timeout and failure boundary; cancelling the parent still cancels
        // every in-flight request immediately.
        return coroutineScope {
            selected.map { adapter ->
                async {
                    val descriptor = adapter.descriptor
                    when {
                        !descriptor.enabled -> ComicSourceSearchSection(
                            source = descriptor,
                            works = emptyList(),
                            totalCount = 0,
                            failure = ComicSourceFailure.DISABLED,
                        )
                        else -> semaphore.withPermit {
                            try {
                                val works = withTimeoutOrNull(sourceSearchTimeoutMs) {
                                    adapter.search(query)
                                } ?: return@withPermit ComicSourceSearchSection(
                                    source = descriptor,
                                    works = emptyList(),
                                    totalCount = 0,
                                    failure = ComicSourceFailure.TIMEOUT,
                                )
                                require(works.all { work ->
                                    work.sourceId == descriptor.id &&
                                        work.title.isNotBlank() &&
                                        work.title.length <= MAX_TITLE_LENGTH &&
                                        work.url.isNotBlank() &&
                                        work.url.length <= MAX_URL_LENGTH
                                }) { "Comic source returned invalid work data" }
                                ComicSourceSearchSection(
                                    source = descriptor,
                                    works = works.take(maxResultsPerSource),
                                    totalCount = works.size,
                                )
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                ComicSourceSearchSection(
                                    source = descriptor,
                                    works = emptyList(),
                                    totalCount = 0,
                                    failure = ComicSourceFailure.REQUEST_FAILED,
                                )
                            }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    suspend fun chapters(work: ComicWork): List<ComicChapter> {
        val adapter = requireEnabledAdapter(work.sourceId)
        val chapters = adapter.chapters(work)
        require(chapters.all { chapter ->
            chapter.sourceId == work.sourceId &&
                chapter.workUrl == work.url &&
                chapter.title.isNotBlank() &&
                chapter.title.length <= MAX_TITLE_LENGTH &&
                chapter.url.isNotBlank() &&
                chapter.url.length <= MAX_URL_LENGTH &&
                chapter.ordinal >= 0
        }) { "Comic source returned invalid chapter data" }
        require(chapters.map { it.url }.distinct().size == chapters.size) {
            "Comic source returned duplicate chapter URLs"
        }
        return chapters
    }

    suspend fun pages(chapter: ComicChapter): List<ComicPage> {
        val adapter = requireEnabledAdapter(chapter.sourceId)
        val pages = adapter.pages(chapter)
        require(pages.isNotEmpty()) { "Comic chapter has no pages" }
        require(pages.withIndex().all { (index, page) ->
            page.sourceId == chapter.sourceId &&
                page.chapterUrl == chapter.url &&
                page.url.isNotBlank() &&
                page.url.length <= MAX_URL_LENGTH &&
                page.index == index
        }) { "Comic source returned invalid or unordered page data" }
        require(pages.map { it.url }.distinct().size == pages.size) {
            "Comic source returned duplicate page URLs"
        }
        return pages
    }

    /**
     * Resolves source-owned image transport data without exposing extension internals to the reader.
     * Returns null when the adapter deliberately uses the shared downloader.
     */
    suspend fun loadPageContent(page: ComicPage): ComicPageContent? {
        val adapter = requireEnabledAdapter(page.sourceId)
        val provider = adapter as? ComicPageContentProvider ?: return null
        val content = provider.loadPageContent(page)
        if (content.url.isBlank() || content.url.length > MAX_URL_LENGTH) {
            content.response?.close()
            error("Comic source returned an invalid page content URL")
        }
        return content
    }

    private fun requireEnabledAdapter(sourceId: String): ComicSourceAdapter {
        val adapter = adaptersById[sourceId] ?: error("Unknown comic source")
        check(adapter.descriptor.enabled) { "Comic source is disabled" }
        return adapter
    }

    private companion object {
        const val DEFAULT_MAX_SOURCES = 4
        const val MAX_PARALLEL_SEARCHES = 4
        const val SOURCE_SEARCH_TIMEOUT_MS = 30_000L
        const val DEFAULT_MAX_RESULTS_PER_SOURCE = 20
        const val MAX_QUERY_LENGTH = 256
        const val MAX_TITLE_LENGTH = 300
        const val MAX_URL_LENGTH = 8192
    }
}
