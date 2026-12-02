package org.koitharu.kotatsu.legado

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

/** Deterministic high-concurrency tests for the request gate and bounded page cache. */
class ComicPageStressTest {

    @Test
    fun twoHundredFiftySixSamePageMissesShareOneFetch() = runBlocking {
        val gate = IllustrationLoadGate<String>(parallelism = 2)
        val fetchStarted = CompletableDeferred<Unit>()
        val releaseFetch = CompletableDeferred<Unit>()
        var networkRequests = 0
        var cachedPage: String? = null

        val waiters = (0 until 256).map {
            async(start = CoroutineStart.UNDISPATCHED) {
                gate.withKey("source/book/chapter/page-1") {
                    cachedPage ?: run {
                        networkRequests++
                        fetchStarted.complete(Unit)
                        releaseFetch.await()
                        "decoded-page".also { cachedPage = it }
                    }
                }
            }
        }

        fetchStarted.await()
        assertEquals(1, networkRequests)
        assertEquals(1, gate.activeKeys())

        releaseFetch.complete(Unit)
        assertTrue(waiters.awaitAll().all { it == "decoded-page" })
        assertEquals(1, networkRequests)
        assertEquals(0, gate.activeKeys())
    }

    @Test
    fun twoHundredDistinctPagesNeverExceedThreeConcurrentDecodes() = runBlocking {
        val parallelism = 3
        val gate = IllustrationLoadGate<String>(parallelism)
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val firstWaveStarted = CompletableDeferred<Unit>()
        val releaseWave = CompletableDeferred<Unit>()

        val requests = (0 until 200).map { index ->
            async(start = CoroutineStart.UNDISPATCHED) {
                gate.withKey("source/chapter/page-$index") {
                    gate.withDecodePermit {
                        val current = active.incrementAndGet()
                        peak.updateAndGet { previous -> maxOf(previous, current) }
                        if (current == parallelism) firstWaveStarted.complete(Unit)
                        try {
                            releaseWave.await()
                            index
                        } finally {
                            active.decrementAndGet()
                        }
                    }
                }
            }
        }

        firstWaveStarted.await()
        assertEquals(parallelism, peak.get())
        releaseWave.complete(Unit)
        assertEquals((0 until 200).toSet(), requests.awaitAll().toSet())
        assertEquals(0, active.get())
        assertEquals(0, gate.activeKeys())
        assertTrue(peak.get() <= parallelism)
    }

    @Test
    fun tenThousandPageCacheOperationsStayInsideBothBudgets() {
        val maxBytes = 2L * 1024 * 1024
        val cache = MangaReaderCache<Int>(maxBytes, 3) { it.toLong() * 1024L }

        for (page in 1..10_000) {
            cache.put(page, 1024)
            if (page % 3 == 0) cache.get(page - 1)
            assertTrue("cache byte budget exceeded at page $page", cache.bytes <= maxBytes)
            assertTrue("cache entry budget exceeded at page $page", cache.size <= 3)
        }

        cache.trimToBytes(512)
        assertEquals(0, cache.size)
        assertEquals(0L, cache.bytes)
        cache.put(10_001, 128)
        assertEquals(128, cache.get(10_001))
        cache.clear()
        assertEquals(0, cache.size)
        assertEquals(0L, cache.bytes)
    }
}
