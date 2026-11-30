package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.*
import org.junit.Test

class LegadoSearchAggregationTest {
    private fun probe(id: Int, vararg books: LegadoCssReader.Book) =
        LegadoBatchSearch.Probe(
            LegadoSourcePreflight.Inspection("Source $id", "https://example.com/$id", true,
                emptyList(), buildJsonObject {}),
            LegadoBatchSearch.Status.RESULTS, books.toList(),
        )

    private fun book(title: String, author: String?, id: Int, variables: Map<String, String> = emptyMap()) =
        LegadoCssReader.Book(title, "https://example.com/book/$id", author, variables = variables)

    private fun groups(vararg probes: LegadoBatchSearch.Probe, sort: LegadoSearchAggregation.Sort =
        LegadoSearchAggregation.Sort.RELEVANCE) =
        LegadoSearchAggregation.group(LegadoBatchSearch.Result("ABC", probes.toList()), sort)

    @Test fun normalizedTitleAndKnownAuthorGroupWithoutLosingSources() {
        val result = groups(probe(1, book("ＡＢＣ", "Writer", 1)),
            probe(2, book("abc", " writer ", 2)))
        assertEquals(1, result.size)
        assertEquals(2, result.single().sourceCount)
        assertEquals(2, result.single().entries.size)
    }

    @Test fun conflictingUnknownAuthorsAndTransientSeedsStaySeparate() {
        val result = groups(probe(1, book("ABC", "A", 1), book("ABC", null, 2)),
            probe(2, book("ABC", "B", 3), book("ABC", null, 4),
                book("ABC", "A", 5, mapOf("id" to "x"))))
        assertEquals(5, result.size)
        assertTrue(result.all { it.entries.size == 1 })
    }

    @Test fun duplicateSourceUrlPairsAreRemovedButSameSourceEditionsRemain() {
        val a = book("ABC", "A", 1)
        val result = groups(probe(1, a, a, book("ABC", "A", 2)))
        assertEquals(1, result.size)
        assertEquals(1, result.single().sourceCount)
        assertEquals(2, result.single().entries.size)
    }

    @Test fun sortingUsesTitleMatchOrDistinctSourceCount() {
        val a = probe(1, book("ABC", "A", 1), book("ZABC", "B", 2), book("Aardvark", "C", 3))
        val b = probe(2, book("ZABC", "B", 4))
        assertEquals("ABC", groups(a, b).first().title)
        assertEquals("ZABC", groups(a, b, sort = LegadoSearchAggregation.Sort.SOURCES).first().title)
        assertEquals("Aardvark", groups(a, b, sort = LegadoSearchAggregation.Sort.TITLE).first().title)
    }
}
