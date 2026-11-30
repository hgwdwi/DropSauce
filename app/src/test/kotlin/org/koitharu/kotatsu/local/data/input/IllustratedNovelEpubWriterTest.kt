package org.koitharu.kotatsu.local.data.input

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.ZipInputStream

class IllustratedNovelEpubWriterTest {
    private val url = "https://example.com/a.png"
    private val png = Base64.getDecoder().decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jf2sAAAAASUVORK5CYII=")
    private fun asset() = NovelIllustration("image/png", png, 1, 1)
    private fun chapter(html: String) = IllustratedNovelEpubWriter.Chapter("第一章", html)
    private fun archive(chapters: List<IllustratedNovelEpubWriter.Chapter>, assets: Map<String, NovelIllustration>): Map<String, ByteArray> {
        val out = ByteArrayOutputStream()
        IllustratedNovelEpubWriter.write("测试 & 小说", chapters, assets, out)
        val entries = linkedMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                entries[e.name] = zip.readBytes()
            }
        }
        return entries
    }

    @Test fun embedsAndDeduplicatesImages() {
        val second = "https://example.com/b.png"
        val entries = archive(listOf(chapter("""<p>开始</p><img src="$url"><p>结束</p><img src="$second">""")), mapOf(url to asset(), second to asset()))
        val path = entries.keys.single { it.startsWith("EPUB/images/") }
        assertArrayEquals(png, entries.getValue(path))
        val html = entries.getValue("EPUB/ch1.xhtml").toString(Charsets.UTF_8)
        val opf = entries.getValue("EPUB/book.opf").toString(Charsets.UTF_8)
        val local = path.removePrefix("EPUB/")
        assertTrue(html.indexOf("开始") < html.indexOf(local))
        assertTrue(html.indexOf(local) < html.indexOf("结束"))
        assertFalse(html.contains("https://example.com"))
        assertTrue(opf.contains("""href="$local" media-type="image/png""""))
        assertTrue(opf.contains("测试 &amp; 小说"))
        assertEquals("mimetype", entries.keys.first())
    }

    @Test fun acceptsIllustrationOnlyChapter() {
        val entries = archive(listOf(chapter("""<img src="$url">""")), mapOf(url to asset()))
        assertTrue(entries.getValue("EPUB/ch1.xhtml").toString(Charsets.UTF_8).contains("images/"))
    }

    @Test fun rejectsMissingAssetsAndExcessiveImages() {
        assertThrows(IllegalArgumentException::class.java) {
            archive(listOf(chapter("""<img src="$url">""")), emptyMap())
        }
        assertThrows(IllegalArgumentException::class.java) {
            IllustratedNovelEpubWriter.imageUrls(listOf(chapter((1..81).joinToString("") { """<img src="$url">""" })))
        }
    }

    @Test fun validatesSignaturesAndDimensions() {
        assertThrows(IllegalArgumentException::class.java) { NovelIllustration("image/jpeg", png, 1, 1) }
        assertThrows(IllegalArgumentException::class.java) { NovelIllustration("image/png", png, 8192, 8192) }
        assertThrows(IllegalArgumentException::class.java) { NovelIllustration("image/png", png, 0, 1) }
    }

    @Test fun stripsActiveMarkup() {
        val html = archive(listOf(chapter("""<script>alert(1)</script><p>正文</p><img src="$url" onerror="bad()">""")), mapOf(url to asset()))
            .getValue("EPUB/ch1.xhtml").toString(Charsets.UTF_8)
        assertFalse(html.contains("script"))
        assertFalse(html.contains("onerror"))
        assertFalse(html.contains("bad()"))
    }
}
