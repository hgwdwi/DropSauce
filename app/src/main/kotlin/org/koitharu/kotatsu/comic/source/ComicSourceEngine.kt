package org.koitharu.kotatsu.comic.source

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

internal enum class ComicSourceFailure {
    DISABLED,
    REQUEST_FAILED,
    TIMEOUT,
}

/** A source operation exceeded its deadline; caller cancellation remains a cancellation. */
internal class ComicSourceOperationTimeoutException internal constructor(operation: String) :
    IllegalStateException("Comic source operation timed out: $operation")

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
    private val sourceOperationTimeoutMs: Long = SOURCE_OPERATION_TIMEOUT_MS,
) {
    private val adaptersById: Map<String, ComicSourceAdapter>
    private val generation = UUID.randomUUID().toString()

    init {
        require(maxSources > 0 && maxResultsPerSource > 0)
        require(sourceSearchTimeoutMs > 0 && sourceOperationTimeoutMs > 0)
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

    /**
     * Loads one source's search page. Continuations are bound to this engine instance, source ID,
     * and exact normalized query; stale handles cannot be replayed after a registry refresh.
     */
    suspend fun searchPage(
        sourceId: String,
        query: String,
        continuation: ComicSearchContinuation? = null,
    ): ComicSourcePageResult {
        val normalizedQuery = query.trim()
        require(normalizedQuery.isNotEmpty() && normalizedQuery.length <= MAX_QUERY_LENGTH) {
            "Invalid comic search query"
        }
        val adapter = adaptersById[sourceId] ?: error("Unknown comic source")
        val descriptor = adapter.descriptor
        if (!descriptor.enabled) {
            return ComicSourcePageResult(descriptor, emptyList(), failure = ComicSourceFailure.DISABLED)
        }
        if (continuation != null) {
            require(continuation.sourceId == sourceId) { "Continuation belongs to another comic source" }
            require(continuation.query == normalizedQuery) { "Continuation belongs to another search query" }
            require(continuation.engineGeneration == generation) { "Comic search continuation is stale" }
            require(continuation.adapterToken.isNotBlank() &&
                continuation.adapterToken.length <= MAX_CONTINUATION_TOKEN_LENGTH) {
                "Invalid comic continuation token"
            }
            require(ComicSourceCapability.PAGINATION in descriptor.capabilities) {
                "Comic source does not support pagination"
            }
        }

        return try {
            val page = withTimeoutOrNull(sourceSearchTimeoutMs) {
                adapter.searchPage(normalizedQuery, continuation?.adapterToken)
            } ?: return ComicSourcePageResult(
                descriptor, emptyList(), failure = ComicSourceFailure.TIMEOUT,
            )
            // Legacy non-paged adapters may return a larger one-shot result list.
            // Keep the first-page cap without incorrectly marking a valid source offline.
            val paginated = ComicSourceCapability.PAGINATION in descriptor.capabilities
            require(!paginated || page.works.size <= maxResultsPerSource) {
                "Paginated comic source exceeded the page result limit"
            }
            require(page.works.all { work ->
                work.sourceId == sourceId &&
                    work.title.isNotBlank() && work.title.length <= MAX_TITLE_LENGTH &&
                    work.url.isNotBlank() && work.url.length <= MAX_URL_LENGTH
            }) { "Comic source returned invalid work data" }
            require(page.works.map { it.url }.distinct().size == page.works.size) {
                "Comic source returned duplicate works within a page"
            }
            require(page.totalCount == null || page.totalCount >= page.works.size) {
                "Comic source returned an invalid total count"
            }
            val nextToken = page.nextToken
            if (nextToken != null) {
                require(nextToken.isNotBlank() && nextToken.length <= MAX_CONTINUATION_TOKEN_LENGTH) {
                    "Comic source returned an invalid continuation token"
                }
                require(ComicSourceCapability.PAGINATION in descriptor.capabilities) {
                    "Comic source returned a continuation without declaring pagination"
                }
            }
            val priorSeenUrls = continuation?.seenWorkUrls.orEmpty()
            val uniqueWorks = page.works.filterNot { it.url in priorSeenUrls }.take(maxResultsPerSource)
            val nextSeenUrls = (priorSeenUrls + page.works.map { it.url })
                .toList()
                .takeLast(MAX_TRACKED_WORK_URLS)
                .toSet()
            val priorTokens = continuation?.seenAdapterTokens.orEmpty() +
                listOfNotNull(continuation?.adapterToken)
            ComicSourcePageResult(
                source = descriptor,
                works = uniqueWorks,
                // Preserve new works, but stop on repeated opaque cursors or duplicate-only pages.
                next = nextToken?.takeIf {
                    uniqueWorks.isNotEmpty() && it !in priorTokens
                }?.let {
                    ComicSearchContinuation(
                        sourceId = sourceId,
                        query = normalizedQuery,
                        adapterToken = it,
                        engineGeneration = generation,
                        seenWorkUrls = nextSeenUrls,
                        seenAdapterTokens = priorTokens.toList().takeLast(MAX_TRACKED_CONTINUATION_TOKENS).toSet(),
                    )
                },
                totalCount = page.totalCount,
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ComicSourcePageResult(
                descriptor, emptyList(), failure = ComicSourceFailure.REQUEST_FAILED,
            )
        }
    }

    /**
     * Loads the first page from each selected source concurrently while preserving the user's
     * source order. Each returned section owns its own continuation handle.
     */
    suspend fun searchPages(
        query: String,
        selectedSourceIds: List<String>,
    ): List<ComicSourcePageResult> {
        val normalizedQuery = query.trim()
        require(normalizedQuery.isNotEmpty() && normalizedQuery.length <= MAX_QUERY_LENGTH) {
            "Invalid comic search query"
        }
        require(selectedSourceIds.size in 1..maxSources) {
            "Select between 1 and $maxSources comic sources"
        }
        require(selectedSourceIds.distinct().size == selectedSourceIds.size) {
            "Duplicate comic source selection"
        }
        selectedSourceIds.forEach { id ->
            require(adaptersById.containsKey(id)) { "Unknown comic source" }
        }
        return coroutineScope {
            selectedSourceIds.map { sourceId ->
                async { searchPage(sourceId, normalizedQuery) }
            }.awaitAll()
        }
    }

    suspend fun chapters(work: ComicWork): List<ComicChapter> {
        val adapter = requireEnabledAdapter(work.sourceId)
        val chapters = withOperationTimeout("chapter loading") { adapter.chapters(work) }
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
        val pages = withOperationTimeout("page listing") { adapter.pages(chapter) }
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
        var acquired: ComicPageContent? = null
        try {
            // Capture ownership inside the timeout scope: its result can be discarded on cancellation.
            val content = withOperationTimeout("page content loading") {
                provider.loadPageContent(page).also { acquired = it }
            }
            currentCoroutineContext().ensureActive()
            require(content.url.isNotBlank() && content.url.length <= MAX_URL_LENGTH) {
                "Comic source returned an invalid page content URL"
            }
            return content
        } catch (failure: Throwable) {
            // Do not replace the original cancellation or timeout with a cleanup error.
            runCatching { acquired?.response?.close() }
            throw failure
        }
    }

    private suspend fun <T : Any> withOperationTimeout(
        operation: String,
        block: suspend () -> T,
    ): T = withTimeoutOrNull(sourceOperationTimeoutMs) { block() }
        ?: throw ComicSourceOperationTimeoutException(operation)

    private fun requireEnabledAdapter(sourceId: String): ComicSourceAdapter {
        val adapter = adaptersById[sourceId] ?: error("Unknown comic source")
        check(adapter.descriptor.enabled) { "Comic source is disabled" }
        return adapter
    }

    private companion object {
        const val DEFAULT_MAX_SOURCES = 4
        const val MAX_PARALLEL_SEARCHES = 4
        const val SOURCE_SEARCH_TIMEOUT_MS = 30_000L
        const val SOURCE_OPERATION_TIMEOUT_MS = 45_000L
        const val DEFAULT_MAX_RESULTS_PER_SOURCE = 20
        const val MAX_QUERY_LENGTH = 256
        const val MAX_TITLE_LENGTH = 300
        const val MAX_URL_LENGTH = 8192
        const val MAX_CONTINUATION_TOKEN_LENGTH = 2048
        const val MAX_TRACKED_WORK_URLS = 10_000
        const val MAX_TRACKED_CONTINUATION_TOKENS = 256
    }
}
