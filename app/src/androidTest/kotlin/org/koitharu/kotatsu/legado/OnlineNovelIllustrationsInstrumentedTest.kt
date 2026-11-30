package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OnlineNovelIllustrationsInstrumentedTest {
    private val sourceUrl = "https://example.com"
    private val book = "$sourceUrl/book"
    private val url = "$sourceUrl/a.png"
    private val source = LegadoSourcePreflight.inspect(
        """{"bookSourceName":"Fixture","bookSourceUrl":"https://example.com","searchUrl":"/search?q={{key}}","ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},"ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},"ruleContent":{"content":"@css:#content@html"}}""",
    ).single()

    private suspend fun withCache(block: suspend (OnlineNovelDiskCache) -> Unit) {
        val root = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "online-images-" + UUID.randomUUID())
        try {
            block(OnlineNovelDiskCache(root, sourceUrl, "rules"))
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun cachedPngDecodesWithoutNetworkAndRichDirectoryIsDiscoverable() = runBlocking {
        withCache { cache ->
            val chapter = LegadoCssReader.Chapter("Images", "$book/1")
            assertTrue(cache.writeDirectory(book, "Book", listOf(chapter)))
            val html = """<img src="$url">"""
            assertTrue(cache.writeRich(book, chapter.url, html))
            assertEquals(html, cache.readRich(book, chapter.url))
            assertEquals(setOf(chapter.url), cache.cachedChapterUrls(book, listOf(chapter)))
            assertEquals(listOf(OnlineNovelDiskCache.BookSummary(book, "Book")), cache.books())

            val bitmap = Bitmap.createBitmap(37, 23, Bitmap.Config.ARGB_8888)
            val bytes = try {
                bitmap.eraseColor(Color.BLUE)
                val out = ByteArrayOutputStream()
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
                out.toByteArray()
            } finally {
                bitmap.recycle()
            }
            assertTrue(cache.writeImage(book, url, bytes))
            val loader = OnlineNovelIllustrations(LegadoHttpReader(source), cache, book, sourceUrl, offline = true)
            val loaded = loader.load(url)
            assertEquals(37, loaded.width)
            assertEquals(23, loaded.height)
            assertSame(loaded, loader.load(url))
            assertTrue(cache.clearSource())
            assertNull(cache.readImage(book, url))
            assertNull(cache.readRich(book, chapter.url))
        }
    }

    @Test fun offlineMissCorruptionAndForeignOriginFailClosed() = runBlocking {
        withCache { cache ->
            val loader = OnlineNovelIllustrations(LegadoHttpReader(source), cache, book, sourceUrl, offline = true)
            assertTrue(runCatching { loader.load(url) }.exceptionOrNull() is java.io.IOException)
            assertTrue(cache.writeImage(book, url, "not a raster".toByteArray()))
            assertTrue(runCatching { loader.load(url) }.exceptionOrNull() is java.io.IOException)
            val foreign = "https://foreign.example/a.png"
            assertTrue(cache.writeImage(book, foreign, byteArrayOf(1)))
            assertTrue(runCatching { loader.load(foreign) }.exceptionOrNull() is IllegalArgumentException)
            assertFalse(cache.writeImage(book, "$url-big", ByteArray(4 * 1024 * 1024 + 1)))
        }
    }
}
