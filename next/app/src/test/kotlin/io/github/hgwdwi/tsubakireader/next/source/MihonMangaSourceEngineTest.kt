package io.github.hgwdwi.tsubakireader.next.source

import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SMangaUpdate
import io.github.hgwdwi.tsubakireader.next.runtime.MihonContentWarning
import io.github.hgwdwi.tsubakireader.next.runtime.MihonLoadResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MihonMangaSourceEngineTest {

    @Test
    fun `only manga catalogue sources are exposed and persisted disabled`() {
        val manga = FakeCatalogueSource(
            id = 1001L,
            name = "Demo Manga",
            lang = "zh",
            isNovelSource = false
        )
        val novel = FakeCatalogueSource(
            id = 1002L,
            name = "Demo Novel",
            lang = "zh",
            isNovelSource = true
        )
        val engine = MihonMangaSourceEngine()

        val descriptors = engine.replaceLoadedExtensions(
            listOf(success("eu.demo.extension.zh", listOf(manga, novel)))
        )

        assertEquals(listOf("Demo Manga"), descriptors.map { it.name })
        val records = engine.sourceRecords()
        assertEquals(1, records.size)
        assertEquals("MANGA_MIHO_APK", records.single().classification)
        assertEquals("MIHON_EXTENSION_API", records.single().ruleCompatibility)
        assertFalse(records.single().enabled)
        assertFalse(records.single().originalEnabled)
        assertTrue(records.single().rawJson.contains("eu.demo.extension.zh"))
    }

    @Test
    fun `search detail chapters and page URLs use Mihon source API`() = runBlocking {
        val manga = FakeCatalogueSource(
            id = 2001L,
            name = "Demo Manga",
            lang = "ja",
            isNovelSource = false
        )
        val engine = MihonMangaSourceEngine()
        val descriptor = engine.replaceLoadedExtensions(
            listOf(success("eu.demo.extension.ja", listOf(manga)))
        ).single()

        val hits = engine.search(descriptor, MangaSearchRequest("sample"))
        assertEquals(1, hits.size)
        assertEquals("Sample Manga", hits.single().title)
        assertEquals("https://demo.example/manga/sample", hits.single().detailUrl)

        val detail = engine.loadDetail(descriptor, hits.single().detailUrl)
        assertEquals("Sample Manga", detail.title)

        val chapters = engine.loadChapters(descriptor, detail)
        assertEquals(1, chapters.size)
        assertEquals("Chapter 1", chapters.single().title)

        val pages = engine.loadPages(descriptor, chapters.single())
        assertEquals(1, pages.size)
        assertEquals("https://cdn.example/page-1.jpg", pages.single().imageUrl)
    }

    @Test
    fun `search page preserves Mihon continuation and exact page number`() = runBlocking {
        val source = FakeCatalogueSource(
            id = 2501L,
            name = "Paged Manga",
            lang = "zh",
            isNovelSource = false
        )
        val engine = MihonMangaSourceEngine()
        val descriptor = engine.replaceLoadedExtensions(
            listOf(success("eu.demo.extension.paged", listOf(source)))
        ).single()

        val first = engine.searchPage(descriptor, MangaSearchRequest("sample", page = 1))
        assertEquals(1, first.page)
        assertEquals("Sample Manga", first.hits.single().title)
        assertEquals(true, first.hasNextPage)

        val second = engine.searchPage(descriptor, MangaSearchRequest("sample", page = 2))
        assertEquals(2, second.page)
        assertEquals("Sample Manga 2", second.hits.single().title)
        assertEquals(false, second.hasNextPage)
    }

    @Test
    fun `extension version change creates a new disabled source identity`() {
        val source = FakeCatalogueSource(
            id = 3001L,
            name = "Versioned Manga",
            lang = "en",
            isNovelSource = false
        )
        val engine = MihonMangaSourceEngine()
        val versionOneId = engine.replaceLoadedExtensions(
            listOf(success("eu.demo.extension.versioned", listOf(source), versionCode = 1L))
        ).single().id
        val versionTwoId = engine.replaceLoadedExtensions(
            listOf(success("eu.demo.extension.versioned", listOf(source), versionCode = 2L))
        ).single().id

        assertNotEquals(versionOneId, versionTwoId)
        assertFalse(engine.sourceRecords().single().enabled)
    }

    private fun success(
        packageName: String,
        sources: List<CatalogueSource>,
        versionCode: Long = 1L
    ) = MihonLoadResult.Success(
        pkgName = packageName,
        appName = "Demo Extension",
        versionCode = versionCode,
        versionName = "1.5.0",
        libVersion = 1.5,
        lang = "all",
        contentWarning = MihonContentWarning.SAFE,
        sources = sources
    )

    private class FakeCatalogueSource(
        override val id: Long,
        override val name: String,
        override val lang: String,
        override val isNovelSource: Boolean
    ) : CatalogueSource {

        private val manga = SManga.create().apply {
            url = "https://demo.example/manga/sample"
            title = "Sample Manga"
            author = "Sample Author"
            thumbnail_url = "https://cdn.example/cover.jpg"
        }

        override suspend fun getPopularManga(page: Int): MangasPage =
            MangasPage(listOf(manga), false)

        override suspend fun getLatestUpdates(page: Int): MangasPage =
            MangasPage(listOf(manga), false)

        private val secondManga = SManga.create().apply {
            url = "https://demo.example/manga/sample-2"
            title = "Sample Manga 2"
            author = "Sample Author"
            thumbnail_url = "https://cdn.example/cover-2.jpg"
        }

        override suspend fun getSearchManga(
            page: Int,
            query: String,
            filters: FilterList
        ): MangasPage = when (page) {
            1 -> MangasPage(listOf(manga), true)
            2 -> MangasPage(listOf(secondManga), false)
            else -> MangasPage(emptyList(), false)
        }

        override suspend fun getMangaUpdate(
            manga: SManga,
            chapters: List<SChapter>,
            fetchDetails: Boolean,
            fetchChapters: Boolean
        ): SMangaUpdate {
            val updatedManga = if (fetchDetails) {
                SManga.create().apply {
                    url = manga.url
                    title = manga.title
                    author = manga.author
                    thumbnail_url = manga.thumbnail_url
                    description = "Demo description"
                    initialized = true
                }
            } else {
                manga
            }
            val updatedChapters = if (fetchChapters) {
                listOf(
                    SChapter.create().apply {
                        url = "https://demo.example/chapter/1"
                        name = "Chapter 1"
                        chapter_number = 1f
                    }
                )
            } else {
                chapters
            }
            return SMangaUpdate(updatedManga, updatedChapters)
        }

        override suspend fun getPageList(chapter: SChapter): List<Page> =
            listOf(
                Page(
                    index = 0,
                    url = "https://cdn.example/page-1.jpg",
                    imageUrl = "https://cdn.example/page-1.jpg"
                )
            )
    }
}
