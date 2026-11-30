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
