package org.koitharu.kotatsu.legado

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OnlineNovelCacheBatchTest {
    @Test fun rangeIsOneBasedBoundedAndInclusive() {
        assertEquals(0..19, OnlineNovelCacheBatch.range(1, 20, 200))
        assertEquals(199..199, OnlineNovelCacheBatch.range(200, 200, 200))
        assertNull(OnlineNovelCacheBatch.range(0, 1, 200))
        assertNull(OnlineNovelCacheBatch.range(1, 21, 200))
        assertNull(OnlineNovelCacheBatch.range(2, 1, 200))
        assertNull(OnlineNovelCacheBatch.range(199, 201, 200))
    }

    @Test fun stopDoesNotStartRemainingChapters() = runBlocking {
        var stop = false
        val calls = mutableListOf<String>()
        val report = OnlineNovelCacheBatch.run(listOf("a", "b", "c"), { stop }, {},
            prepare = {
                calls.add(it)
                stop = true
                OnlineNovelCacheBatch.Outcome.WRITTEN
            },
            retained = { setOf("a") },
            directoryRetained = { true })
        assertEquals(listOf("a"), calls)
        assertTrue(report.stopped)
        assertEquals(1, report.progress.processed)
        assertEquals(1, report.retained)
    }

    @Test fun reportsFailuresAndRechecksRetentionInsteadOfEquatingWritesWithSuccess() = runBlocking {
        val updates = mutableListOf<OnlineNovelCacheBatch.Progress>()
        val report = OnlineNovelCacheBatch.run(listOf("a", "b", "c"), { false }, { updates.add(it) },
            prepare = {
                when (it) {
                    "a" -> OnlineNovelCacheBatch.Outcome.WRITTEN
                    "b" -> OnlineNovelCacheBatch.Outcome.REUSED
                    else -> error("fixture failure")
                }
            },
            retained = { setOf("b", "unrelated") },
            directoryRetained = { false })
        assertEquals(listOf(0, 1, 2, 3), updates.map { it.processed })
        assertEquals(OnlineNovelCacheBatch.Progress(3, 3, 1, 1, 1), report.progress)
        assertEquals(1, report.retained)
        assertFalse(report.directoryRetained)
        assertFalse(report.stopped)
    }
}
