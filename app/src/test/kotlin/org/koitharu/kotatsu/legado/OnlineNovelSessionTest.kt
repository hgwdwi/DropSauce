package org.koitharu.kotatsu.legado

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class OnlineNovelSessionTest {
    private val chapters = (1..4).map { LegadoCssReader.Chapter("Chapter $it", "https://example.com/$it") }

    @Test fun openAndMoveRespectDirectoryBounds() = runBlocking {
        val session = OnlineNovelSession(chapters, { it.title })
        assertNull(session.move(1))
        val first = session.open()
        assertEquals(0, first.index)
        assertFalse(first.hasPrevious)
        assertTrue(first.hasNext)
        assertNull(session.move(-1))
        assertEquals(1, session.move(1)?.index)
        assertEquals(3, session.open(3).index)
        assertFalse(session.snapshot()!!.hasNext)
        assertNull(session.move(1))
    }

    @Test fun prefetchDoesNotChangePositionAndAvoidsRepeatFetch() = runBlocking {
        val calls = mutableListOf<String>()
        val session = OnlineNovelSession(chapters, { calls.add(it.url); it.title })
        val first = session.open()
        assertTrue(session.prefetchNext())
        assertEquals(first, session.snapshot())
        assertTrue(session.prefetchNext())
        assertEquals(1, session.move(1)?.index)
        assertEquals(listOf(chapters[0].url, chapters[1].url), calls)
    }

    @Test fun failedLoadAndCancellationPreserveCurrentPosition() = runBlocking {
        val session = OnlineNovelSession(chapters, {
            when (it.url) {
                chapters[1].url -> throw IOException("offline")
                chapters[2].url -> throw CancellationException("cancelled")
                else -> it.title
            }
        })
        val first = session.open()
        assertTrue(runCatching { session.move(1) }.exceptionOrNull() is IOException)
        assertEquals(first, session.snapshot())
        assertTrue(runCatching { session.open(2) }.exceptionOrNull() is CancellationException)
        assertEquals(first, session.snapshot())
    }

    @Test fun restoreUsesStableUrlAndClampsOffset() = runBlocking {
        val session = OnlineNovelSession(chapters.reversed(), { "abcd" })
        val restored = session.restore(OnlineNovelSession.Position(chapters.first().url, 99))!!
        assertEquals(3, restored.index)
        assertEquals(4, restored.position.characterOffset)
        assertNull(session.restore(OnlineNovelSession.Position("missing", 2)))
        assertEquals(restored, session.snapshot())
        assertNull(session.updateOffset(chapters[1].url, 3))
        assertEquals(0, session.updateOffset(chapters.first().url, -2)?.characterOffset)
    }

    @Test fun cacheEvictsLeastRecentlyUsedByChapterCount() = runBlocking {
        val calls = mutableListOf<String>()
        val session = OnlineNovelSession(chapters, { calls.add(it.url); it.title }, cacheLimitChapters = 2)
        session.open(0)
        session.open(1)
        session.open(0)
        session.open(2)
        session.open(0)
        session.open(1)
        assertEquals(listOf(0, 1, 2, 1).map { chapters[it].url }, calls)
    }

    @Test fun cacheRespectsCharacterBudgetAndSkipsOversizedEntries() = runBlocking {
        val calls = mutableListOf<String>()
        val session = OnlineNovelSession(chapters, {
            calls.add(it.url)
            if (it == chapters[2]) "123456" else "123"
        }, cacheLimitChars = 5)
        session.open(0)
        session.open(1)
        session.open(0)
        session.open(2)
        session.open(2)
        assertEquals(listOf(0, 1, 0, 2, 2).map { chapters[it].url }, calls)
    }

    @Test fun invalidChapterDoesNotReplaceCurrentPage() = runBlocking {
        val session = OnlineNovelSession(chapters, { if (it == chapters[1]) " " else "text" })
        val first = session.open()
        assertTrue(runCatching { session.move(1) }.exceptionOrNull() is IllegalArgumentException)
        assertEquals(first, session.snapshot())
    }

    @Test fun duplicateUrlsRejectedAtConstruction() {
        assertThrows(IllegalArgumentException::class.java) {
            OnlineNovelSession(listOf(chapters[0], chapters[0]), { "text" })
        }
    }

    @Test fun cancelledNonCooperativeLoaderCannotPublishOrCacheChapter() = runBlocking {
        var attempts = 0
        val session = OnlineNovelSession(chapters, { chapter ->
            if (chapter == chapters[1]) {
                attempts++
                if (attempts == 1) kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]?.cancel()
            }
            chapter.title
        })
        val first = session.open()
        val child = kotlinx.coroutines.CoroutineScope(coroutineContext).launch {
            session.open(1)
        }
        child.join()
        assertTrue(child.isCancelled)
        assertEquals(first, session.snapshot())
        assertEquals(1, session.open(1).index)
        assertEquals(2, attempts)
    }
}
