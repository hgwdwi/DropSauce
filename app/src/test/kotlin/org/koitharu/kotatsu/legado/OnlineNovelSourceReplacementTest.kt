package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class OnlineNovelSourceReplacementTest {
    private val original = OnlineNovelShelfStore.Entry(
        "https://old.example", "0".repeat(64), "https://old.example/book", "Ｆｏｏ  Bar", "Writer", 1L,
    )
    private fun source(url: String) = LegadoSourcePreflight.Inspection(
        url, url, true, emptyList(), JsonObject(emptyMap()),
    )
    private fun book(s: LegadoSourcePreflight.Inspection, title: String, author: String?, id: String) =
        LegadoCssReader.Book(title, "${s.url}/$id", author)

    @Test fun exactNormalizedTitleAndAuthorRankFirst() {
        val s = source("https://new.example")
        val strong = book(s, "foo bar", "WRITER", "a")
        val weak = book(s, "Foo Bar", null, "b")
        val conflict = book(s, "Foo Bar", "Other", "c")
        val unrelated = book(s, "Foo Bar 2", "Writer", "d")
        val report = LegadoBatchSearch.Result("Foo Bar", listOf(LegadoBatchSearch.Probe(
            s, LegadoBatchSearch.Status.RESULTS, listOf(weak, conflict, unrelated, strong, strong),
        )))
        val candidates = OnlineNovelSourceReplacement.match(original, report)
        assertEquals(listOf(strong, weak), candidates.map { it.book })
        assertEquals(listOf(OnlineNovelSourceReplacement.Match.TITLE_AND_AUTHOR,
            OnlineNovelSourceReplacement.Match.TITLE_ONLY), candidates.map { it.match })
    }

    @Test fun excludesOriginalTransientAndDisabledCandidates() {
        val old = source(original.sourceUrl)
        val other = source("https://new.example")
        val alternate = book(old, "foo bar", "Writer", "alternate")
        val transient = book(other, "foo bar", "Writer", "token").copy(variables = mapOf("id" to "1"))
        val disabled = other.copy(enabled = false)
        val report = LegadoBatchSearch.Result("Foo Bar", listOf(
            LegadoBatchSearch.Probe(old, LegadoBatchSearch.Status.RESULTS,
                listOf(original.seed(), alternate)),
            LegadoBatchSearch.Probe(other, LegadoBatchSearch.Status.RESULTS, listOf(transient)),
            LegadoBatchSearch.Probe(disabled, LegadoBatchSearch.Status.RESULTS,
                listOf(book(disabled, "foo bar", "Writer", "disabled"))),
        ))
        assertEquals(listOf(alternate), OnlineNovelSourceReplacement.match(original, report).map { it.book })
    }
}
