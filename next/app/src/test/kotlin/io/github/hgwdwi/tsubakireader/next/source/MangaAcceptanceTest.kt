package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MangaAcceptanceTest {
    private val source = SourceDescriptor("s", "Fixture", "https://example.org", "{}", false)
    private class Fixture(val wrong: String = "") : MangaSourceEngine {
        override val engineId = "fixture"
        override suspend fun test(source: SourceDescriptor): SourceTestReport = error("unused")
        override suspend fun search(source: SourceDescriptor, request: MangaSearchRequest) =
            listOf(MangaSearchHit(source.id, if (wrong == "title") "Wrong" else "Comic", null, "/comic", null, null))
        override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String) =
            MangaDetail(source.id, "Comic", null, null, "/comic")
        override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail) =
            listOf(MangaChapter(if (wrong == "chapter") "Wrong" else "Chapter 1", "/chapter", 0))
        override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter) =
            (0 until (if (wrong == "short") 2 else 3)).map { MangaPageRef(it, "https://example.org/$it.png") }
        override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef) =
            byteArrayOf(if (wrong == "duplicate") 0.toByte() else page.pageNumber.toByte())
    }
    private suspend fun run(wrong: String = "") = MangaAcceptance { 600 to 800 }
        .run(Fixture(wrong), source, "revision", "Comic", "Comic", "Chapter 1")

    @Test fun fullPipelinePassAndRoundTrip() = runBlocking {
        val report = run()
        assertTrue(report.passed)
        assertEquals(MangaAcceptance.STAGES, report.passedStages)
        assertEquals(3, report.pages.map { it.sha256 }.distinct().size)
        assertEquals(report, MangaAcceptanceReport.decode(report.encode()))
    }
    @Test fun cannotSubstituteTitleOrChapter() = runBlocking {
        assertEquals("TITLE_NOT_FOUND", run("title").failureCode)
        assertEquals("CHAPTER_NOT_FOUND", run("chapter").failureCode)
    }
    @Test fun rejectsShortOrRepeatedImages() = runBlocking {
        assertEquals("LESS_THAN_THREE_PAGES", run("short").failureCode)
        val duplicate = run("duplicate")
        assertFalse(duplicate.passed)
        assertEquals("IMAGES", duplicate.failedStage)
        assertEquals("DUPLICATE_IMAGE_BYTES", duplicate.failureCode)
        assertEquals(1, duplicate.pages.size)
    }
    @Test fun invalidDimensionsFail() = runBlocking {
        val report = MangaAcceptance { 1 to 1 }.run(Fixture(), source, "revision", "Comic", "Comic", "Chapter 1")
        assertEquals("IMPLAUSIBLE_IMAGE_DIMENSIONS", report.failureCode)
        assertFalse(report.passed)
    }
}
