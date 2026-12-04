package org.koitharu.kotatsu.legado

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OnlineNovelDiskCacheInstrumentedTest {
    private val source = "https://example.com"
    private val book = "$source/book"
    private val chapters = (1..3).map {
        LegadoCssReader.Chapter("章$it", "$book/$it", mapOf("private" to "DO_NOT_PERSIST"))
    }

    private fun withRoot(block: (File) -> Unit) {
        val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
            "online-cache-test-" + UUID.randomUUID())
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun persistsDirectoryAndChapterWithoutRuleVariables() = withRoot { root ->
        val cache = OnlineNovelDiskCache(root, source, "rules")
        assertTrue(cache.writeDirectory(book, "小説", chapters))
        assertTrue(cache.books().isEmpty())
        assertTrue(cache.writeChapter(book, chapters[1].url, "中文　日本語😀\n正文"))
        val reopened = OnlineNovelDiskCache(root, source, "rules")
        assertEquals("中文　日本語😀\n正文", reopened.readChapter(book, chapters[1].url))
        assertEquals(chapters.map { it.url }, reopened.readDirectory(book)!!.chapters.map { it.url })
        assertTrue(reopened.readDirectory(book)!!.chapters.all { it.variables.isEmpty() })
        assertEquals(setOf(chapters[1].url), reopened.cachedChapterUrls(book, chapters))
        assertEquals(listOf(OnlineNovelDiskCache.BookSummary(book, "小説")), reopened.books())
        assertFalse(root.listFiles()!!.any { it.readText().contains("DO_NOT_PERSIST") })
    }

    @Test fun firstPageTitleAndBodyRoundTripAcrossExistingCacheFormats() = withRoot { root ->
        val chapter = LegadoCssReader.Chapter("Directory title", "$book/1")
        val title = "Actual & <title>"
        val first = LegadoChapterTitle.stripLeadingDuplicate("<h1>Actual &amp; &lt;title&gt;</h1><p>First body.</p>", title)
        val second = LegadoChapterTitle.stripLeadingDuplicate("<div><h1>Actual &amp; &lt;title&gt;</h1><p>Second body.</p><h2>Subheading</h2></div>", title)
        val html = LegadoChapterTitle.decorate(first + "\n" + second, title, chapter.title)
        val doc = org.jsoup.Jsoup.parseBodyFragment(html)
        val text = LegadoTextExtractor.extract(doc.body())
        val cache = OnlineNovelDiskCache(root, source, "rc50i-title-rules")
        assertTrue(cache.writeDirectory(book, "Book", listOf(chapter)))
        assertTrue(cache.writeRich(book, chapter.url, html))
        assertTrue(cache.writeChapter(book, chapter.url, text))
        val reopened = OnlineNovelDiskCache(root, source, "rc50i-title-rules")
        assertEquals(chapter.title, reopened.readDirectory(book)?.chapters?.single()?.title)
        assertEquals(chapter.url, reopened.readDirectory(book)?.chapters?.single()?.url)
        assertEquals(html, reopened.readRich(book, chapter.url))
        assertEquals(text, reopened.readChapter(book, chapter.url))
        val mixed = OnlineNovelMixedContent.parse(requireNotNull(reopened.readRich(book, chapter.url)), chapter.url, source)
        assertEquals(text, mixed.text)
        assertEquals(1, mixed.text.split(title).size - 1)
        assertTrue(mixed.text.contains("First body."))
        assertTrue(mixed.text.contains("Second body."))
        assertTrue(mixed.text.contains("Subheading"))
    }

    @Test fun directoryVolumeMetadataRoundTripsWithoutRuleVariables() = withRoot { root ->
        val cache = OnlineNovelDiskCache(root, source, "rules")
        val labeled = chapters.mapIndexed { index, chapter ->
            chapter.copy(volumeTitle = if (index < 2) "第一卷" else null)
        }
        assertTrue(cache.writeDirectory(book, "Book", labeled))
        val restored = OnlineNovelDiskCache(root, source, "rules").readDirectory(book)!!.chapters
        assertEquals(labeled.map { it.volumeTitle }, restored.map { it.volumeTitle })
        assertEquals(labeled.map { it.url }, restored.map { it.url })
        assertTrue(restored.all { it.variables.isEmpty() })
    }

    @Test fun isolatesSourcesBooksAndChangedConfigurations() = withRoot { root ->
        val a = OnlineNovelDiskCache(root, source, "rules")
        assertTrue(a.writeDirectory(book, "Book", chapters))
        assertTrue(a.writeChapter(book, chapters[0].url, "first"))
        assertNull(a.readChapter("$book-other", chapters[0].url))
        val b = OnlineNovelDiskCache(root, source, "changed")
        val c = OnlineNovelDiskCache(root, "$source/other", "rules")
        for (other in listOf(b, c)) {
            assertNull(other.readDirectory(book))
            assertNull(other.readChapter(book, chapters[0].url))
            assertTrue(other.books().isEmpty())
        }
        assertTrue(c.writeChapter(book, chapters[0].url, "other"))
        assertTrue(a.clearSource())
        assertNull(a.readChapter(book, chapters[0].url))
        assertEquals("other", c.readChapter(book, chapters[0].url))
    }

    @Test fun enforcesEntryBudgetAndKeepsCurrentBookDirectoryWhenPossible() = withRoot { root ->
        val cache = OnlineNovelDiskCache(root, source, "rules", maxEntries = 2)
        assertTrue(cache.writeDirectory(book, "Book", chapters))
        assertTrue(cache.writeChapter(book, chapters[0].url, "first"))
        assertTrue(cache.writeChapter(book, chapters[1].url, "second"))
        assertNotNull(cache.readDirectory(book))
        assertNull(cache.readChapter(book, chapters[0].url))
        assertEquals("second", cache.readChapter(book, chapters[1].url))
        assertEquals(2, root.listFiles()!!.size)
    }

    @Test fun enforcesByteBudgetAndRejectsOversizedEntry() = withRoot { root ->
        val cache = OnlineNovelDiskCache(root, source, "rules", maxBytes = 10)
        assertFalse(cache.writeChapter(book, chapters[0].url, "a".repeat(11)))
        assertTrue(cache.writeChapter(book, chapters[0].url, "a".repeat(7)))
        assertTrue(cache.writeChapter(book, chapters[1].url, "b".repeat(7)))
        assertNull(cache.readChapter(book, chapters[0].url))
        assertEquals(7L, root.listFiles()!!.sumOf { it.length() })
        assertFalse(cache.writeChapter(book, chapters[2].url, " "))
    }

    @Test fun inventoryCountsUniqueChaptersAndDoesNotTouchCache() = withRoot { root ->
        val cache = OnlineNovelDiskCache(root, source, "rules")
        assertTrue(cache.writeDirectory(book, "Book", chapters))
        assertTrue(cache.writeChapter(book, chapters[0].url, "text"))
        assertTrue(cache.writeRich(book, chapters[0].url, "<p>text</p>"))
        assertTrue(cache.writeRich(book, chapters[1].url, "<p>second</p>"))
        assertTrue(cache.writeImage(book, "$book/image", byteArrayOf(1, 2, 3)))
        root.listFiles()!!.forEach { assertTrue(it.setLastModified(1_600_000_000_000L)) }
        val before = root.listFiles()!!.associate { it.name to it.lastModified() }
        val inventory = cache.inventory()
        val item = inventory.books.single()
        assertEquals(3, item.totalChapters)
        assertEquals(2, item.cachedChapters)
        assertEquals(1, item.imageFiles)
        assertEquals(root.listFiles()!!.sumOf { it.length() }, item.bytes)
        assertEquals(item.bytes, inventory.sourceBytes)
        assertEquals(item.bytes, inventory.totalBytes)
        assertEquals(5, inventory.totalFiles)
        assertEquals(before, root.listFiles()!!.associate { it.name to it.lastModified() })
    }

    @Test fun inventorySeparatesConfigurationAndGlobalBudget() = withRoot { root ->
        val old = OnlineNovelDiskCache(root, source, "old")
        val current = OnlineNovelDiskCache(root, source, "current")
        val other = OnlineNovelDiskCache(root, "https://other.example", "rules")
        assertTrue(old.writeDirectory(book, "Old", chapters))
        assertTrue(old.writeChapter(book, chapters[0].url, "old"))
        assertTrue(current.writeDirectory(book, "Current", chapters))
        assertTrue(other.writeChapter(book, chapters[0].url, "other"))
        val inventory = current.inventory()
        assertEquals("Current", inventory.books.single().title)
        assertEquals(0, inventory.books.single().cachedChapters)
        assertTrue(inventory.sourceBytes > inventory.books.single().bytes)
        assertTrue(inventory.totalBytes > inventory.sourceBytes)
        assertEquals(64L * 1024 * 1024, inventory.byteBudget)
        assertEquals(512, inventory.fileBudget)
    }

    @Test fun libraryInventoryCombinesCurrentSourcesWithoutDuplicatingStorage() = withRoot { root ->
        fun inspection(url: String, name: String, enabled: Boolean = true) =
            LegadoSourcePreflight.Inspection(name, url, enabled, emptyList(),
                kotlinx.serialization.json.buildJsonObject {})
        val a = inspection(source, "A")
        val b = inspection("https://other.example", "B")
        val disabled = inspection("https://disabled.example", "Disabled", false)
        for (item in listOf(a, b, disabled)) {
            val disk = OnlineNovelDiskCache(root, item.url, item.original.toString())
            val url = item.url + "/book"
            assertTrue(disk.writeDirectory(url, item.name, listOf(LegadoCssReader.Chapter("First", url + "/1"))))
            assertTrue(disk.writeChapter(url, url + "/1", "text"))
        }
        val inventory = OnlineNovelDiskCache.libraryInventory(root, listOf(a, b, disabled))
        assertEquals(setOf("A", "B"), inventory.books.map { it.cached.title }.toSet())
        assertEquals(6, inventory.totalFiles)
        assertEquals(root.listFiles()!!.sumOf { it.length() }, inventory.totalBytes)
    }

    @Test fun bookCleanupIsolatedAcrossBooksAndConfigurations() = withRoot { root ->
        val a = OnlineNovelDiskCache(root, source, "rules")
        val old = OnlineNovelDiskCache(root, source, "old")
        val other = OnlineNovelDiskCache(root, "https://other.example", "rules")
        assertTrue(a.writeDirectory(book, "Book", chapters))
        assertTrue(a.writeChapter(book, chapters[0].url, "text"))
        assertTrue(a.writeImage(book, "$book/image", byteArrayOf(1, 2)))
        assertTrue(a.writeChapter("$book-other", chapters[0].url, "another"))
        assertTrue(old.writeChapter(book, chapters[0].url, "old"))
        assertTrue(other.writeChapter(book, chapters[0].url, "other"))
        assertTrue(a.clearBook(book))
        assertNull(a.peekDirectory(book))
        assertNull(a.readChapter(book, chapters[0].url))
        assertNull(a.readImage(book, "$book/image"))
        assertEquals("another", a.readChapter("$book-other", chapters[0].url))
        assertEquals("old", old.readChapter(book, chapters[0].url))
        assertEquals("other", other.readChapter(book, chapters[0].url))
        assertTrue(a.clearBook(book))
    }

    @Test fun verifiedChaptersRejectCorruptAndImageOnlyFilesWithoutTouchingLru() = withRoot { root ->
        val cache = OnlineNovelDiskCache(root, source, "rules")
        assertTrue(cache.writeChapter(book, chapters[0].url, "readable"))
        assertTrue(cache.writeRich(book, chapters[1].url, "<p>valid text</p>"))
        assertTrue(cache.writeRich(book, chapters[2].url, "<img src=\"$source/image.png\">"))
        root.listFiles()!!.forEach { assertTrue(it.setLastModified(1_600_000_000_000L)) }
        val before = root.listFiles()!!.associate { it.name to it.lastModified() }
        assertEquals(setOf(chapters[0].url, chapters[1].url), cache.verifiedChapterUrls(book, chapters))
        assertEquals(before, root.listFiles()!!.associate { it.name to it.lastModified() })
        root.listFiles()!!.single { it.name.endsWith(".txt") }.writeBytes(byteArrayOf(0xc0.toByte(), 0x80.toByte()))
        assertEquals(setOf(chapters[1].url), cache.verifiedChapterUrls(book, chapters))
    }

    @Test fun duplicateDirectoryIsRejectedWithoutReplacingValidData() = withRoot { root ->
        val cache = OnlineNovelDiskCache(root, source, "rules")
        assertTrue(cache.writeDirectory(book, "Original", chapters))
        assertFalse(cache.writeDirectory(book, "Duplicate", listOf(chapters[0], chapters[0])))
        assertEquals("Original", cache.peekDirectory(book)?.title)
        assertEquals(chapters.map { it.url }, cache.peekDirectory(book)?.chapters?.map { it.url })
    }

    @Test fun corruptedFilesFailClosed() = withRoot { root ->
        val cache = OnlineNovelDiskCache(root, source, "rules")
        assertTrue(cache.writeDirectory(book, "Book", chapters))
        assertTrue(cache.writeChapter(book, chapters[0].url, "text"))
        root.listFiles()!!.single { it.name.endsWith(".dir") }.writeText("{broken")
        root.listFiles()!!.single { it.name.endsWith(".txt") }.writeBytes(byteArrayOf(0xc0.toByte(), 0x80.toByte()))
        assertNull(cache.readDirectory(book))
        assertNull(cache.readChapter(book, chapters[0].url))
        assertTrue(cache.books().isEmpty())
    }
}
