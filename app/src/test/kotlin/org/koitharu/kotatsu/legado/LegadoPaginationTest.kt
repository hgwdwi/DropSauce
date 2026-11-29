package org.koitharu.kotatsu.legado

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegadoPaginationTest {

    @Test
    fun collectsPagesOnceAndIgnoresCycles() = runBlocking {
        val fetched = ArrayList<String>()
        val pages = mapOf(
            "https://example.com/1" to "one",
            "https://example.com/2" to "two",
        )

        val result = LegadoPagination.collect(
            firstUrl = "https://example.com/1",
            limit = 5,
            fetch = { url ->
                fetched += url
                requireNotNull(pages[url])
            },
            extract = { html, _ -> html },
            next = { _, url ->
                when (url) {
                    "https://example.com/1" -> listOf("https://example.com/2")
                    "https://example.com/2" -> listOf("https://example.com/1", "https://example.com/2")
                    else -> emptyList()
                }
            },
        )

        assertEquals(listOf("one", "two"), result)
        assertEquals(listOf("https://example.com/1", "https://example.com/2"), fetched)
    }

    @Test
    fun usesProvidedFirstPageWithoutFetchingItAgain() = runBlocking {
        val fetched = ArrayList<String>()
        val result = LegadoPagination.collect(
            firstUrl = "https://example.com/toc",
            firstPage = "first",
            limit = 2,
            fetch = { url -> fetched += url; "second" },
            extract = { html, _ -> html },
            next = { _, url ->
                if (url.endsWith("/toc")) listOf("https://example.com/toc?page=2") else emptyList()
            },
        )

        assertEquals(listOf("first", "second"), result)
        assertEquals(listOf("https://example.com/toc?page=2"), fetched)
    }

    @Test
    fun rejectsPaginationBeyondConfiguredPageLimit() = runBlocking {
        val failure = runCatching {
            LegadoPagination.collect(
                firstUrl = "https://example.com/1",
                limit = 1,
                fetch = { "page" },
                extract = { html, _ -> html },
                next = { _, _ -> listOf("https://example.com/2") },
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun rejectsInvalidPageLimit() = runBlocking {
        val failure = runCatching {
            LegadoPagination.collect(
                firstUrl = "https://example.com/1",
                limit = 101,
                fetch = { "page" },
                extract = { html, _ -> html },
                next = { _, _ -> emptyList() },
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }
}
