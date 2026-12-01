package org.koitharu.kotatsu.legado

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.ZoneId

/** Local deterministic fixture; no real source, Android UI or network. */
class ReaderLibraryIntegrationTest {
    @get:Rule val folder = TemporaryFolder()
    private val origin = "https://example.invalid"
    private val book = "$origin/book"
    private val chapters = (1..3).map { LegadoCssReader.Chapter("Chapter $it", "$origin/chapter/$it") }

    @Test fun cachedIllustratedChapterRestoresExactImageAnchorAfterDirectoryReorder() = runBlocking {
        val disk = OnlineNovelDiskCache(folder.root, origin, "fixture")
        val html = """<p>前文😀</p><img src="/a.png"><img src="/b.png"><img src="https://other.invalid/blocked.png"><script>hidden()</script><p>後文</p>"""
        assertTrue(disk.writeRich(book, chapters[0].url, html))
        val load: suspend (LegadoCssReader.Chapter) -> OnlineNovelMixedContent.Content = { chapter ->
            val cached = disk.readRich(book, chapter.url) ?: throw IOException("Not cached")
            OnlineNovelMixedContent.parse(cached, chapter.url, origin)
        }
        val session = OnlineNovelSession(chapters, { error("No network in fixture") }, loadMixed = load)
        val page = session.open()
        val images = page.blocks.withIndex().filter { it.value is OnlineNovelMixedContent.Block.Image }
        assertEquals(listOf("$origin/a.png", "$origin/b.png"),
            images.map { (it.value as OnlineNovelMixedContent.Block.Image).url })
        assertFalse(page.text.contains("hidden"))
        val anchor = requireNotNull(OnlineNovelChapterLocation.anchor(chapters[0].url, page.blocks, images.last().index))
        val reopened = OnlineNovelSession(chapters.reversed(), { error("No network") }, loadMixed = load)
        val restored = requireNotNull(reopened.restore(anchor))
        assertEquals(2, restored.index)
        assertEquals(anchor, restored.position)
        assertEquals(images.last().index, OnlineNovelChapterLocation.restore(restored.blocks, restored.position))
        assertTrue(runCatching { reopened.move(-1) }.exceptionOrNull() is IOException)
        assertEquals(restored, reopened.snapshot())
        assertEquals(setOf(chapters[0].url), disk.cachedChapterUrls(book, chapters))
    }

    @Test fun staleSourceIsExcludedFromContinueEvenWithCachedCheckpoint() {
        val source = LegadoSourcePreflight.inspect("""
            {"bookSourceName":"Fixture","bookSourceUrl":"$origin","searchUrl":"/search?q={{key}}",
             "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
             "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
             "ruleContent":{"content":"@css:#content@html"}}
        """.trimIndent()).single()
        val shelf = OnlineNovelShelfStore(folder.root)
        val entry = shelf.save(source, LegadoCssReader.Book("Fixture", book, "Author"))
        val changed = source.copy(enabled = false)
        val resolved = shelf.resolveSnapshot(listOf(entry), listOf(changed)).single()
        assertNull(resolved)
        val row = OnlineNovelShelfQuery.Metadata(entry, resolved?.name, true, 123L)
        val counts = OnlineSmartShelf.summarize(listOf(row), 123L, ZoneId.of("UTC")).counts
        assertEquals(0, counts.getValue(OnlineSmartShelf.Collection.CONTINUE))
        assertEquals(1, counts.getValue(OnlineSmartShelf.Collection.SOURCE_UNAVAILABLE))
        assertNull(OnlineLibraryOverview.summarize(listOf(
            OnlineLibraryOverview.Item(entry, false, true, 123L))).recent)
        assertEquals(listOf(entry), shelf.list())
    }
}
