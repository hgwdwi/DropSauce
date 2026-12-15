package io.github.hgwdwi.tsubakireader.next.source

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class Wenku8StaticDirectoryTest {
    private val base = "https://www.wenku8.cc"
    private val detail = "$base/book/1.htm"
    private val toc = "$base/novel/1/index.htm"

    @Test fun extractsOnlyUniqueSameOriginDirectoryLink() {
        val root = Jsoup.parse("""<a href="/novel/1/index.htm">小说目录</a>
            <a href="https://example.test/index.htm">小说目录</a>""")
        assertEquals(toc, Wenku8StaticDirectory.directoryUrl(root, detail, base))
        root.append("<a href='/novel/2/index.htm'>小說目錄</a>")
        assertNull(Wenku8StaticDirectory.directoryUrl(root, detail, base))
    }

    @Test fun skipsVolumeHeadingsAndInvalidLinksAndKeepsChapterOrder() {
        val root = Jsoup.parse("""
            <table class="css">
            <tr><td>第一卷</td></tr>
            <tr><td><a href="100.htm">序章</a></td><td><a href="101.htm">第一章</a></td></tr>
            <tr><td>第二卷</td></tr>
            <tr><td><a href="102.htm">第二章</a></td><td><a href="100.htm">重复序章</a></td></tr>
            <tr><td><a href="https://example.test/103.htm">外部链接</a></td>
            <td><a href="#top">返回</a></td><td><a href="index.htm">目录</a></td></tr>
            </table>
        """.trimIndent())
        val chapters = Wenku8StaticDirectory.chapters(root, toc, base)
        assertEquals(listOf("序章", "第一章", "第二章"), chapters.map { it.title })
        assertEquals(listOf(0, 1, 2), chapters.map { it.order })
        assertEquals("$base/novel/1/102.htm", chapters.last().url)
        assertTrue(Wenku8StaticDirectory.chapters(root, "https://example.test/index.htm", base).isEmpty())
    }

    @Test fun rejectsUnknownAndInsecureOrigins() {
        assertTrue(Wenku8StaticDirectory.applies(base))
        assertFalse(Wenku8StaticDirectory.applies("http://www.wenku8.cc"))
        assertFalse(Wenku8StaticDirectory.applies("https://www.wenku8.cc.example.test"))
    }
}
