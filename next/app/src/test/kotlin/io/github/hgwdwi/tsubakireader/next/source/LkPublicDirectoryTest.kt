package io.github.hgwdwi.tsubakireader.next.source

import org.jsoup.Jsoup
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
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

    @Test fun publicSearchBuildsEncodedPageUrlAndParsesObservedRows() {
        val url = LkPublicDirectory.searchUrl("https://www.lightnovel.fun", "女神 & 魔法", 2)
        val parsed = url.toHttpUrlOrNull()!!
        assertEquals("/search", parsed.encodedPath)
        assertEquals("女神 & 魔法", parsed.queryParameter("keyword"))
        assertEquals("2", parsed.queryParameter("page"))
        val root = Jsoup.parse("""
            <div class="search-results">
              <article class="search-book-row">
                <a class="search-book-link" href="/book/10"><span class="search-hit">作品甲</span></a>
                <img class="pc-book-cover-img" src="/covers/10.jpg">
              </article>
              <article class="search-book-row">
                <a class="search-book-link" href="/book/11">作品乙</a>
              </article>
            </div><a href="/book/999">非搜索结果</a>
        """.trimIndent())
        val hits = LkPublicDirectory.searchHits(root, "lk", url)
        assertEquals(listOf("作品甲", "作品乙"), hits.map { it.title })
        assertEquals(listOf("https://www.lightnovel.fun/book/10", "https://www.lightnovel.fun/book/11"), hits.map { it.detailUrl })
    }

    @Test fun rejectsInvalidOrUnverifiedSearchResultPages() {
        val url = LkPublicDirectory.searchUrl("https://www.lightnovel.fun", "女神", 1)
        for (html in listOf("<h1>登录</h1>", "<div class='search-results'></div>",
            "<div class='search-results'><article class='search-book-row'><a class='search-book-link' href='https://example.test/book/10'>外部</a></article></div>")) {
            assertTrue(runCatching { LkPublicDirectory.searchHits(Jsoup.parse(html), "lk", url) }.isFailure)
        }
    }

    @Test fun decodesDirectStringsAndBooleansMixedWithIntegerReferences() {
        val root = Jsoup.parse("""
            <p>2 章 · 最近更新</p>
            <script id="__NUXT_DATA__" type="application/json">
            [
              {"id":"1043","chapterCount":1,"chaptersLoaded":true,"chaptersLoadError":false,"chapters":2},
              2,
              [3,4],
              {"id":"20","title":"Free chapter","order":5,"accessType":"public","locked":false,"unlocked":true,"braveRequired":false,"coinChapter":false,"coinPrice":5,"coinListPrice":6},
              {"id":"21","title":"Brave chapter","order":7,"accessType":"brave","locked":true,"unlocked":false,"braveRequired":true,"coinChapter":false,"coinPrice":6,"coinListPrice":6},
              0,0,1
            ]
            </script>
        """.trimIndent())
        val chapters = LkPublicDirectory.chapters(root, book)
        assertEquals(listOf("Free chapter", "Brave chapter"), chapters.map { it.title })
        assertEquals(listOf(false, true), chapters.map { it.locked })
        assertEquals(listOf(0, 1), chapters.map { it.order })
    }

    @Test fun matchesNumericDirectBookIdWithoutConfusingItWithAReference() {
        val root = Jsoup.parse("""
            <h1>Fixture</h1><p>2 章 · 最近更新</p>
            <script id="__NUXT_DATA__" type="application/json">
            [
              {"id":39704,"title":"Fixture","chapterCount":2,"chaptersLoaded":true,"chaptersLoadError":false,"chapters":1},
              [3,4],
              2,
              {"id":"20","title":"Free chapter","order":5,"accessType":"public","locked":false,"unlocked":true,"braveRequired":false,"coinChapter":false,"coinPrice":8,"coinListPrice":8},
              {"id":"21","title":"Brave chapter","order":7,"accessType":"brave","locked":true,"unlocked":false,"braveRequired":true,"coinChapter":false,"coinPrice":6,"coinListPrice":6},
              5,
              6,
              7,0
            ]
            </script>
        """.trimIndent())
        val chapters = LkPublicDirectory.chapters(root, book)
        assertEquals(listOf("Free chapter", "Brave chapter"), chapters.map { it.title })
        assertEquals(listOf(false, true), chapters.map { it.locked })
    }

    @Test fun decodesCompleteNuxtMetadataAndFailsClosedOnPermissions() {
        // Literal devalue-style references. No JavaScript evaluation.
        val root = Jsoup.parse("""
            <h1>Fixture</h1><p>2 章 · 最近更新</p>
            <a href="/reader/1043/20">First</a>
            <script id="__NUXT_DATA__" type="application/json">
            [{"id":1,"title":17,"chapterCount":2,"chaptersLoaded":3,"chaptersLoadError":4,"chapters":5},
              "39704",2,true,false,[6,7],
              {"id":8,"title":9,"order":10,"accessType":11,"locked":4,"unlocked":3,"braveRequired":4,"coinChapter":4,"coinPrice":12,"coinListPrice":12},
              {"id":13,"title":14,"order":15,"accessType":16,"locked":3,"unlocked":4,"braveRequired":3,"coinChapter":4,"coinPrice":12,"coinListPrice":12},
              "20","First",1,"public",0,"21","Second",2,"brave","Fixture"]
            </script>
        """.trimIndent())
        val chapters = LkPublicDirectory.chapters(root, book)
        assertEquals(listOf("First", "Second"), chapters.map { it.title })
        assertEquals(listOf(false, true), chapters.map { it.locked })
        assertEquals(listOf(0, 1), chapters.map { it.order })
        assertTrue(LkPublicDirectory.chapters(Jsoup.parse("<p>1 章 · 最近更新</p><a href='/reader/1043/20'>First</a>"), book).single().locked)
        val script = root.selectFirst("script")!!
        val original = script.data()
        script.html(original.replace("\"chapterCount\":2", "\"chapterCount\":3"))
        assertTrue(runCatching { LkPublicDirectory.chapters(root, book) }.isFailure)
        script.html(original.replace("[6,7]", "[6,6]"))
        assertTrue(runCatching { LkPublicDirectory.chapters(root, book) }.isFailure)
    }
}
