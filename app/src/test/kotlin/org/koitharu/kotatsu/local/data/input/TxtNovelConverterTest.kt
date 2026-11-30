package org.koitharu.kotatsu.local.data.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.Charset
import java.nio.charset.CharacterCodingException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

class TxtNovelConverterTest {

    @Test
    fun decodesUtf8BomAndNormalizesNewlines() {
        val original = "第一章\r\n你好\r再见"
        val bytes = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()) +
            original.toByteArray(Charsets.UTF_8)
        assertEquals("第一章\n你好\n再见", TxtNovelConverter.read(ByteArrayInputStream(bytes)))
    }

    @Test
    fun decodesGb18030AndUtf16Bom() {
        val text = "第一章 春天\n小说正文"
        assertEquals(text, TxtNovelConverter.decode(text.toByteArray(Charset.forName("GB18030"))))
        assertEquals(text, TxtNovelConverter.decode(byteArrayOf(0xff.toByte(), 0xfe.toByte()) +
            text.toByteArray(Charsets.UTF_16LE)))
    }

    @Test
    fun decodesShiftJisWhenExplicitlySelected() {
        val original = "プロローグ\n第１話 夜\n本文"
        val shiftJis = Charset.forName("Shift_JIS")
        assertEquals(original, TxtNovelConverter.decode(original.toByteArray(shiftJis), shiftJis))
    }

    @Test(expected = CharacterCodingException::class)
    fun explicitCharsetRejectsMalformedInputInsteadOfFallingBack() {
        TxtNovelConverter.decode(byteArrayOf(0x82.toByte()), Charset.forName("Shift_JIS"))
    }

    @Test
    fun decodesWindows31jWhenExplicitlySelected() {
        val original = "髙①㈱"
        val windows31j = Charset.forName("windows-31j")
        assertEquals(original, TxtNovelConverter.decode(original.toByteArray(windows31j), windows31j))
    }

    @Test(expected = CharacterCodingException::class)
    fun shiftJisRejectsWindows31jExtensionBytes() {
        val bytes = "髙".toByteArray(Charset.forName("windows-31j"))
        TxtNovelConverter.decode(bytes, Charset.forName("Shift_JIS"))
    }

    @Test
    fun unicodeBomTakesPrecedenceOverExplicitCharset() {
        val original = "第一章\n正文"
        val bytes = byteArrayOf(0xef.toByte(), 0xbb.toByte(), 0xbf.toByte()) +
            original.toByteArray(Charsets.UTF_8)
        assertEquals(original, TxtNovelConverter.decode(bytes, Charset.forName("Shift_JIS")))
    }

    @Test
    fun txtEncodingIntentValuesAreExplicitlyAllowlisted() {
        assertEquals(TxtNovelEncoding.AUTO, TxtNovelEncoding.fromIntentValue(null))
        assertEquals(TxtNovelEncoding.SHIFT_JIS, TxtNovelEncoding.fromIntentValue("Shift_JIS"))
        assertEquals(Charset.forName("GB18030"), TxtNovelEncoding.fromIntentValue("GB18030").charsetOrNull())
        assertEquals(Charset.forName("windows-31j"), TxtNovelEncoding.fromIntentValue("Windows-31J").charsetOrNull())
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownTxtEncodingIntentValue() {
        TxtNovelEncoding.fromIntentValue("x-user-defined")
    }

    @Test
    fun previewReportsActualBomAndFallbackEncoding() {
        val original = "第一章 春天\n小说正文"
        val bytes = original.toByteArray(Charset.forName("GB18030"))
        val preview = TxtNovelConverter.preview(ByteArrayInputStream(bytes))
        assertEquals("GB18030", preview.charset)
        assertTrue(preview.fallback)
        assertEquals(1, preview.chapterCount)
        assertEquals(listOf("第一章 春天"), preview.headings)
        assertEquals(original, preview.sample)
        val bom = byteArrayOf(0xff.toByte(), 0xfe.toByte()) + original.toByteArray(Charsets.UTF_16LE)
        val decoded = TxtNovelConverter.decodeWithInfo(bom, Charsets.UTF_8)
        assertEquals("UTF-16LE", decoded.charset)
        assertTrue(decoded.bom)
        assertEquals(original, decoded.text)
    }

    @Test
    fun detectsSpacedAndFullWidthNumberedHeadings() {
        val text = "第 １ 章 春\n正文\n第　２　話：夜\n本文\nChapter ３: Return\nBody"
        val chapters = TxtNovelConverter.chapters(text)
        assertEquals(listOf("第 １ 章 春", "第　２　話：夜", "Chapter ３: Return"), chapters.map { it.title })
        assertEquals(listOf("正文", "本文", "Body"), chapters.map { it.body })
    }

    @Test
    fun previewMatchesProductionSegmentationAndBoundsSample() {
        val text = "第一章\n" + "字".repeat(31999) + "😀" + "文".repeat(40000)
        val preview = TxtNovelConverter.preview(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
        assertEquals(TxtNovelConverter.chapters(text).size, preview.chapterCount)
        assertTrue(preview.sample.length <= 1200)
        assertTrue(preview.headings.size <= 8)
        val edge = TxtNovelConverter.preview(ByteArrayInputStream(("字".repeat(1199) + "😀").toByteArray()))
        assertEquals(1199, edge.sample.length)
    }

    @Test(expected = IOException::class)
    fun rejectsUtf32BomInsteadOfMisidentifyingUtf16() {
        TxtNovelConverter.decode(byteArrayOf(0xff.toByte(), 0xfe.toByte(), 0, 0, 65, 0, 0, 0))
    }

    @Test
    fun detectsChaptersAndPreservesPreface() {
        val chapters = TxtNovelConverter.chapters("前置文字\n第一章 春天\n正文一\n\n第二章：夏天\n正文二")
        assertEquals(listOf("正文", "第一章 春天", "第二章：夏天"), chapters.map { it.title })
        assertEquals(listOf("前置文字", "正文一\n", "正文二"), chapters.map { it.body })
    }

    @Test
    fun splitsLongUnchapteredTextWithoutBreakingSurrogatePair() {
        val original = "字".repeat(31999) + "😀" + "文".repeat(40000)
        val sections = TxtNovelConverter.chapters(original)
        assertTrue(sections.size > 1)
        assertEquals(original, sections.joinToString("") { it.body })
    }

    @Test
    fun preservesConsecutiveChapterHeadings() {
        val chapters = TxtNovelConverter.chapters("第一章\n第二章\n正文")
        assertEquals(listOf("第一章", "第二章"), chapters.map { it.title })
        assertEquals("", chapters.first().body)
    }

    @Test
    fun detectsCompactChineseHeadingAndKeepsNarrativeSentence() {
        val chapters = TxtNovelConverter.chapters("第一章初见\n\n第一章里发生了很多事情。\n第二章重逢\n正文")
        assertEquals(listOf("第一章初见", "第二章重逢"), chapters.map { it.title })
        assertEquals("\n第一章里发生了很多事情。", chapters.first().body)
    }

    @Test
    fun preservesLeadingAsciiIndentationInXhtml() {
        val out = ByteArrayOutputStream()
        TxtNovelConverter.writeEpub("书", listOf(
            TxtNovelConverter.Chapter("正文", "  第一段\n\t第二段\n　　第三段"),
        ), out)
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: error("Missing chapter")
                if (entry.name != "EPUB/ch1.xhtml") continue
                val xhtml = zip.readBytes().toString(Charsets.UTF_8)
                assertTrue(xhtml.contains("<p>&#160;&#160;第一段</p>"))
                assertTrue(xhtml.contains("<p>&#160;&#160;&#160;&#160;第二段</p>"))
                assertTrue(xhtml.contains("<p>　　第三段</p>"))
                break
            }
        }
    }

    @Test
    fun writesJapaneseLanguageMetadataWhenKanaIsPresent() {
        val output = ByteArrayOutputStream()
        TxtNovelConverter.writeEpub(
            "日本語の小説",
            listOf(TxtNovelConverter.Chapter("第一章 旅立ち", "彼女は静かな町を歩いた。")),
            output,
        )
        val entries = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue(entries.getValue("EPUB/ch1.xhtml").contains("xml:lang=\"ja\""))
        assertTrue(entries.getValue("EPUB/nav.xhtml").contains("xml:lang=\"ja\""))
        assertTrue(entries.getValue("EPUB/book.opf").contains("<dc:language>ja</dc:language>"))
    }

    @Test(expected = IOException::class)
    fun rejectsEmptyText() {
        TxtNovelConverter.decode("  \n".toByteArray())
    }

    @Test
    fun generatesValidXmlAndStoredMimetypeAsFirstEntry() {
        val output = ByteArrayOutputStream()
        TxtNovelConverter.writeEpub("书 & 名", listOf(
            TxtNovelConverter.Chapter("第一章 <题>", "　　<&> 😀\n\n下一行"),
        ), output)
        val entries = linkedMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(output.toByteArray())).use { zip ->
            val first = requireNotNull(zip.nextEntry)
            assertEquals("mimetype", first.name)
            assertEquals(ZipEntry.STORED, first.method)
            assertEquals("application/epub+zip", zip.readBytes().toString(Charsets.UTF_8))
            while (true) {
                val entry = zip.nextEntry ?: break
                val bytes = zip.readBytes()
                entries[entry.name] = bytes.toString(Charsets.UTF_8)
                DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
                    .newDocumentBuilder().parse(ByteArrayInputStream(bytes))
            }
        }
        assertEquals(setOf("META-INF/container.xml", "EPUB/ch1.xhtml", "EPUB/nav.xhtml", "EPUB/book.opf"), entries.keys)
        assertTrue(entries.getValue("EPUB/ch1.xhtml").contains("&lt;&amp;&gt; 😀"))
        assertTrue(entries.getValue("EPUB/book.opf").contains("书 &amp; 名"))
        assertTrue(entries.getValue("EPUB/book.opf").contains("<dc:language>zh</dc:language>"))
        assertTrue(entries.getValue("EPUB/nav.xhtml").contains("ch1.xhtml"))
    }
}
