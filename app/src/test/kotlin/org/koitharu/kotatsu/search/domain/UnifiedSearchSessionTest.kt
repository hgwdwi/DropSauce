package org.koitharu.kotatsu.search.domain

import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.legado.LegadoBatchSearch
import org.koitharu.kotatsu.legado.LegadoCssReader
import org.koitharu.kotatsu.legado.LegadoSourcePreflight

class UnifiedSearchSessionTest {
    private val source = LegadoSourcePreflight.inspect(
        """{"bookSourceName":"Fixture","bookSourceUrl":"https://example.org"}"""
    ).single()

    @Test fun changedQueryCannotReuseSnapshot() {
        assertTrue(UnifiedSearchSession.matchesQuery("book", " book "))
        assertFalse(UnifiedSearchSession.matchesQuery("book", "other"))
        assertFalse(UnifiedSearchSession.matchesQuery("", ""))
    }

    @Test fun changedSelectionCannotReuseReport() {
        val report = LegadoBatchSearch.Result("book", listOf(
            LegadoBatchSearch.Probe(source, LegadoBatchSearch.Status.EMPTY)
        ))
        assertTrue(UnifiedSearchSession.matchesReport(report, "book", setOf(source.url)))
        assertFalse(UnifiedSearchSession.matchesReport(report, "book", emptySet()))
        assertFalse(UnifiedSearchSession.matchesReport(report, "other", setOf(source.url)))
    }

    @Test fun exactNormalizedTitlesRankAbovePartialMatches() {
        val books = listOf("Other", "Book Two", "ＢＯＯＫ", "A Book").mapIndexed { index, title ->
            LegadoCssReader.Book(title, "https://example.org/$index")
        }
        val report = LegadoBatchSearch.Result("book", listOf(
            LegadoBatchSearch.Probe(source, LegadoBatchSearch.Status.RESULTS, books)
        ))
        val entries = UnifiedSearchAggregation.legado(report)
        assertEquals(listOf("ＢＯＯＫ", "Book Two", "A Book", "Other"),
            UnifiedSearchSession.rank("book", entries).map { it.hit.title })
    }
}
