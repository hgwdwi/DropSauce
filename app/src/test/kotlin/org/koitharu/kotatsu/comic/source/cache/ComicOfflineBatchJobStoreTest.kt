package org.koitharu.kotatsu.comic.source.cache

import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

class ComicOfflineBatchJobStoreTest {

    @get:Rule
    val directory = TemporaryFolder()

    private val registrySourceId = UUID.randomUUID().toString()
    private val sourceScope = "$registrySourceId\n{\"schemaVersion\":1}\nhttps://cdn.example/"
    private val workUrl = "https://reader.example/work/one"
    private val workTitle = "Persistent Work"

    private val chapters = listOf(
        ComicChapter(
            sourceId = "custom-css:$registrySourceId",
            workUrl = workUrl,
            title = "Chapter 1",
            url = "https://reader.example/chapter/1",
            ordinal = 0,
        ),
        ComicChapter(
            sourceId = "custom-css:$registrySourceId",
            workUrl = workUrl,
            title = "Chapter 2",
            url = "https://reader.example/chapter/2",
            ordinal = 1,
        ),
    )

    private fun store() = ComicOfflineBatchJobStore(directory.root)

    @Test
    fun createAndReopenPersistsOrderedQueueWithoutRawSourceConfiguration() {
        val firstStore = store()
        val job = firstStore.create(
            registrySourceId = registrySourceId,
            sourceScope = sourceScope,
            workUrl = workUrl,
            workTitle = workTitle,
            chapters = chapters.reversed(),
        )

        val reopened = store().get(job.id)

        assertEquals(job.id, reopened?.id)
        assertEquals(registrySourceId, reopened?.registrySourceId)
        assertEquals(ComicOfflineBatchJobState.QUEUED, reopened?.state)
        assertEquals(listOf(0, 1), reopened?.chapters?.map { it.ordinal })
        assertEquals(ComicOfflineBatchJobStore.fingerprint(sourceScope), reopened?.sourceScopeHash)
        val persistedText = directory.root.walkTopDown()
            .filter { it.isFile && it.extension == "json" }
            .single()
            .readText()
        assertFalse(persistedText.contains(sourceScope))
        assertTrue(persistedText.contains("\"schemaVersion\":1"))
    }

