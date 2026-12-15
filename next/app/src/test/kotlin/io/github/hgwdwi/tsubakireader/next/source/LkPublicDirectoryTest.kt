package io.github.hgwdwi.tsubakireader.next.source

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class LkPublicDirectoryTest {
    private val book = "https://www.lightnovel.fun/book/1043"

    @Test fun recognizesOnlyCurrentPublicRoutes() {
        assertTrue(LkPublicDirectory.isBookUrl(book))
        assertTrue(LkPublicDirectory.isReaderUrl("https://www.lightnovel.fun/reader/1043/286816"))
        assertFalse(LkPublicDirectory.isBookUrl("https://www.lightnovel.fun/cn/series/1043"))
        assertFalse(LkPublicDirectory.isBookUrl("https://www.lightnovel.fun.evil.test/book/1043"))
        assertFalse(LkPublicDirectory.isReaderUrl("http://www.lightnovel.fun/reader/1043/286816"))
    }

    @Test fun extractsOnlyCompleteSameBookDirectoryInDocumentOrder() {
        val root = Jsoup.parse("""
            <h1>合成测试作品</h1><p>2 章 · 最近更新 1 天前</p>
            <a href="/reader/1043/20">第一章</a>
            <a href="/reader/1043/21">第二章</a>
            <a href="/reader/1043/20">第一章</a>
            <a href="/reader/9999/20">其他作品</a>
            <a href="https://example.test/reader/1043/22">外部站点</a>
        """.trimIndent())
        assertEquals("合成测试作品", LkPublicDirectory.detail(root, "lk", book).title)
        val result = LkPublicDirectory.chapters(root, book)
        assertEquals(listOf("第一章", "第二章"), result.map { it.title })
        assertEquals(listOf(0, 1), result.map { it.order })
        assertEquals("https://www.lightnovel.fun/reader/1043/21", result.last().url)
    }

    @Test fun rejectsPartialOrUnverifiableChapterCounts() {
        val partial = Jsoup.parse("<p>36 章 · 最近更新 4 个月前</p>" +
            (1..8).joinToString("") { "<a href='/reader/1043/$it'>章节$it</a>" })
        assertTrue(runCatching { LkPublicDirectory.chapters(partial, book) }.isFailure)
        val missingCount = Jsoup.parse("<a href='/reader/1043/1'>第一章</a>")
        assertTrue(runCatching { LkPublicDirectory.chapters(missingCount, book) }.isFailure)
        val conflict = Jsoup.parse("<p>1 章 · 最近更新</p><a href='/reader/1043/1'>第一章</a><a href='/reader/1043/1'>第二章</a>")
        assertTrue(runCatching { LkPublicDirectory.chapters(conflict, book) }.isFailure)
    }
}
