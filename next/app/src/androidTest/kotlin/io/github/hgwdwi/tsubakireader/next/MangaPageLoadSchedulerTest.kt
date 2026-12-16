package io.github.hgwdwi.tsubakireader.next

import io.github.hgwdwi.tsubakireader.next.reader.MangaPageLoadScheduler
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderSession
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail
import io.github.hgwdwi.tsubakireader.next.source.MangaPageRef
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchHit
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchRequest
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import io.github.hgwdwi.tsubakireader.next.source.SourceTestReport
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class MangaPageLoadSchedulerTest {
    @Test
    fun prefetchIsSequentialAndLoadsAtMostTwoPagesAhead() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = fixtureSession()
        val loaded = Collections.synchronizedList(mutableListOf<Int>())
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val completed = CompletableDeferred<Unit>()
        val scheduler = MangaPageLoadScheduler(scope) { _, page ->
            val now = active.incrementAndGet()
            peak.updateAndGet { previous -> maxOf(previous, now) }
            try {
                loaded.add(page)
                delay(25)
                if (loaded.size == 2) completed.complete(Unit)
            } finally {
                active.decrementAndGet()
            }
        }

        try {
            scheduler.schedule(session, 0)
            withTimeout(3_000) { completed.await() }
            assertEquals(listOf(1, 2), loaded.toList())
            assertEquals("Only one speculative request may be active", 1, peak.get())
        } finally {
            scheduler.cancelAll()
            scope.cancel()
        }
    }

    @Test
    fun newerReadingPositionCancelsOldPrefetchPlan() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = fixtureSession()
        val firstStarted = CompletableDeferred<Unit>()
        val firstCancelled = CompletableDeferred<Unit>()
        val latestPlanCompleted = CompletableDeferred<Unit>()
        val loaded = Collections.synchronizedList(mutableListOf<Int>())
        val scheduler = MangaPageLoadScheduler(scope) { _, page ->
            loaded.add(page)
            if (page == 1) {
                firstStarted.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    firstCancelled.complete(Unit)
                }
            }
            if (page == 6) latestPlanCompleted.complete(Unit)
        }

        try {
            scheduler.schedule(session, 0)
            withTimeout(3_000) { firstStarted.await() }

            scheduler.schedule(session, 4)
            withTimeout(3_000) { firstCancelled.await() }
            withTimeout(3_000) { latestPlanCompleted.await() }

            assertEquals(listOf(1, 5, 3, 6), loaded.toList())
            assertFalse("The stale plan must not continue to page 2", loaded.contains(2))
        } finally {
            scheduler.cancelAll()
            scope.cancel()
        }
    }

    @Test
    fun prefetchWarmsNextThenPreviousThenFartherWithoutIncludingCurrentPage() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val loaded = Collections.synchronizedList(mutableListOf<Int>())
        val completed = CompletableDeferred<Unit>()
        val scheduler = MangaPageLoadScheduler(scope) { _, page ->
            loaded.add(page)
            if (loaded.size == 3) completed.complete(Unit)
        }

        try {
            scheduler.schedule(fixtureSession(), 4)
            withTimeout(3_000) { completed.await() }
            assertEquals(listOf(5, 3, 6), loaded.toList())
            assertFalse(loaded.contains(4))
        } finally {
            scheduler.cancelAll()
            scope.cancel()
        }
    }

    @Test
    fun replacementPlanWaitsForNonCooperativeOldFetchToFinish() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = fixtureSession()
        val firstStarted = CompletableDeferred<Unit>()
        val releaseFirst = CompletableDeferred<Unit>()
        val latestStarted = CompletableDeferred<Unit>()
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val scheduler = MangaPageLoadScheduler(scope) { _, page ->
            val now = active.incrementAndGet()
            peak.updateAndGet { previous -> maxOf(previous, now) }
            try {
                if (page == 1) {
                    firstStarted.complete(Unit)
                    withContext(NonCancellable) { releaseFirst.await() }
                } else if (page == 5) {
                    latestStarted.complete(Unit)
                }
            } finally {
                active.decrementAndGet()
            }
        }

        try {
            scheduler.schedule(session, 0)
            withTimeout(3_000) { firstStarted.await() }

            scheduler.schedule(session, 4)
            delay(80)
            assertFalse("The replacement must wait while the old socket operation is unwinding",
                latestStarted.isCompleted)

            releaseFirst.complete(Unit)
            withTimeout(3_000) { latestStarted.await() }
            assertEquals("Replacement plans must never overlap speculative network work", 1, peak.get())
        } finally {
            releaseFirst.complete(Unit)
            scheduler.cancelAll()
            scope.cancel()
        }
    }

    @Test
    fun visiblePageCanCancelSpeculativeRequestImmediately() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val scheduler = MangaPageLoadScheduler(scope) { _, _ ->
            started.complete(Unit)
            try {
                awaitCancellation()
            } finally {
                cancelled.complete(Unit)
            }
        }

        try {
            scheduler.schedule(fixtureSession(), 0)
            withTimeout(3_000) { started.await() }
            scheduler.cancelPrefetch()
            withTimeout(3_000) { cancelled.await() }
            assertTrue(cancelled.isCompleted)
        } finally {
            scheduler.cancelAll()
            scope.cancel()
        }
    }

    private fun fixtureSession(pageCount: Int = 8): MangaReaderSession {
        val source = SourceDescriptor(
            id = "page-scheduler-fixture",
            name = "Page scheduler fixture",
            baseUrl = "https://page-scheduler.example/",
            rawConfiguration = "{}",
            enabled = false,
        )
        val chapter = MangaChapter(
            title = "Scheduler fixture chapter",
            url = "https://page-scheduler.example/chapter/1",
            order = 0,
        )
        val engine = object : MangaSourceEngine {
            override val engineId = "page-scheduler-fixture"
            override suspend fun test(source: SourceDescriptor): SourceTestReport = error("unused")
            override suspend fun search(
                source: SourceDescriptor,
                request: MangaSearchRequest,
            ): List<MangaSearchHit> = error("unused")
            override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail =
                error("unused")
            override suspend fun loadChapters(
                source: SourceDescriptor,
                detail: MangaDetail,
            ): List<MangaChapter> = error("unused")
            override suspend fun loadPages(
                source: SourceDescriptor,
                chapter: MangaChapter,
            ): List<MangaPageRef> = error("unused")
            override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray =
                error("unused")
        }
        return MangaReaderSession(
            source = source,
            revision = "scheduler-v1",
            engine = engine,
            bookTitle = "Scheduler fixture",
            bookKey = "https://page-scheduler.example/book",
            chapters = listOf(chapter),
            chapterIndex = 0,
            pages = (0 until pageCount).map {
                MangaPageRef(it, "https://page-scheduler.example/page/$it.png")
            },
        )
    }
}
