package io.github.hgwdwi.tsubakireader.next.source

import org.junit.Assert.*
import org.junit.Test

class LkNovelJsonDecoderTest {
    private val base = "https://www.lightnovel.fun/"

    @Test fun mapsCollectionAndArticleSearchWithoutJavascript() {
        val response = """{"data":{"collections":[{"sid":12,"name":"系列","author":"作者"}],
            "articles":[{"sid":0,"aid":34,"title":"单篇"},{"sid":12,"aid":35,"name":"重复系列"},
            {"aid":"../bad","title":"无效"}]}}"""
        val hits = LkNovelJsonDecoder.searchHits(response, "lk", base)
        assertEquals(listOf("系列", "单篇"), hits.map { it.title })
        assertEquals(listOf(base + "cn/series/12", base + "cn/detail/34"), hits.map { it.detailUrl })
    }

    @Test fun decodesLiteralNuxtStateAndOrderedDirectory() {
        val response = """<script>window.__NUXT__={"data":[{"series":{"name":"系列","author":"作者",
            "articles":[{"aid":34,"title":"第一章"},{"aid":35,"title":"第二章"},{"aid":34,"title":"重复"}]}}]};</script>"""
        val detail = LkNovelJsonDecoder.detail(response, "lk", base + "cn/series/12")
        assertEquals("系列", detail.title)
        val chapters = LkNovelJsonDecoder.chapters(response, base)
        assertEquals(listOf("第一章", "第二章"), chapters.map { it.title })
        assertEquals(listOf(0, 1), chapters.map { it.order })
    }

    @Test fun readsArticleOnlyAndRejectsWrongIdentityOrExecutableState() {
        val chapter = NovelChapter("第一章", base + "cn/detail/34", 0)
        val response = """{"data":[{"article":{"aid":34,"content":"<p>正文。</p>"},"comments":{"list":[{"content":"评论"}]}}]}"""
        assertEquals("正文。", LkNovelJsonDecoder.content(response, chapter).text)
        assertTrue(runCatching { LkNovelJsonDecoder.content(response, chapter.copy(url = base + "cn/detail/35")) }.isFailure)
        assertTrue(runCatching { LkNovelJsonDecoder.decodeState("<script>window.__NUXT__=(function(){return {};})();</script>") }.isFailure)
        assertTrue(runCatching { LkNovelJsonDecoder.decodeState("<script>window.__NUXT__={}; alert(1);</script>") }.isFailure)
    }
}
