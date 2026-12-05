package org.koitharu.kotatsu.comic.source.adapter.customjson

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicPage
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MangaJsonRegistryTest {
    @get:Rule val folder = TemporaryFolder()

    private val raw = """
        {"schemaVersion":1,"media":"manga-json","name":"Fixture",
         "baseUrl":"https://library.example/","searchEndpoint":"/search","searchParameter":"q",
         "search":{"rows":"items","title":"title","link":"url"},
         "chapters":{"rows":"chapters","title":"name","link":"url"},
         "pages":{"rows":"pages"}}
    """.trimIndent()

    @Test fun createReloadEnableAndRevoke() = runBlocking {
        val registry = MangaJsonRegistry(folder.root)
        val entry = registry.create(raw)
        assertFalse(entry.enabled)
        val reload = MangaJsonRegistry(folder.root)
        assertEquals(entry, reload.list().single())
        val active = reload.setEnabled(entry, true)
        reload.requireEnabled(active)
        assertTrue(reload.adapter(active) { true }.descriptor.enabled)
        val disabled = reload.setEnabled(active, false)
        assertTrue(runCatching { registry.requireEnabled(active) }.isFailure)
        assertTrue(runCatching { reload.adapter(active) { true }.search("book") }.isFailure)
        assertFalse(disabled.enabled)
        reload.remove(disabled)
        assertTrue(registry.list().isEmpty())
    }

    @Test fun updatePreservesIdentityAndDisablesSourceUntilRetest() {
        val registry = MangaJsonRegistry(folder.root)
        val initial = registry.setEnabled(registry.create(raw), true)
        val work = ComicWork(initial.sourceId, "Fixture book", "https://library.example/book")
        val savedBook = registry.saveBook(initial, work)
        val changedRaw = raw.replace("Fixture", "Edited")
        val updated = registry.update(initial, changedRaw)
        assertEquals(initial.id, updated.id)
        assertEquals(initial.sourceId, updated.sourceId)
        assertEquals("Edited", updated.config().name)
        assertFalse(updated.enabled)
        assertEquals(updated, registry.list().single())
        assertTrue(runCatching { registry.requireEnabled(initial) }.isFailure)
        val shelfRow = registry.shelf().single()
        assertEquals(savedBook, shelfRow.book)
        assertEquals(updated.sourceId, shelfRow.entry.sourceId)
        assertFalse(shelfRow.entry.enabled)
        val reenabled = registry.setEnabled(updated, true)
        registry.requireEnabled(reenabled)
    }

    @Test fun updateRejectsDuplicateEndpointWithoutMutatingEitherSource() {
        val registry = MangaJsonRegistry(folder.root)
        val first = registry.create(raw)
        val secondRaw = raw.replace("Fixture", "Second").replace("/search", "/search2")
        val second = registry.create(secondRaw)
        assertTrue(runCatching { registry.update(second, raw.replace("Fixture", "Conflict")) }.isFailure)
        assertEquals(setOf(first.id, second.id), registry.list().map { it.id }.toSet())
        assertEquals(secondRaw, registry.list().single { it.id == second.id }.raw)
    }

    @Test fun updateRejectsOriginChangeThatWouldInvalidateSavedShelfEntries() {
        val registry = MangaJsonRegistry(folder.root)
        val initial = registry.setEnabled(registry.create(raw), true)
        val work = ComicWork(initial.sourceId, "Fixture book", "https://library.example/book")
        val saved = registry.saveBook(initial, work)
        val changedOrigin = raw.replace("https://library.example/", "https://other.example/")
        assertTrue(runCatching { registry.update(initial, changedOrigin) }.isFailure)
        assertEquals(initial, registry.list().single())
        assertEquals(saved, registry.shelf().single().book)
        registry.requireEnabled(initial)
    }

    @Test fun updateChangingImageCdnPreservesShelfButClearsStaleReadingCheckpoint() {
        val rawWithCdn = raw.replace(
            "\"pages\":{\"rows\":\"pages\"}",
            "\"pages\":{\"rows\":\"pages\"},\"cdn\":\"https://images.example/\""
        )
        val registry = MangaJsonRegistry(folder.root)
        val initial = registry.setEnabled(registry.create(rawWithCdn), true)
        val work = ComicWork(initial.sourceId, "Fixture book", "https://library.example/book")
        val chapter = ComicChapter(initial.sourceId, work.url, "Chapter", "https://library.example/chapter", 0)
        val oldPage = ComicPage(initial.sourceId, chapter.url, "https://images.example/page.png", 0)
        registry.saveBook(initial, work)
        val checkpointed = registry.checkpoint(initial, work, chapter, oldPage)
        assertEquals(0, registry.resumeIndex(checkpointed, chapter, listOf(oldPage)))

        val changedRaw = rawWithCdn.replace(
            "https://images.example/",
            "https://new-images.example/",
        )
        val updated = registry.update(initial, changedRaw)
        val expectedShelfBook = checkpointed.copy(chapterUrl = null, pageUrl = null)

        assertEquals(initial.id, updated.id)
        assertEquals(initial.sourceId, updated.sourceId)
        assertNotEquals(initial.cacheScope, updated.cacheScope)
        assertFalse(updated.enabled)
        assertEquals(expectedShelfBook, registry.shelf().single().book)
        assertNull(registry.resumeIndex(registry.shelf().single().book, chapter, listOf(oldPage)))
        assertEquals(expectedShelfBook, MangaJsonRegistry(folder.root).shelf().single().book)

        val active = registry.setEnabled(updated, true)
        assertTrue(runCatching { registry.checkpoint(active, work, chapter, oldPage) }.isFailure)
        val newPage = oldPage.copy(url = "https://new-images.example/page.png")
        val resumed = registry.checkpoint(active, work, chapter, newPage)
        assertEquals(0, registry.resumeIndex(resumed, chapter, listOf(newPage)))
    }

    @Test fun duplicateEndpointDoesNotOverwriteExistingSource() {
        val registry = MangaJsonRegistry(folder.root)
        val initial = registry.create(raw)
        assertTrue(runCatching { registry.create(raw.replace("Fixture", "Other")) }.isFailure)
        assertEquals(initial, registry.list().single())
    }

    @Test fun rejectsCrossOriginScriptUnknownFieldsAndPlaceholder() {
        for (invalid in listOf(
            raw.replace("/search\"", "https://outside.example/search\""),
            raw.replace("\"items\"", "\"@js:execute()\""),
            raw.replace("\"media\"", "\"headers\":{},\"media\""),
            raw.replace("library.example", "example.invalid"),
            raw.replace("/search\"", "/search?q=existing\""),
        )) assertTrue(runCatching { MangaJsonConfig.parse(invalid) }.isFailure)
    }

    @Test fun boundedDocumentImportChecksUtf8AndConfiguration() {
        val bytes = ("\uFEFF" + raw).toByteArray(Charsets.UTF_8)
        assertEquals(raw, MangaJsonConfig.readBounded(bytes.inputStream()))
        assertTrue(runCatching {
            MangaJsonConfig.readBounded(ByteArray(MangaJsonConfig.MAX_BYTES + 1).inputStream())
        }.isFailure)
        assertTrue(runCatching {
            MangaJsonConfig.readBounded(byteArrayOf(0xC3.toByte(), 0x28).inputStream())
        }.isFailure)
        assertTrue(runCatching {
            MangaJsonConfig.readBounded("{}".byteInputStream())
        }.isFailure)
    }

    @Test fun shelfCheckpointReloadResumeAndRevocation() {
        val registry = MangaJsonRegistry(folder.root)
        val entry = registry.setEnabled(registry.create(raw), true)
        val work = ComicWork(entry.sourceId, "Book", "https://library.example/book")
        val chapter = ComicChapter(entry.sourceId, work.url, "Chapter", "https://library.example/chapter", 0)
        val page = ComicPage(entry.sourceId, chapter.url, "https://library.example/p.png", 0)
        val book = registry.saveBook(entry, work)
        assertEquals(book, registry.saveBook(entry, work))
        val saved = registry.checkpoint(entry, work, chapter, page)
        val reload = MangaJsonRegistry(folder.root)
        assertEquals(saved, reload.shelf().single().book)
        assertEquals(0, reload.resumeIndex(saved, chapter, listOf(page)))
        assertNull(reload.resumeIndex(saved, chapter, listOf(page.copy(url = "https://library.example/other.png"))))
        assertTrue(runCatching { reload.checkpoint(entry, work, chapter, page.copy(url = "https://outside.example/p.png")) }.isFailure)
        val disabled = reload.setEnabled(entry, false)
        assertTrue(runCatching { reload.checkpoint(entry, work, chapter, page) }.isFailure)
        assertEquals(saved, reload.shelf().single().book)
        reload.remove(disabled)
        assertTrue(reload.shelf().isEmpty())
    }

    @Test fun staleEntryCannotRemoveChangedSource() {
        val registry = MangaJsonRegistry(folder.root)
        val entry = registry.create(raw)
        val active = registry.setEnabled(entry, true)
        assertTrue(runCatching { registry.remove(entry) }.isFailure)
        assertEquals(active, registry.list().single())
    }

    private val pathMapping = """
        {"schemaVersion":1,"media":"manga-json","name":"Path fixture",
         "baseUrl":"https://library.example/","searchEndpoint":"/search","searchParameter":"q",
         "search":{"format":"html","rows":".entry","title":"img","titleAttribute":"alt","link":"a",
                   "idAttribute":"href","idPathPrefix":"/work/","idPathSuffix":".html",
                   "idEndpoint":"/api/detail?mode=public","idParameter":"slug"},
         "chapters":{"rows":"chapters","title":"name","link":"url"},
         "pages":{"rows":"pages"}}
    """.trimIndent()

    @Test fun hrefPathMappingPreservesFixedQueryAndTitle() {
        val entry = MangaJsonRegistry(folder.root).create(pathMapping)
        val config = entry.config()
        val rules = requireNotNull(config.search.htmlRules())
        val items = org.koitharu.kotatsu.legado.MangaWorkshopSource.mixedItems(
            config.base(), """<div class="entry"><a href="/work/book_42.html"><img alt="Fixture"></a></div>""",
            config.searchUrl("fixture").toString(), rules, true)
        assertEquals("Fixture", items.single().title)
        assertEquals("https://library.example/api/detail?mode=public&slug=book_42", items.single().url)
        assertFalse(entry.enabled)
        assertEquals(entry, MangaJsonRegistry(folder.root).list().single())
    }

    @Test fun hrefPathMappingRejectsForeignOrAmbiguousIdentifiers() {
        val config = MangaJsonConfig.parse(pathMapping)
        val rules = requireNotNull(config.search.htmlRules())
        for (href in listOf(
            "https://outside.example/work/book.html", "/work/a/b.html", "/work/.html",
            "/work/a%2Fb.html", "/work/book.html?other=1", "/work/book.html#fragment",
            "/other/book.html", "/work/book.txt", "/work/a%20b.html"
        )) {
            assertTrue(runCatching {
                org.koitharu.kotatsu.legado.MangaWorkshopSource.mixedItems(config.base(),
                    """<div class="entry"><a href="$href"><img alt="Fixture"></a></div>""",
                    config.searchUrl("fixture").toString(), rules, true)
            }.isFailure)
        }
    }

    @Test fun pathMappingRequiresExplicitHtmlAndCompleteConfiguration() {
        for (invalid in listOf(
            pathMapping.replace("\"format\":\"html\"", "\"format\":\"json\""),
            pathMapping.replace("\"idPathSuffix\":\".html\",", ""),
            pathMapping.replace("\"idAttribute\":\"href\"", "\"idAttribute\":\"data-id\""),
            pathMapping.replace("\"idPathPrefix\":\"/work/\"", "\"idPathPrefix\":\"//outside.example/\""),
            pathMapping.replace("\"titleAttribute\":\"alt\"", "\"titleAttribute\":\"onclick\""),
            pathMapping.replace("/api/detail?mode=public", "https://outside.example/detail")
        )) assertTrue(runCatching { MangaJsonConfig.parse(invalid) }.isFailure)
    }
}
