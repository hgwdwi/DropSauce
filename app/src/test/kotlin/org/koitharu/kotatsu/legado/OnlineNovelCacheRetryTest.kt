package org.koitharu.kotatsu.legado

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class OnlineNovelCacheRetryTest {
    @Test fun missingIncludesFailedAndUnprocessedChapters() = runBlocking {
        var stop = false
        val report = OnlineNovelCacheBatch.run(
            listOf("a", "b", "c"), stop = { stop }, onProgress = {},
            prepare = { url ->
                if (url == "a") OnlineNovelCacheBatch.Outcome.WRITTEN
                else { stop = true; OnlineNovelCacheBatch.Outcome.FAILED }
            },
            retained = { setOf("a") }, directoryRetained = { true },
        )
        assertEquals(listOf("b", "c"), report.missingUrls)
    }

    @Test fun evictedChapterRemainsMissingDespiteSuccessfulWrite() = runBlocking {
        val report = OnlineNovelCacheBatch.run(
            listOf("a"), stop = { false }, onProgress = {},
            prepare = { OnlineNovelCacheBatch.Outcome.WRITTEN },
            retained = { emptySet() }, directoryRetained = { true },
        )
        assertEquals(listOf("a"), report.missingUrls)
    }
}
