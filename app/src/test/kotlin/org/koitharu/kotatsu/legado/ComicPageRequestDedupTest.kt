package org.koitharu.kotatsu.legado

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicPageRequestDedupTest {

    @Test
    fun concurrentSamePageMissesReuseTheFirstSuccessfulCacheWrite() = runBlocking {
        val gate = IllustrationLoadGate<String>(parallelism = 2)
        val cache = mutableMapOf<String, String>()
        val firstFetchStarted = CompletableDeferred<Unit>()
        val releaseFetch = CompletableDeferred<Unit>()
        var networkRequests = 0

        suspend fun loadPage(): String = gate.withKey("source/chapter/page-1") {
            cache["page-1"] ?: run {
                networkRequests++
                firstFetchStarted.complete(Unit)
                releaseFetch.await()
                "decoded-page".also { cache["page-1"] = it }
            }
        }

        val foreground = async { loadPage() }
        firstFetchStarted.await()
        val prefetch = async { loadPage() }
        yield()

        assertFalse(prefetch.isCompleted)
        assertEquals(1, networkRequests)

        releaseFetch.complete(Unit)
        assertEquals("decoded-page", foreground.await())
        assertEquals("decoded-page", prefetch.await())
        assertEquals(1, networkRequests)
        assertEquals(0, gate.activeKeys())
    }

    @Test
    fun cancellingOneWaiterDoesNotStrandTheNextForegroundRequest() = runBlocking {
        val gate = IllustrationLoadGate<String>(parallelism = 2)
        val firstEntered = CompletableDeferred<Unit>()

        val prefetch = launch {
            gate.withKey("source/chapter/page-2") {
                firstEntered.complete(Unit)
                awaitCancellation()
            }
        }
        firstEntered.await()

        val foreground = async {
            gate.withKey("source/chapter/page-2") { "foreground-page" }
        }
        yield()
        assertFalse(foreground.isCompleted)

        prefetch.cancelAndJoin()
        assertEquals("foreground-page", foreground.await())
        assertEquals(0, gate.activeKeys())
    }

    @Test
    fun failedPageRequestCanBeRetriedWithoutRetainingItsKey() = runBlocking {
        val gate = IllustrationLoadGate<String>(parallelism = 2)

        val failed = runCatching {
            gate.withKey("source/chapter/page-3") {
                error("simulated transport failure")
            }
        }
        assertTrue(failed.isFailure)
        assertEquals(0, gate.activeKeys())

        assertEquals(
            "retry-success",
            gate.withKey("source/chapter/page-3") { "retry-success" },
        )
        assertEquals(0, gate.activeKeys())
    }
}
