package org.koitharu.kotatsu.comic.source.adapter.shenshi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.legado.LegadoUrl

class ShenshiSourceTest {
    private val base = ShenshiSource.defaultBase

    @Test fun acceptsOnlyPublicHttpsRootUrls() {
        assertEquals("https://www.wn03.ru/", ShenshiSource.parseBase("https://www.wn03.ru").toString())
        assertEquals("https://xn--zqss13cbje92k.luoyacheng.ip-ddns.com/",
            ShenshiSource.parseBase("https://绅士漫画.luoyacheng.ip-ddns.com").toString())
        for (invalid in listOf(
            "http://www.wn03.ru/",
            "https://user@www.wn03.ru/",
            "https://www.wn03.ru/path/",
            "https://localhost/",
            "https://127.0.0.1/",
            "https://example.test/",
            "https://www.wn03.ru:8443/",
        )) assertTrue("Should reject $invalid", runCatching { ShenshiSource.parseBase(invalid) }.isFailure)
    }

    @Test fun buildsKeywordTagAndCategoryRequestsWithoutScriptExecution() {
        val keyword = ShenshiSource.searchRequest(base, "测试作品")
        assertEquals("keyword", keyword.mode)
        assertEquals("测试作品", keyword.url.queryParameter("q"))
        assertEquals("/q/", keyword.url.encodedPath)
        assertEquals("create_time_DESC", keyword.url.queryParameter("s"))

        val tag = ShenshiSource.searchRequest(base, "#同人")
        assertEquals("tag", tag.mode)
        assertEquals("/albums-index-page-1-tag-%E5%90%8C%E4%BA%BA.html", tag.url.encodedPath)

        val category = ShenshiSource.searchRequest(base, "■1")
        assertEquals("category", category.mode)
        assertEquals("/albums-index-cate-1.html", category.url.encodedPath)
        assertEquals("/albums-index-page-2-cate-1.html", ShenshiSource.searchRequest(base, "■1", 2).url.encodedPath)
        assertTrue(runCatching { ShenshiSource.searchRequest(base, "■999") }.isFailure)
        assertTrue(runCatching { ShenshiSource.searchRequest(base, "#") }.isFailure)
    }

    @Test fun marksCollectionWorkUrlsAndRecoversTheirSearchQuery() {
        val collection = ShenshiSource.collectionUrl(base, "测试合集")
        assertEquals("/q/", collection.encodedPath)
        assertEquals("1", collection.queryParameter("dropsauce_collection"))
        assertEquals("测试合集", ShenshiSource.collectionQuery(collection, base))
        assertEquals(null, ShenshiSource.collectionQuery(base.resolve("/q/?q=测试合集")!!, base))
    }

    @Test fun collectionTermsAlwaysUseTheKeywordRoute() {
        for (term in listOf("#同人", "■1")) {
            val collection = ShenshiSource.collectionUrl(base, term)
            assertEquals("/q/", collection.encodedPath)
            assertEquals(term, collection.queryParameter("q"))
            assertEquals(term, ShenshiSource.collectionQuery(collection, base))
        }
        assertEquals("/albums-index-page-1-tag-%E5%90%8C%E4%BA%BA.html",
            ShenshiSource.searchRequest(base, "#同人").url.encodedPath)
    }

    @Test fun extractsOnlyForwardSearchPaginationLinks() {
        val responseUrl = base.resolve("/q/?q=作品&p=1")!!
        val html = """
            <div class="block-pagination">
              <a href="/q/?q=作品&p=1">1</a>
              <a href="/q/?q=作品&p=2">2</a>
              <a href="/q/?q=作品&p=3">3</a>
            </div>
        """.trimIndent()
        assertEquals(2, ShenshiSource.nextPage(html, responseUrl, base, 1))
        assertEquals(3, ShenshiSource.nextPage(html, responseUrl, base, 2))
        assertEquals(null, ShenshiSource.nextPage(html, responseUrl, base, 3))

        val tagHtml = """<div class="block-pagination"><a href="/albums-index-page-2-tag-test.html">下一页</a></div>"""
        assertEquals(
            2,
            ShenshiSource.nextPage(tagHtml, base.resolve("/albums-index-page-1-tag-test.html")!!, base, 1),
        )
    }

    @Test fun parsesAlbumSearchResultsAndMetadata() {
        val html = """
            <ul id="classify_container">
              <li class="cate-1">
                <a href="/albums/abc.html"><img alt="[作者甲]-作品甲" data-src="//cdn.wn03.ru/covers/a.webp"></a>
                <div class="info">120张图 2026-12-01</div>
              </li>
              <li class="cate-12">
                <a href="/albums/def.html"><img alt="作品乙" src="/covers/b.jpg"></a>
                <div class="info">42张图</div>
              </li>
            </ul>
        """.trimIndent()
        val items = ShenshiSource.searchItems(html, base.resolve("/q")!!, base, "keyword")
        assertEquals(listOf("作品甲", "作品乙"), items.map { it.title })
        assertEquals("作者甲", items.first().author)
        assertEquals("同人/汉化", items.first().category)
        assertEquals(120, items.first().imageCount)
        assertEquals("https://cdn.wn03.ru/covers/a.webp", items.first().coverUrl)
        assertEquals("https://www.wn03.ru/albums/abc.html", items.first().url)
    }

    @Test fun parsesImageTagsAndProtocolRelativeUrlsInPageHtml() {
        val chapter = base.resolve("/albums/abc.html")!!
        val html = """
            <div class="album-content">
              <img data-src="//cdn.wn03.ru/images/001.webp">
            </div>
            <script>var pageImage = "//cdn.wn03.ru/images/002.jpg";</script>
        """.trimIndent()
        assertEquals(
            listOf(
                "https://cdn.wn03.ru/images/001.webp",
                "https://cdn.wn03.ru/images/002.jpg",
            ),
            ShenshiSource.pageUrls(html, chapter, base),
        )
    }

    @Test fun rejectsForeignAlbumAndImageHosts() {
        val foreign = LegadoUrl.parse("https://outside.example/albums/abc.html")
        assertTrue(runCatching { ShenshiSource.requireSiteOrigin(foreign, base) }.isFailure)
        val chapter = base.resolve("/albums/abc.html")!!
        assertTrue(runCatching {
            ShenshiSource.pageUrls(
                """<div><img src="https://outside.example/001.jpg"></div>""",
                chapter,
                base,
            )
        }.isFailure)
        assertFalse(ShenshiSource.isAllowedImageUrl(
            LegadoUrl.parse("https://wn03.ru.evil.example/1.jpg"), base,
        ))
        assertTrue(ShenshiSource.isAllowedImageUrl(
            LegadoUrl.parse("https://cdn.external.org/1.jpg"), base,
        ))
        assertFalse(ShenshiSource.isAllowedImageUrl(
            LegadoUrl.parse("http://cdn.external.org/1.jpg"), base,
        ))
    }
}
