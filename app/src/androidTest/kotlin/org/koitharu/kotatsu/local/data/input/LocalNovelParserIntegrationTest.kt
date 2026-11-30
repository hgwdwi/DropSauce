package org.koitharu.kotatsu.local.data.input

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.local.data.LocalShelf
import org.koitharu.kotatsu.local.data.LocalShelfClassifier
import java.io.File
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Exercise real EPUB/XML/URI parsing on Android using private synthetic fixtures. */
@RunWith(AndroidJUnit4::class)
class LocalNovelParserIntegrationTest {

    @Test
    fun utf8TxtRoundTripPreservesChaptersAndText() = withFixture { dir ->
        verifyTextRoundTrip(dir, Charsets.UTF_8)
    }

    @Test
    fun gb18030TxtRoundTripPreservesChaptersAndText() = withFixture { dir ->
        verifyTextRoundTrip(dir, Charset.forName("GB18030"))
    }

    @Test
    fun epubMetadataSpineAndNavAreConsistent() = withFixture { dir ->
        val file = File(dir, "Metadata.epub")
        writeMetadataBook(file)
        val book = EpubParser.parse(file)
        assertEquals("QA Novel", book.title)
        assertEquals(setOf("QA Author"), book.authors)
        assertEquals("Synthetic fixture", book.description)
        assertEquals(listOf("Opening", "Ending"), book.spine.map { it.title })
        assertEquals(listOf("OPS/one.xhtml", "OPS/two.xhtml"), book.toc.map { it.href })
        val parser = checkNotNull(LocalMangaParser.getOrNull(file))
        val summary = parser.getManga(withDetails = false).manga
        val full = parser.getManga(withDetails = true).manga
        assertEquals(summary.id, full.id)
        assertNull(summary.chapters)
        assertEquals(book.title, full.title)
        assertEquals(book.authors, full.authors)
        assertEquals(LocalShelf.NOVELS, LocalShelfClassifier.classify(file))
        val chapters = checkNotNull(full.chapters)
        assertEquals(book.spine.map { it.title }, chapters.map { it.title })
        for ((chapter, item) in chapters.zip(book.spine)) {
            val page = LocalMangaParser(Uri.parse(chapter.url)).getPages(chapter).single()
            assertEquals(chapter.url, page.url)
            assertEquals(item.href, Uri.parse(page.url).fragment)
            ZipFile(file).use { zip ->
                assertTrue(zip.getEntry(item.href) != null)
            }
        }
    }

    @Test
    fun epubCollectionSortsVolumesAndKeepsDistinctChapterIds() = withFixture { dir ->
        val collection = File(dir, "Collection").apply { check(mkdir()) }
        writeTextBook(File(collection, "Volume 10.epub"), "Ten", "End")
        writeTextBook(File(collection, "Volume 2.epub"), "Two", "Start")
        val parser = checkNotNull(LocalMangaParser.getOrNull(collection))
        val a = parser.getManga(withDetails = true).manga
        val b = parser.getManga(withDetails = true).manga
        val chapters = checkNotNull(a.chapters)
        assertEquals(LocalShelf.NOVELS, LocalShelfClassifier.classify(collection))
        assertEquals(listOf(1, 2), chapters.map { it.volume })
        assertEquals(listOf("Two", "Ten"), chapters.map { it.title })
        assertEquals(2, chapters.map { it.id }.toSet().size)
        assertEquals(chapters.map { it.id }, checkNotNull(b.chapters).map { it.id })
        assertEquals(a.id, b.id)
    }

    @Test
    fun malformedEpubCannotBeParsedAsReadableBook() = withFixture { dir ->
        val file = File(dir, "Malformed.epub")
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.entry("README.txt", "Missing container and OPF")
        }
        assertTrue(runCatching { EpubParser.parse(file) }.isFailure)
        assertTrue(runCatching { LocalMangaParser(file).getManga(withDetails = true) }.isFailure)
    }

    private suspend fun verifyTextRoundTrip(dir: File, charset: Charset) {
        val original = "第一章 初见\n测试正文 & <标记>。\n第二章 再见\n中文内容保持完整。"
        val decoded = TxtNovelConverter.read(original.toByteArray(charset).inputStream())
        assertEquals(original, decoded)
        val chapters = TxtNovelConverter.chapters(decoded)
        val file = File(dir, "Converted.epub")
        file.outputStream().use { TxtNovelConverter.writeEpub("测试小说", chapters, it) }
        val book = EpubParser.parse(file)
        assertEquals("测试小说", book.title)
        assertEquals(listOf("第一章 初见", "第二章 再见"), book.spine.map { it.title })
        assertEquals(book.spine.map { it.href }, book.toc.map { it.href })
        val details = LocalMangaParser(file).getManga(withDetails = true).manga
        assertEquals(book.spine.map { it.title }, checkNotNull(details.chapters).map { it.title })
        ZipFile(file).use { zip ->
            val first = zip.getInputStream(checkNotNull(zip.getEntry(book.spine.first().href)))
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            assertTrue(first.contains("测试正文 &amp; &lt;标记&gt;。"))
            val second = zip.getInputStream(checkNotNull(zip.getEntry(book.spine.last().href)))
                .bufferedReader(Charsets.UTF_8).use { it.readText() }
            assertTrue(second.contains("中文内容保持完整。"))
        }
    }

    private fun writeTextBook(file: File, title: String, body: String) {
        file.outputStream().use {
            TxtNovelConverter.writeEpub(title, listOf(TxtNovelConverter.Chapter(title, body)), it)
        }
    }

    private fun writeMetadataBook(file: File) {
        ZipOutputStream(file.outputStream()).use { zip ->
            zip.entry("META-INF/container.xml", """<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0"><rootfiles><rootfile full-path="OPS/book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
            zip.entry("OPS/book.opf", """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id"><metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">urn:qa:novel</dc:identifier><dc:title>QA Novel</dc:title><dc:creator>QA Author</dc:creator><dc:description>Synthetic fixture</dc:description><dc:language>en</dc:language></metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/><item id="two" href="two.xhtml" media-type="application/xhtml+xml"/><item id="one" href="one.xhtml" media-type="application/xhtml+xml"/></manifest><spine><itemref idref="one"/><itemref idref="two"/></spine></package>""")
            zip.entry("OPS/nav.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>Contents</title></head><body><nav epub:type="toc"><ol><li><a href="one.xhtml">Opening</a></li><li><a href="two.xhtml">Ending</a></li></ol></nav></body></html>""")
            zip.entry("OPS/two.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>Ending</title></head><body><p>Second chapter</p></body></html>""")
            zip.entry("OPS/one.xhtml", """<html xmlns="http://www.w3.org/1999/xhtml"><head><title>Opening</title></head><body><p>First chapter</p></body></html>""")
        }
    }

    private fun ZipOutputStream.entry(path: String, text: String) {
        putNextEntry(ZipEntry(path))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun withFixture(block: suspend (File) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.cacheDir, "novel-qa-" + UUID.randomUUID())
        check(dir.mkdir())
        try {
            runBlocking { block(dir) }
        } finally {
            check(dir.deleteRecursively())
        }
    }
}
