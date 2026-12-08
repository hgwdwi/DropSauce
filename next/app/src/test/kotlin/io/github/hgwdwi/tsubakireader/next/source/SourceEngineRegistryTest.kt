package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SourceEngineRegistryTest {
    @Test
    fun keepsNovelAndMangaEnginesInSeparateNamespaces() {
        val registry = SourceEngineRegistry()
        val novel = FakeNovelEngine()
        val manga = FakeMangaEngine()

        registry.registerNovel(novel)
        registry.registerManga(manga)

        assertNotNull(registry.novel("legado"))
        assertNotNull(registry.manga("mihon"))
        assertNull(registry.novel("mihon"))
        assertNull(registry.manga("legado"))
        assertEquals(setOf("legado"), registry.novelEngineIds())
        assertEquals(setOf("mihon"), registry.mangaEngineIds())
    }

    @Test
    fun rejectsDuplicateEngineIdsWithinOneFamily() {
        val registry = SourceEngineRegistry()
        registry.registerNovel(FakeNovelEngine())

        val failure = runCatching { registry.registerNovel(FakeNovelEngine()) }

        assert(failure.isFailure)
    }

    private class FakeNovelEngine : NovelSourceEngine {
        override val engineId = "legado"
        override suspend fun test(source: SourceDescriptor) =
            SourceTestReport(source.id, SourceFamily.NOVEL, SourceVerification.NOT_TESTED, "fake", 0, "test")
        override suspend fun search(source: SourceDescriptor, request: NovelSearchRequest) = emptyList<NovelSearchHit>()
        override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String) =
            NovelDetail(source.id, "test", null, null, null, detailUrl)
        override suspend fun loadChapters(source: SourceDescriptor, detail: NovelDetail) = emptyList<NovelChapter>()
        override suspend fun loadContent(source: SourceDescriptor, chapter: NovelChapter) =
            NovelContent(chapter.title, "", null, null)
    }

    private class FakeMangaEngine : MangaSourceEngine {
        override val engineId = "mihon"
        override suspend fun test(source: SourceDescriptor) =
            SourceTestReport(source.id, SourceFamily.MANGA, SourceVerification.NOT_TESTED, "fake", 0, "test")
        override suspend fun search(source: SourceDescriptor, request: MangaSearchRequest) = emptyList<MangaSearchHit>()
        override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String) =
            MangaDetail(source.id, "test", null, null, detailUrl)
        override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail) = emptyList<MangaChapter>()
        override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter) = emptyList<MangaPageRef>()
    }
}
