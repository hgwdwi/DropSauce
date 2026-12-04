package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaiMangaSourceTest {
    private val base = ZaiMangaSource.base
    private val detailResponse = base.newBuilder().addPathSegments("api/v1/comic1/comic/detail").build()
    private val chapterResponse = base.newBuilder().addPathSegments("api/v1/comic1/chapter/detail").build()

    @Test fun searchUrlEncodesQueryAsSinglePathSegment() {
        val url = ZaiMangaSource.searchUrl("异世界 / 测试")
        assertEquals("/dynamic/%E5%BC%82%E4%B8%96%E7%95%8C%20%2F%20%E6%B5%8B%E8%AF%95", url.encodedPath)
    }

    @Test fun parsesSearchRowsAndExtractsStableSlug() {
        val html = """
            <ul class="update_con">
              <li>
                <div class="title"><a href="/sample-info.abc_123.html">作品甲</a></div>
                <div class="auth">作者甲</div>
                <img src="/cover/a.jpg">
              </li>
              <li>
                <div class="title"><a href="/other-info.xyz_9.html">作品乙</a></div>
                <div class="auth">作者乙</div>
                <img data-src="/cover/b.jpg">
              </li>
            </ul>
        """.trimIndent()
        val items = ZaiMangaSource.searchItems(html, base)
        assertEquals(listOf("作品甲", "作品乙"), items.map { it.title })
        assertEquals(listOf("abc_123", "xyz_9"), items.map { it.slug })
        assertEquals("abc_123", ZaiMangaSource.slugFromDetailUrl(items.first().url))
        assertEquals("作者甲", items.first().author)
        assertEquals("https://manhua.zaimanhua.com/cover/b.jpg", items.last().coverUrl)
    }

    @Test fun fixedApiUrlsContainOnlyDeclaredIdentifiers() {
        val detail = ZaiMangaSource.detailUrl("comic_1")
        assertEquals(" pc", detail.queryParameter("channel"))
        assertEquals("zmh", detail.queryParameter("app_name"))
        assertEquals("1.0.0", detail.queryParameter("version"))
        assertEquals("comic_1", detail.queryParameter("comic_py"))
        val chapter = ZaiMangaSource.chapterUrl("101", "202")
        assertEquals("pc", chapter.queryParameter("channel"))
        assertEquals("101", chapter.queryParameter("comic_id"))
        assertEquals("202", chapter.queryParameter("chapter_id"))
        assertFalse(chapter.queryParameterNames.contains("untrusted"))
        assertTrue(runCatching { ZaiMangaSource.chapterUrl("../escape", "202") }.isFailure)
    }

    @Test fun parsesWorkMetadataFromComicInfoObject() {
        val raw = """
            {"data":{"comicInfo":{
              "id":101,"title":"作品甲","authorName":"作者甲","cover":"/cover/a.jpg",
              "description":"简介","status":"连载","readerGroup":"普通",
              "types":["热血","冒险"],"lastUpdateChapterName":"第九话"
            }}}
        """.trimIndent()
        val work = ZaiMangaSource.work(raw, detailResponse)
        assertEquals("101", work.id)
        assertEquals("作品甲", work.title)
        assertEquals("作者甲", work.author)
        assertEquals("https://manhua.zaimanhua.com/cover/a.jpg", work.coverUrl)
        assertEquals(listOf("热血", "冒险"), work.types)
        assertEquals("第九话", work.lastUpdateChapterName)
    }

    @Test fun metadataCoverRequiresAnExplicitCdnWhenOffOrigin() {
        val raw = """{"data":{"comicInfo":{"id":1,"title":"作品","cover":"https://img.example/cover.jpg"}}}"""
        val cdn = LegadoUrl.parse("https://img.example/")
        assertEquals("https://img.example/cover.jpg", ZaiMangaSource.work(raw, detailResponse, cdn).coverUrl)
        assertTrue(runCatching { ZaiMangaSource.work(raw, detailResponse) }.isFailure)
    }

    @Test fun flattensVolumesAndChaptersInSourceDefinedReverseOrder() {
        val raw = """
            {"data":{"chapterList":[
              {"title":"第一卷","data":[
                {"chapter_title":"第一话","chapter_id":11},
                {"chapter_title":"第二话","chapter_id":12}
              ]},
              {"title":"第二卷","data":[
                {"chapter_title":"第三话","chapter_id":21},
                {"chapter_title":"第四话","chapter_id":22}
              ]}
            ]}}
        """.trimIndent()
        val result = ZaiMangaSource.directory(raw, base)
        assertEquals(
            listOf("第二卷", "第四话", "第三话", "第一卷", "第二话", "第一话"),
            result.map { when (it) {
                is ZaiMangaSource.DirectoryItem.Volume -> it.title
                is ZaiMangaSource.DirectoryItem.Chapter -> it.title
            } },
        )
        assertEquals("22", (result[1] as ZaiMangaSource.DirectoryItem.Chapter).id)
    }

    @Test fun unwrapsTheSingleJsonPathChapterListWrapper() {
        val raw = """
            {"data":{"chapterList":[[
              {"title":"第一卷","data":[
                {"chapter_title":"第一话","chapter_id":11}
              ]}
            ]]}}
        """.trimIndent()
        val result = ZaiMangaSource.directory(raw, base)
        assertEquals(listOf("第一卷", "第一话"), result.map { when (it) {
            is ZaiMangaSource.DirectoryItem.Volume -> it.title
            is ZaiMangaSource.DirectoryItem.Chapter -> it.title
        } })
    }

    @Test fun parsesPageUrlJsonStringAndPreservesPageOrder() {
        val raw = """{"data":{"page_url":"[\"/img/002.jpg\",\"/img/001.jpg\"]"}}"""
        val result = ZaiMangaSource.chapterPages(raw, chapterResponse, "101", "202")
        assertEquals(listOf(
            "https://manhua.zaimanhua.com/img/002.jpg",
            "https://manhua.zaimanhua.com/img/001.jpg",
        ), result.pages)
    }

    @Test fun allowsOnlyAnExplicitCdnOriginForImagePages() {
        val raw = """{"data":{"page_url":"[\"https://img.example/1.jpg\"]"}}"""
        val cdn = LegadoUrl.parse("https://img.example/")
        assertEquals("https://img.example/1.jpg",
            ZaiMangaSource.chapterPages(raw, chapterResponse, "101", "202", cdn).pages.single())
        assertTrue(runCatching {
            ZaiMangaSource.chapterPages(raw, chapterResponse, "101", "202")
        }.isFailure)
    }

    @Test fun rejectsAmbiguousOrUnsafeDocuments() {
        val duplicateInfo = """{"a":{"comicInfo":{"id":1,"title":"A"}},"b":{"comicInfo":{"id":2,"title":"B"}}}"""
        val duplicatePages = """{"page_url":"[\"/img/1.jpg\",\"/img/1.jpg\"]"}"""
        val externalPages = """{"page_url":"[\"https://outside.example/1.jpg\"]"}"""
        assertTrue(runCatching { ZaiMangaSource.work(duplicateInfo, detailResponse) }.isFailure)
        assertTrue(runCatching { ZaiMangaSource.chapterPages(duplicatePages, chapterResponse, "1", "2") }.isFailure)
        assertTrue(runCatching { ZaiMangaSource.chapterPages(externalPages, chapterResponse, "1", "2") }.isFailure)
        assertTrue(runCatching { ZaiMangaSource.searchItems(
            """<li class="update_con"><div class="title"><a href="https://outside.example/info.1.html">A</a></div></li>""",
            base,
        ) }.isFailure)
    }
}
