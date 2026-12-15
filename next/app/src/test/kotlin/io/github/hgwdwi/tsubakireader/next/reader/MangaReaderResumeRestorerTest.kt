package io.github.hgwdwi.tsubakireader.next.reader

import io.github.hgwdwi.tsubakireader.next.data.MangaReaderResumeEntity
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail
import io.github.hgwdwi.tsubakireader.next.source.MangaPageRef
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchHit
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchRequest
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import io.github.hgwdwi.tsubakireader.next.source.SourceFamily
import io.github.hgwdwi.tsubakireader.next.source.SourceTestReport
import io.github.hgwdwi.tsubakireader.next.source.SourceVerification
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaReaderResumeRestorerTest {
    @Test
    fun onlineRestoreRebuildsEngineAndClampsPageWithoutSerializingRuntimeObjects() = runBlocking {
        val source = source(enabled = true, revision = "revision-new")
        val chapter = MangaChapter("第七话", "https://fixture.invalid/chapter/7", 7)
        val engine = FixtureEngine(
            detail = MangaDetail(source.id, "恢复测试作品", null, null, "https://fixture.invalid/toc"),
            chapters = listOf(MangaChapter("第六话", "https://fixture.invalid/chapter/6", 6), chapter),
            pages = listOf(MangaPageRef(0, "https://fixture.invalid/0"), MangaPageRef(1, "https://fixture.invalid/1")),
        )
        var offlineLookups = 0
        val restorer = MangaReaderSessionRestorer(
            findSource = { source },
            engineFor = { engine },
            loadOfflinePages = { _, _, _, _ -> offlineLookups++; null },
        )

        val result = restorer.restore(record(page = 99, revision = "revision-old"))

        assertTrue(result is MangaReaderRestoreResult.Restored)
        result as MangaReaderRestoreResult.Restored
        assertEquals(1, result.session.chapterIndex)
        assertEquals(chapter.url, result.session.chapter.url)
        assertEquals(1, result.page)
        assertEquals("revision-new", result.session.revision)
        assertTrue(result.sourceRevisionChanged)
        assertFalse(result.usedOfflineFallback)
        assertEquals(2, result.chapters.size)
        assertEquals(1, offlineLookups)
    }

    @Test
    fun unavailableSourceFallsBackToMatchingOfflineChapterAndOriginalRevision() = runBlocking {
        val savedPages = listOf(
            MangaPageRef(0, "offline://page/0"),
            MangaPageRef(1, "offline://page/1"),
            MangaPageRef(2, "offline://page/2"),
        )
        val restorer = MangaReaderSessionRestorer(
            findSource = { null },
            engineFor = { error("must not construct an engine") },
            loadOfflinePages = { sourceId, revision, bookKey, chapterUrl ->
                if (sourceId == "fixture-source" &&
                    revision == "revision-old" &&
                    bookKey == "https://fixture.invalid/book" &&
                    chapterUrl == "https://fixture.invalid/chapter/7"
                ) savedPages else null
            },
        )

        val result = restorer.restore(record(page = 2))

        assertTrue(result is MangaReaderRestoreResult.Restored)
        result as MangaReaderRestoreResult.Restored
        assertTrue(result.usedOfflineFallback)
        assertEquals(2, result.page)
        assertEquals("offline://local", result.session.source.baseUrl)
        assertEquals("revision-old", result.session.revision)
        assertEquals(OfflineOnlyMangaSourceEngine, result.session.engine)
        assertEquals(1, result.session.chapters.size)
    }

    @Test
    fun disabledSourceWithoutOfflineCopyReturnsRecoverableFailureAndDoesNotInventChapter() = runBlocking {
        val source = source(enabled = false)
        val restorer = MangaReaderSessionRestorer(
            findSource = { source },
            engineFor = { error("disabled source must not be invoked") },
            loadOfflinePages = { _, _, _, _ -> null },
        )

        val result = restorer.restore(record())

        assertTrue(result is MangaReaderRestoreResult.Unavailable)
        result as MangaReaderRestoreResult.Unavailable
        assertEquals("原书源当前已停用", result.reason)
    }

    @Test
    fun missingOrDuplicateChapterCannotSilentlyRestoreAnotherChapter() = runBlocking {
        val source = source(enabled = true)
        val duplicate = MangaChapter("重复章节", "https://fixture.invalid/chapter/7", 7)
        val engine = FixtureEngine(
            detail = MangaDetail(source.id, "恢复测试作品", null, null, "https://fixture.invalid/toc"),
            chapters = listOf(duplicate, duplicate.copy(title = "重复章节副本")),
            pages = listOf(MangaPageRef(0, "https://fixture.invalid/0")),
        )
        val restorer = MangaReaderSessionRestorer(
            findSource = { source },
            engineFor = { engine },
            loadOfflinePages = { _, _, _, _ -> null },
        )

        val result = restorer.restore(record())

        assertTrue(result is MangaReaderRestoreResult.Unavailable)
        result as MangaReaderRestoreResult.Unavailable
        assertTrue(result.reason.contains("URL 不再唯一"))
    }

    private fun record(page: Int = 1, revision: String = "revision-old") =
        MangaReaderResumeEntity(
            id = 1,
            workId = "work-1",
            sourceId = "fixture-source",
            sourceName = "Fixture",
            sourceRevision = revision,
            bookKey = "https://fixture.invalid/book",
            bookTitle = "恢复测试作品",
            chapterUrl = "https://fixture.invalid/chapter/7",
            chapterTitle = "第七话",
            chapterOrder = 7,
            page = page,
            readingMode = MangaReadingMode.RTL.name,
            active = true,
            updatedAtEpochMs = 100L,
        )

    private fun source(enabled: Boolean, revision: String = "revision-old") =
        SourceRecordEntity(
            id = "fixture-source",
            sourceKey = "fixture-source",
            name = "Fixture",
            sourceUrl = "https://fixture.invalid/",
            declaredType = 1,
            originalEnabled = enabled,
            enabled = enabled,
            classification = "MANGA_NATIVE_JSON",
            ruleCompatibility = "BASIC_CSS_GET",
            verificationState = if (enabled) "MANGA_ACCEPTANCE_PASSED" else "IMPORTED_UNVERIFIED",
            rawJson = "{}",
            sourcePackHash = revision,
            sourceIndex = 0,
            importedAtEpochMs = 1L,
        )

    private class FixtureEngine(
        private val detail: MangaDetail,
        private val chapters: List<MangaChapter>,
        private val pages: List<MangaPageRef>,
    ) : MangaSourceEngine {
        override val engineId: String = "resume-fixture"

        override suspend fun test(source: SourceDescriptor) = SourceTestReport(
            sourceId = source.id,
            family = SourceFamily.MANGA,
            verification = SourceVerification.CONTENT_PASSED,
            stage = "fixture",
            checkedAtEpochMs = 1L,
            safeMessage = "ok",
        )

        override suspend fun search(
            source: SourceDescriptor,
            request: MangaSearchRequest,
        ): List<MangaSearchHit> = emptyList()

        override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String) = detail

        override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail) = chapters

        override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter) = pages
    }
}
