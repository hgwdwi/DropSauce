package org.koitharu.kotatsu.comic.source

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicSourcePaginationTest {

    @Test
    fun legacyAdapterSupportsFirstPageButDoesNotInventContinuation() = runBlocking {
        val adapter = PagedFakeAdapter("legacy", pagination = false)
        val engine = ComicSourceEngine(listOf(adapter))

        val first = engine.searchPage("legacy", "one piece")

        assertEquals(listOf("legacy-1"), first.works.map { it.title })
        assertNull(first.next)
        assertEquals(1, first.totalCount)
    }

    @Test
    fun continuationLoadsOnlyTheRequestedSourceAndPreservesSourceIdentity() = runBlocking {
        val firstAdapter = PagedFakeAdapter("first", pagination = true)
        val secondAdapter = PagedFakeAdapter("second", pagination = true)
        val engine = ComicSourceEngine(listOf(firstAdapter, secondAdapter))

        val first = engine.searchPage("first", "one piece")
        val next = requireNotNull(first.next)
        val second = engine.searchPage("first", "one piece", next)

        assertEquals(listOf("first-1"), first.works.map { it.title })
        assertEquals(listOf("first-2"), second.works.map { it.title })
        assertNull(second.next)
        assertEquals(listOf(null, "page-2"), firstAdapter.tokens)
        assertTrue(secondAdapter.tokens.isEmpty())
    }

    @Test
    fun firstPagesLoadConcurrentlyAndPreserveSelectedSourceOrder() = runBlocking {
        val first = PagedFakeAdapter("first", pagination = true)
        val second = PagedFakeAdapter("second", pagination = true)
        val engine = ComicSourceEngine(listOf(first, second))

        val sections = engine.searchPages("one piece", listOf("second", "first"))

        assertEquals(listOf("second", "first"), sections.map { it.source.id })
        assertEquals(listOf("second-1"), sections[0].works.map { it.title })
        assertEquals(listOf("first-1"), sections[1].works.map { it.title })
        assertEquals(listOf(null), second.tokens)
        assertEquals(listOf(null), first.tokens)
    }

    @Test
    fun duplicateWorksAcrossPagesAreRemovedWithinTheSameSource() = runBlocking {
        val adapter = PagedFakeAdapter(
            id = "first",
            pagination = true,
            duplicateOnSecondPage = true,
        )
        val engine = ComicSourceEngine(listOf(adapter))

        val first = engine.searchPage("first", "one piece")
        val second = engine.searchPage("first", "one piece", requireNotNull(first.next))

        assertEquals(listOf("first-1"), first.works.map { it.title })
        assertEquals(listOf("first-2"), second.works.map { it.title })
    }

    @Test
    fun repeatedOnlyPageStopsFurtherPagination() = runBlocking {
        val adapter = PagedFakeAdapter(
            id = "first",
            pagination = true,
            alwaysReturnToken = true,
            duplicateOnlySecondPage = true,
        )
        val engine = ComicSourceEngine(listOf(adapter))
        val first = engine.searchPage("first", "one piece")
        val second = engine.searchPage("first", "one piece", requireNotNull(first.next))

        assertTrue(second.works.isEmpty())
        assertNull(second.next)
    }

    @Test
    fun repeatedCursorStopsEvenWhenNewWorksAreReturned() = runBlocking {
        val adapter = PagedFakeAdapter("first", pagination = true, alwaysReturnToken = true)
        val engine = ComicSourceEngine(listOf(adapter))
        val first = engine.searchPage("first", "one piece")
        val second = engine.searchPage("first", "one piece", requireNotNull(first.next))

        assertEquals(listOf("first-2"), second.works.map { it.title })
        assertNull(second.failure)
        assertNull(second.next)
        assertEquals(listOf(null, "page-2"), adapter.tokens)
    }

    @Test
    fun cyclicCursorStopsAndPreservesFinalPage() = runBlocking {
        val adapter = PagedFakeAdapter("first", pagination = true, cycleTokens = true)
        val engine = ComicSourceEngine(listOf(adapter))
        val first = engine.searchPage("first", "one piece")
        val second = engine.searchPage("first", "one piece", requireNotNull(first.next))
        val third = engine.searchPage("first", "one piece", requireNotNull(second.next))

        assertEquals(listOf("first-3"), third.works.map { it.title })
        assertNull(third.failure)
        assertNull(third.next)
        assertEquals(listOf(null, "page-2", "page-3"), adapter.tokens)
    }

    @Test
    fun continuationCannotBeReplayedForAnotherSourceOrQuery() = runBlocking {
        val first = PagedFakeAdapter("first", pagination = true)
        val second = PagedFakeAdapter("second", pagination = true)
        val engine = ComicSourceEngine(listOf(first, second))
        val token = requireNotNull(engine.searchPage("first", "one piece").next)

        assertTrue(runCatching { engine.searchPage("second", "one piece", token) }.isFailure)
        assertTrue(runCatching { engine.searchPage("first", "naruto", token) }.isFailure)
        assertEquals(listOf(null), first.tokens)
        assertTrue(second.tokens.isEmpty())
    }

    @Test
    fun continuationFromOldEngineIsRejectedAfterRegistryRefresh() = runBlocking {
        val oldEngine = ComicSourceEngine(listOf(PagedFakeAdapter("first", pagination = true)))
        val token = requireNotNull(oldEngine.searchPage("first", "one piece").next)
        val refreshedEngine = ComicSourceEngine(listOf(PagedFakeAdapter("first", pagination = true)))

        assertTrue(runCatching {
            refreshedEngine.searchPage("first", "one piece", token)
        }.isFailure)
    }

    @Test
    fun disabledSourceCannotContinuePreviouslyIssuedToken() = runBlocking {
        val adapter = PagedFakeAdapter("first", pagination = true)
        val engine = ComicSourceEngine(listOf(adapter))
        val token = requireNotNull(engine.searchPage("first", "one piece").next)
        adapter.enabled = false

        val result = engine.searchPage("first", "one piece", token)

        assertEquals(ComicSourceFailure.DISABLED, result.failure)
        assertTrue(adapter.tokens.size == 1)
    }

    @Test
    fun adapterCannotReturnContinuationWithoutDeclaringPagination() = runBlocking {
        val adapter = PagedFakeAdapter("legacy", pagination = false, alwaysReturnToken = true)
        val result = ComicSourceEngine(listOf(adapter)).searchPage("legacy", "one piece")

        assertEquals(ComicSourceFailure.REQUEST_FAILED, result.failure)
        assertTrue(result.works.isEmpty())
    }

    private class PagedFakeAdapter(
        private val id: String,
        private val pagination: Boolean,
        private val alwaysReturnToken: Boolean = false,
        private val duplicateOnSecondPage: Boolean = false,
        private val duplicateOnlySecondPage: Boolean = false,
        private val cycleTokens: Boolean = false,
    ) : ComicSourceAdapter {
        var enabled: Boolean = true
        val tokens = mutableListOf<String?>()

        override val descriptor: ComicSourceDescriptor get() = ComicSourceDescriptor(
            id = id,
            name = "Source $id",
            kind = ComicSourceKind.MIHON_EXTENSION,
            enabled = enabled,
            trust = ComicSourceTrust.COMMUNITY,
            capabilities = buildSet {
                add(ComicSourceCapability.SEARCH)
                add(ComicSourceCapability.CHAPTERS)
                add(ComicSourceCapability.PAGES)
                if (pagination) add(ComicSourceCapability.PAGINATION)
            },
        )

        override suspend fun search(query: String): List<ComicWork> =
            listOf(ComicWork(id, "$id-1", "https://$id.example/1"))

        override suspend fun searchPage(query: String, continuationToken: String?): ComicAdapterSearchPage {
            tokens += continuationToken
            val page = when (continuationToken) {
                null -> 1
                "page-3" -> 3
                else -> 2
            }
            val next = when {
                cycleTokens -> if (page == 2) "page-3" else "page-2"
                alwaysReturnToken || (pagination && page == 1) -> "page-2"
                else -> null
            }
            val works = when {
                page == 2 && duplicateOnlySecondPage ->
                    listOf(ComicWork(id, "$id-1", "https://$id.example/1"))
                page == 2 && duplicateOnSecondPage -> listOf(
                    ComicWork(id, "$id-1", "https://$id.example/1"),
                    ComicWork(id, "$id-2", "https://$id.example/2"),
                )
                else -> listOf(ComicWork(id, "$id-$page", "https://$id.example/$page"))
            }
            return ComicAdapterSearchPage(
                works = works,
                nextToken = next,
                totalCount = if (cycleTokens) 3 else if (pagination) 2 else 1,
            )
        }

        override suspend fun chapters(work: ComicWork): List<ComicChapter> = emptyList()
        override suspend fun pages(chapter: ComicChapter): List<ComicPage> = emptyList()
    }
}
