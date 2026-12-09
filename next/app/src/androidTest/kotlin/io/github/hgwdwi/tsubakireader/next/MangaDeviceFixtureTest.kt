package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.hgwdwi.tsubakireader.next.source.*
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaDeviceFixtureTest {
    @Test fun searchToThreeDistinctDecodedPages() = runBlocking {
        val pngs = listOf(Color.RED, Color.GREEN, Color.BLUE).map { color ->
            val bitmap = Bitmap.createBitmap(48, 64, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(color)
            val bytes = ByteArrayOutputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                it.toByteArray()
            }
            bitmap.recycle()
            bytes
        }
        val source = SourceDescriptor("fixture", "Fixture", "https://fixture.example/",
            """{"schema":"tsubaki-manga-source","schemaVersion":"1","baseUrl":"https://fixture.example/",
            "search":{"url":"/search?q={{keyword}}","itemSelector":"a.result","title":"@text","detailUrl":"@href"},
            "detail":{"title":"h1@text"},
            "chapters":{"itemSelector":"a.chapter","title":"@text","url":"@href"},
            "pages":{"itemSelector":"img.page","imageUrl":"@src"}}""", false)
        val html = object : MangaHtmlTransport {
            override suspend fun get(url: String, headers: Map<String, String>): String =
                when (url) {
                    "https://fixture.example/search?q=test" -> """<a class="result" href="/comic">Test comic</a>"""
                    "https://fixture.example/comic" -> """<h1>Test comic</h1><a class="chapter" href="/chapter">Chapter 1</a>"""
                    "https://fixture.example/chapter" -> (0..2).joinToString("") {
                        """<img class="page" src="/page$it.png">"""
                    }
                    else -> error("Unexpected fixture request")
                }
        }
        val image = object : MangaImageTransport {
            override suspend fun get(url: String, headers: Map<String, String>): ByteArray {
                assertEquals("https://fixture.example/chapter", headers["Referer"])
                return pngs[url.substringAfterLast("page").substringBefore(".").toInt()]
            }
        }
        val engine = MangaCssSourceEngine(html, image)
        val hit = engine.search(source, MangaSearchRequest("test")).single()
        val detail = engine.loadDetail(source, hit.detailUrl)
        val chapter = engine.loadChapters(source, detail).single()
        val pages = engine.loadPages(source, chapter)
        assertEquals(3, pages.size)
        val colors = pages.map { page ->
            val bitmap = MangaImageDecoder.decode(engine.fetchImage(source, page))
            try {
                assertEquals(48, bitmap.width)
                assertEquals(64, bitmap.height)
                bitmap.getPixel(0, 0)
            } finally { bitmap.recycle() }
        }
        assertEquals(listOf(Color.RED, Color.GREEN, Color.BLUE), colors)
    }

    @Test fun rejectsSvgAndTruncatedRaster() {
        val bad = listOf("<svg xmlns='http://www.w3.org/2000/svg'/>".encodeToByteArray(),
            byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0))
        bad.forEach { bytes -> assertTrue(runCatching { MangaImageDecoder.decode(bytes) }.isFailure) }
    }
}
