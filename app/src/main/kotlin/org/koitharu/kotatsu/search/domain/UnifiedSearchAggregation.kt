package org.koitharu.kotatsu.search.domain

import org.koitharu.kotatsu.core.model.unwrap
import org.koitharu.kotatsu.legado.LegadoBatchSearch
import org.koitharu.kotatsu.legado.LegadoCssReader
import org.koitharu.kotatsu.legado.LegadoSourcePreflight
import org.koitharu.kotatsu.lnreader.model.LnMangaSource
import org.koitharu.kotatsu.lnreader.model.langCode
import org.koitharu.kotatsu.mihon.model.MihonMangaSource
import org.koitharu.kotatsu.parsers.model.Manga

/** Keep native navigation payloads intact; aggregation is presentation-only. */
internal sealed interface SearchPayload {
    data class Native(val manga: Manga) : SearchPayload
    data class Legado(val source: LegadoSourcePreflight.Inspection, val book: LegadoCssReader.Book) : SearchPayload
}

internal data class AggregatedSearchEntry(val hit: UnifiedSearchHit, val payload: SearchPayload)

internal object UnifiedSearchAggregation {
    fun native(manga: Manga): AggregatedSearchEntry {
        val source = manga.source.unwrap()
        val media = when (source) {
            is LnMangaSource -> SearchMedia.NOVEL
            is MihonMangaSource -> if (source.isNovel) SearchMedia.NOVEL else SearchMedia.MANGA
            else -> SearchMedia.UNKNOWN
        }
        val language = when (source) {
            is LnMangaSource -> source.plugin.langCode
            is MihonMangaSource -> source.language
            else -> null
        }
        return AggregatedSearchEntry(
            UnifiedSearchHit(
                SearchWorkIdentity(SearchSourceIdentity.from(source), manga.id.toString()),
                manga.title, manga.authors.singleOrNull(), media, language,
                canGroup = media != SearchMedia.UNKNOWN,
            ),
            SearchPayload.Native(manga),
        )
    }

    fun legado(report: LegadoBatchSearch.Result): List<AggregatedSearchEntry> =
        report.probes.asSequence()
            .filter { it.status == LegadoBatchSearch.Status.RESULTS && it.source.url.isNotBlank() }
            .flatMap { probe ->
                probe.books.asSequence().filter { it.url.isNotBlank() }.map { book ->
                    AggregatedSearchEntry(
                        UnifiedSearchHit(
                            SearchWorkIdentity(SearchSourceIdentity.legado(probe.source.url), book.url),
                            book.title, book.author, SearchMedia.NOVEL, null,
                            canGroup = book.variables.isEmpty(),
                        ),
                        SearchPayload.Legado(probe.source, book),
                    )
                }
            }.toList()

    /** Only exact native identities are deduplicated here; never infer equivalent editions. */
    fun combine(native: List<Manga>, legado: LegadoBatchSearch.Result?): List<AggregatedSearchEntry> =
        distinctEntries(native.map(::native) + legado?.let(::legado).orEmpty())

    fun distinctEntries(entries: List<AggregatedSearchEntry>): List<AggregatedSearchEntry> =
        entries.distinctBy { entry ->
            // Variable-dependent Legado results can share a URL but navigate differently.
            val variables = (entry.payload as? SearchPayload.Legado)?.book?.variables.orEmpty()
            entry.hit.identity to variables
        }
}
