package org.koitharu.kotatsu.comic.source.cache

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.mangaWorkshopComicSourceId
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ComicOfflineBatchJobStoreInstrumentedTest {

    @Test
    fun jobRecordSurvivesStoreRecreationAndDoesNotPersistRawSourceConfiguration() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.cacheDir, "comic-batch-job-store-instrumented").apply {
            deleteRecursively()
            mkdirs()
        }
        val registrySourceId = UUID.randomUUID().toString()
        val sourceScope = "$registrySourceId\n{\"headers\":\"private-token\"}\nhttps://cdn.example/"
        val workUrl = "https://reader.example/work/one"
        val chapters = listOf(
            ComicChapter(
                sourceId = mangaWorkshopComicSourceId(registrySourceId),
                workUrl = workUrl,
                title = "Chapter 1",
                url = "https://reader.example/chapter/1",
                ordinal = 0,
            ),
            ComicChapter(
                sourceId = mangaWorkshopComicSourceId(registrySourceId),
                workUrl = workUrl,
                title = "Chapter 2",
                url = "https://reader.example/chapter/2",
                ordinal = 1,
            ),
        )
        try {
            val firstStore = ComicOfflineBatchJobStore(root)
            val job = firstStore.create(
                registrySourceId = registrySourceId,
                sourceScope = sourceScope,
                workUrl = workUrl,
                workTitle = "Instrumented Work",
                chapters = chapters,
            )
            val workRequestId = UUID.randomUUID().toString()
            firstStore.setWorkRequestId(job.id, workRequestId)
            firstStore.markRunning(job.id)
            firstStore.updateProgress(
                job.id,
                ComicOfflineBatchDownloadProgress(
                    completedChapters = 1,
                    totalChapters = 2,
                    currentChapterTitle = "Chapter 2",
                    downloadedPages = 4,
                    totalPages = 6,
                    downloadedBytes = 8192L,
                    failedChapters = 0,
                ),
            )

            val coldStore = ComicOfflineBatchJobStore(root)
            val reopened = requireNotNull(coldStore.get(job.id))
            val persistedJson = File(root, "${job.id}.json").readText()

            assertEquals(ComicOfflineBatchJobState.RUNNING, reopened.state)
            assertEquals(workRequestId, reopened.workRequestId)
            assertEquals(1, reopened.completedChapters)
            assertEquals(4, reopened.downloadedPages)
            assertEquals(6, reopened.totalPages)
            assertFalse(persistedJson.contains("private-token"))
            coldStore.requireSourceScopeMatches(job.id, sourceScope)
            assertTrue(runCatching {
                coldStore.requireSourceScopeMatches(job.id, "$sourceScope\\nchanged")
            }.exceptionOrNull() is ComicOfflineBatchSourceChangedException)
        } finally {
            root.deleteRecursively()
        }
    }
}
