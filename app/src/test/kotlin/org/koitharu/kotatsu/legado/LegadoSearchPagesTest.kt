package org.koitharu.kotatsu.legado

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class LegadoSearchPagesTest {
    private fun book(i: Int) = LegadoCssReader.Book("Book $i", "https://example.com/book/$i")
    @Test fun mergePreservesFirstResultAndOrder() {
        val first = LegadoSearchPages.first("term", listOf(book(1), book(2)), true)
        val next = first.append(listOf(book(2).copy(title = "Changed"), book(3)), true)
        assertEquals(2, next.page)
        assertEquals(listOf(book(1), book(2), book(3)), next.books)
        assertTrue(next.canLoadMore)
        assertEquals(1, first.page)
        assertEquals(2, first.books.size)
    }

    @Test fun emptyRepeatedAndIdenticalRequestStopPaging() {
        val first = LegadoSearchPages.first("term", listOf(book(1)), true)
        assertEquals(LegadoSearchPages.Stop.EMPTY, first.append(emptyList(), true).stop)
        assertEquals(LegadoSearchPages.Stop.REPEATED, first.append(listOf(book(1)), true).stop)
        assertEquals(LegadoSearchPages.Stop.SAME_REQUEST,
            LegadoSearchPages.first("term", listOf(book(1)), false).stop)
        assertFalse(LegadoSearchPages.first("term", emptyList(), true).canLoadMore)
    }

    @Test fun enforcesResultAndPageLimits() {
        val large = LegadoSearchPages.first("term", (1..201).map(::book), true)
        assertEquals(200, large.books.size)
        assertEquals(LegadoSearchPages.Stop.LIMIT, large.stop)
        var pages = LegadoSearchPages.first("term", listOf(book(1)), true)
        for (i in 2..20) pages = pages.append(listOf(book(i)), true)
        assertEquals(20, pages.page)
        assertFalse(pages.canLoadMore)
        assertTrue(runCatching { pages.append(listOf(book(21)), true) }.isFailure)
    }

    private fun reader(template: String): LegadoHttpReader {
        val source = buildJsonObject {
            put("bookSourceName", "Fixture")
            put("bookSourceUrl", "https://example.com")
            put("searchUrl", template)
            putJsonObject("ruleSearch") {
                put("bookList", "@css:.book")
                put("name", "@css:h2@text")
                put("bookUrl", "@css:a@href")
            }
            putJsonObject("ruleToc") {
                put("chapterList", "@css:.chapter")
                put("chapterName", "@css:a@text")
                put("chapterUrl", "@css:a@href")
            }
            putJsonObject("ruleContent") { put("content", "@css:#content@html") }
        }
        return LegadoHttpReader(LegadoSourcePreflight.inspect(source.toString()).single())
    }

    @Test fun detectsDifferentGetAndPostRequestsWithoutNetwork() {
        assertFalse(reader("/search?q={{key}}").hasDistinctNextSearchRequest("term", 1))
        assertTrue(reader("/search?q={{key}}&p={{page}}").hasDistinctNextSearchRequest("term", 1))
        assertTrue(reader("""/search,{"method":"POST","body":"q={{key}}&p={{page}}"}""")
            .hasDistinctNextSearchRequest("term", 1))
        assertFalse(reader("/search?q={{key}}&p={{page*0}}").hasDistinctNextSearchRequest("term", 1))
        assertFalse(reader("/search?q={{key}}&p={{page}}").hasDistinctNextSearchRequest("term", 20))
    }

    @Test fun excessivePendingLinksFailBeforeFetchingThem() = runBlocking {
        val fetched = ArrayList<String>()
        val result = runCatching {
            LegadoPagination.collect("first", limit = 3,
                fetch = { fetched.add(it); it },
                extract = { page, _ -> page },
                next = { _, _ -> listOf("second", "third", "fourth") })
        }
        assertTrue(result.isFailure)
        assertEquals(listOf("first"), fetched)
    }
}