    @Test
    fun preventsTwoActiveQueuesForTheSameComicWork() {
        val jobStore = store()
        val first = jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, chapters)
        val queuedFailure = runCatching {
            jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, chapters)
        }.exceptionOrNull()
        assertTrue(queuedFailure is IllegalArgumentException)

        jobStore.markRunning(first.id)
        val runningFailure = runCatching {
            jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, chapters)
        }.exceptionOrNull()
        assertTrue(runningFailure is IllegalArgumentException)

        jobStore.markCancelled(first.id)
        val next = jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, chapters)
        assertTrue(next.id != first.id)
    }

    @Test
    fun sourceConfigurationFingerprintMustMatchBeforeWorkerCanResume() {
        val jobStore = store()
        val job = jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, chapters)

        jobStore.requireSourceScopeMatches(job.id, sourceScope)
        val failure = runCatching {
            jobStore.requireSourceScopeMatches(job.id, "$sourceScope\\nchanged")
        }.exceptionOrNull()

        assertTrue(failure is ComicOfflineBatchSourceChangedException)
        jobStore.markRunning(job.id)
        jobStore.markFailed(job.id, failure?.javaClass?.simpleName ?: "Exception")
        val retryFailure = runCatching { jobStore.prepareRetry(job.id) }.exceptionOrNull()
        assertTrue(retryFailure is IllegalArgumentException)
    }

    @Test
    fun progressAndPartialFailureSurviveReopenAndRetryResetsOnlyJobProgress() {
        val job = store().create(registrySourceId, sourceScope, workUrl, workTitle, chapters)
        val jobStore = store()
        jobStore.markRunning(job.id)
        jobStore.updateProgress(
            job.id,
            ComicOfflineBatchDownloadProgress(
                completedChapters = 0,
                totalChapters = 2,
                currentChapterTitle = "Chapter 1",
                downloadedPages = 1,
                totalPages = 2,
                downloadedBytes = 1234L,
                failedChapters = 0,
            ),
        )
        val partial = jobStore.markCompleted(
            job.id,
            ComicOfflineBatchDownloadResult(
                completedChapters = 1,
                totalChapters = 2,
                downloadedPages = 3,
                totalPages = 4,
                downloadedBytes = 4096L,
                failures = listOf(ComicOfflineBatchChapterFailure("Chapter 2", "IOException")),
            ),
        )

        assertEquals(ComicOfflineBatchJobState.PARTIAL_FAILURE, partial.state)
        assertEquals("Chapter 2", partial.failures.single().chapterTitle)
        assertEquals(3, partial.downloadedPages)
        val reopened = store().get(job.id)
        assertEquals(partial, reopened)

        val retry = jobStore.prepareRetry(job.id)
        assertEquals(ComicOfflineBatchJobState.QUEUED, retry.state)
        assertEquals(0, retry.completedChapters)
        assertEquals(0, retry.downloadedPages)
        assertEquals(0, retry.totalPages)
        assertEquals(0L, retry.downloadedBytes)
        assertTrue(retry.failures.isEmpty())
        assertNull(retry.failureType)
        assertEquals(chapters.size, retry.chapters.size)
    }

    @Test
    fun recordsWithoutWorkManagerRequestIdentityRemainReadable() {
        val job = store().create(registrySourceId, sourceScope, workUrl, workTitle, chapters)
        val recordFile = File(directory.root, "${job.id}.json")
        val legacyJson = recordFile.readText().replace("\"workRequestId\":null,", "")
        recordFile.writeText(legacyJson)

        val reopened = store().get(job.id)

        assertEquals(job.id, reopened?.id)
        assertNull(reopened?.workRequestId)
    }

    @Test
    fun workManagerRequestIdentityPersistsAndIsClearedBeforeRetry() {
        val jobStore = store()
        val job = jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, chapters)
        val requestId = UUID.randomUUID().toString()

        val recorded = jobStore.setWorkRequestId(job.id, requestId)
        assertEquals(requestId, recorded.workRequestId)
        assertEquals(requestId, store().get(job.id)?.workRequestId)

        jobStore.markRunning(job.id)
        jobStore.markFailed(job.id, "IOException")
        val retry = jobStore.prepareRetry(job.id)

        assertEquals(ComicOfflineBatchJobState.QUEUED, retry.state)
        assertNull(retry.workRequestId)
    }

    @Test
    fun cancellationIsDurableAndCanBePreparedForResume() {
        val jobStore = store()
        val job = jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, chapters)
        jobStore.markRunning(job.id)
        jobStore.updateProgress(
            job.id,
            ComicOfflineBatchDownloadProgress(
                completedChapters = 1,
                totalChapters = 2,
                currentChapterTitle = "Chapter 2",
                downloadedPages = 2,
                totalPages = 4,
                downloadedBytes = 88L,
                failedChapters = 0,
            ),
        )

        val cancelled = jobStore.markCancelled(job.id)
        assertEquals(ComicOfflineBatchJobState.CANCELLED, cancelled.state)
        assertNull(cancelled.currentChapterTitle)
        val reopened = store().get(job.id)
        assertEquals(2, reopened?.downloadedPages)

        val retry = jobStore.prepareRetry(job.id)
        assertEquals(ComicOfflineBatchJobState.QUEUED, retry.state)
    }

    @Test
    fun rejectsMixedWorkMixedSourceAndUnsafeOriginBeforeWriting() {
        val jobStore = store()
        val otherWork = chapters[1].copy(workUrl = "https://reader.example/work/two")
        val otherSource = chapters[1].copy(sourceId = "custom-css:${UUID.randomUUID()}")

        assertTrue(runCatching {
            jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, listOf(chapters[0], otherWork))
        }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching {
            jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, listOf(chapters[0], otherSource))
        }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching {
            jobStore.create(
                registrySourceId,
                sourceScope,
                workUrl,
                workTitle,
                listOf(chapters[0], chapters[1].copy(url = "https://attacker.example/chapter/2")),
            )
        }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(store().list().isEmpty())
    }

    @Test
    fun rejectsPathTraversalAndMalformedRegistryIds() {
        val jobStore = store()
        assertTrue(runCatching { jobStore.get("../job.json") }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching {
            jobStore.create("not-a-uuid", sourceScope, workUrl, workTitle, chapters)
        }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(store().list().isEmpty())
    }

    @Test
    fun deleteRemovesOnlyJobMetadataAndKeepsVerifiedOfflinePages() {
        val jobStore = store()
        val job = jobStore.create(registrySourceId, sourceScope, workUrl, workTitle, chapters)
        val page = ComicPage(
            sourceId = "custom-css:$registrySourceId",
            chapterUrl = chapters.first().url,
            url = "https://reader.example/images/1.jpg",
            index = 0,
        )
        val pageStore = ComicOfflineChapterStore(directory.newFolder("offline-pages"))
        pageStore.registerChapter(
            pages = listOf(page),
            sourceScope = sourceScope,
            workUrl = workUrl,
            workTitle = workTitle,
            chapterTitle = chapters.first().title,
            chapterOrdinal = 0,
        )
        pageStore.putPage(
            page = page,
            pageCount = 1,
            sourceScope = sourceScope,
            mime = "image/jpeg",
            bytes = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 1, 2, 3),
        )
        assertTrue(pageStore.snapshot(listOf(page), sourceScope).isComplete)

        assertTrue(jobStore.delete(job.id))
        assertNull(jobStore.get(job.id))
        assertTrue(jobStore.list().isEmpty())
        assertTrue(pageStore.snapshot(listOf(page), sourceScope).isComplete)
    }
}
