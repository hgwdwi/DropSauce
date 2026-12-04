package org.koitharu.kotatsu.legado

import org.koitharu.kotatsu.search.domain.SearchFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** Explicit first-page probes only. No background jobs or persistent health classification. */
internal object LegadoBatchSearch {
    const val MAX_SOURCES = 10
    const val PARALLELISM = 3
    const val MAX_BOOKS_PER_SOURCE = 20
    const val TIMEOUT_MS = 45_000L

    enum class Status { RESULTS, EMPTY, FAILED, TIMEOUT }
    data class Probe(
        val source: LegadoSourcePreflight.Inspection,
        val status: Status,
        val books: List<LegadoCssReader.Book> = emptyList(),
        val failure: SearchFailure? = null,
    )
    data class Result(val query: String, val probes: List<Probe>)

    suspend fun search(
        sources: List<LegadoSourcePreflight.Inspection>,
        query: String,
        timeoutMs: Long = TIMEOUT_MS,
        fetch: suspend (LegadoSourcePreflight.Inspection, String) -> List<LegadoCssReader.Book>,
    ): Result = coroutineScope {
        require(query.isNotBlank() && query.length <= 256)
        require(sources.size in 1..MAX_SOURCES && sources.distinctBy { it.url }.size == sources.size)
        require(sources.all { it.enabled && it.supportedSubset })
        require(timeoutMs in 1..TIMEOUT_MS)
        val probes = ArrayList<Probe>()
        for (group in sources.chunked(PARALLELISM)) {
            probes.addAll(group.map { source ->
                async {
                    try {
                        withTimeoutOrNull(timeoutMs) {
                            val books = fetch(source, query).asSequence().distinctBy { it.url }
                                .take(MAX_BOOKS_PER_SOURCE).toList()
                            Probe(source, if (books.isEmpty()) Status.EMPTY else Status.RESULTS, books)
                        } ?: Probe(source, Status.TIMEOUT, failure = SearchFailure.TIMEOUT)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Do not surface raw URLs, credentials or response data in a batch report.
                        Probe(source, Status.FAILED, failure = SearchFailure.classify(e))
                    }
                }
            }.awaitAll())
        }
        Result(query, probes)
    }
}
