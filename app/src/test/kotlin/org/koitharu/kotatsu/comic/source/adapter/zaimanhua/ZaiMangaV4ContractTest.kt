package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaiMangaV4ContractTest {

    @Test fun buildsEncodedSearchAndFixedDetailChapterUrls() {
        val search = ZaiMangaV4Contract.searchUrl("异世界 / 测试", 2)
        assertEquals("v4api.zaimanhua.com", search.host)
        assertEquals("/app/v1/search/index", search.encodedPath)
        assertEquals("异世界 / 测试", search.queryParameter("keyword"))
        assertEquals("2", search.queryParameter("page"))
        assertEquals("0", search.queryParameter("source"))
        assertEquals("20", search.queryParameter("size"))
        assertEquals(null, search.queryParameter("sort"))

        val detail = ZaiMangaV4Contract.detailUrl("comic_123")
        assertEquals("/app/v1/comic/detail/comic_123", detail.encodedPath)
        assertEquals("2.2.5", detail.queryParameter("_v"))
        assertEquals(null, detail.queryParameter("channel"))

        val chapter = ZaiMangaV4Contract.chapterUrl("comic_123", "chapter_9")
        assertEquals("/app/v1/comic/chapter/comic_123/chapter_9", chapter.encodedPath)
        assertEquals("2.2.5", chapter.queryParameter("_v"))
        val pcDetail = ZaiMangaV4Contract.pcDetailUrl("123")
        assertEquals("manhua.zaimanhua.com", pcDetail.host)
        assertEquals("/api/v1/comic2/comic/detail", pcDetail.encodedPath)
        assertEquals("123", pcDetail.queryParameter("id"))
        assertTrue(runCatching { ZaiMangaV4Contract.detailUrl("../escape") }.isFailure)
    }

    @Test fun parsesSearchDataListAndOmitsUnsafeCoverHosts() {
        val raw = """
            {"errno":0,"data":{"list":[
              {"id":0,"comic_id":123,"title":"作品甲","authors":"作者甲","cover":"https://img.example/a.jpg",
               "last_update_chapter_name":"最新一话","status":"连载","types":"热血/冒险"},
              {"id":456,"comic_id":0,"name":"作品乙","cover":null,"types":"校园"}
            ]}}
        """.trimIndent()
        val items = ZaiMangaV4Contract.parseSearch(raw, setOf("img.example"))
        assertEquals(listOf("123", "456"), items.map { it.id })
        assertEquals(listOf("作品甲", "作品乙"), items.map { it.title })
        assertEquals(listOf("连载", "热血", "冒险"), items.first().tags)
        assertEquals("最新一话", items.first().description)
        assertEquals("https://img.example/a.jpg", ZaiMangaV4Contract.parseSearch(raw, emptySet()).first().cover)
        val unsafeCover = raw.replace("https://img.example/a.jpg", "http://img.example/a.jpg")
        assertEquals(null, ZaiMangaV4Contract.parseSearch(unsafeCover, emptySet()).first().cover)
    }

    @Test fun parsesWorkGroupsAndPrefersHdPagesWithFallback() {
        val detail = """
            {"errno":0,"data":{"data":{
              "comic_id":123,"title":"作品甲","cover":"https://img.example/cover.jpg",
              "authors":[{"tag_name":"作者甲"}],
              "status":[{"tag_name":"连载"}],
              "types":[{"tag_name":"奇幻"}],
              "chapters":[
                {"title":"第一卷","data":[
                  {"chapter_id":11,"chapter_title":"第一话"},
                  {"chapter_id":12,"chapter_title":"第二话"}
                ]}
              ]
            }}}
        """.trimIndent()
        val work = ZaiMangaV4Contract.parseWork(detail, "123", setOf("img.example"))
        assertEquals("作品甲", work.title)
        assertEquals(listOf("作者甲"), work.authors)
        assertEquals(listOf("连载"), work.status)
        assertEquals(listOf("奇幻"), work.tags)
        assertEquals(listOf("第一话", "第二话"), work.chapters.map { it.title })

        val hd = """
            {"errno":0,"data":{"data":{
              "canRead":true,
              "page_url_hd":["https://img.example/hd1.jpg","https://img.example/hd2.jpg"],
              "page_url":["https://img.example/low.jpg"]
            }}}
        """.trimIndent()
        assertEquals(
            listOf("https://img.example/hd1.jpg", "https://img.example/hd2.jpg"),
            ZaiMangaV4Contract.parsePages(hd, "123", "11", setOf("img.example")),
        )

        val fallback = """{"errno":0,"data":{"data":{"canRead":true,"page_url":["https://img.example/low.jpg"]}}}"""
        assertEquals(
            listOf("https://img.example/low.jpg"),
            ZaiMangaV4Contract.parsePages(fallback, "123", "11", setOf("img.example")),
        )
    }

    @Test fun parsesHiddenReadableChapterStateAndPcChapterFallback() {
        val hidden = """
            {"errno":0,"data":{"data":{
              "comic_id":123,"title":"作品甲","isHideChapter":1,"canRead":true,"chapters":[]
            }}}
        """.trimIndent()
        val work = ZaiMangaV4Contract.parseWork(hidden, "123", emptySet())
        assertTrue(work.isHideChapter)
        assertEquals(true, work.canRead)
        assertTrue(work.chapters.isEmpty())

        val pc = """
            {"errno":0,"data":{"data":{
              "id":123,"lastUpdateChapterId":12,"lastUpdateTime":1700000000,
              "chapterList":[{"title":"第一卷","data":[
                {"chapter_id":11,"chapter_title":"第一话"},
                {"chapter_id":12,"chapter_title":"第二话"}
              ]}]
            }}}
        """.trimIndent()
        val chapters = ZaiMangaV4Contract.parsePcChapters(pc, "123")
        assertEquals(listOf("第一话", "第二话"), chapters.map { it.title })
        assertEquals(listOf("11", "12"), chapters.map { it.id })
    }

    @Test fun rejectsChapterImagesWhenReadPermissionIsFalseOrMissing() {
        val unreadable = """{"errno":0,"data":{"data":{"canRead":false,"page_url":["https://img.example/a.jpg"]}}}"""
        val missingFlag = """{"errno":0,"data":{"data":{"page_url":["https://img.example/a.jpg"]}}}"""
        assertTrue(runCatching {
            ZaiMangaV4Contract.parsePages(unreadable, "123", "11", setOf("img.example"))
        }.isFailure)
        assertTrue(runCatching {
            ZaiMangaV4Contract.parsePages(missingFlag, "123", "11", setOf("img.example"))
        }.isFailure)
    }

    @Test fun rejectsApiErrorsMalformedBodiesAndUntrustedImageUrls() {
        assertTrue(runCatching {
            ZaiMangaV4Contract.parseSearch("""{"errno":401,"errmsg":"unauthorized","data":{"list":[]}}""", emptySet())
        }.isFailure)
        assertTrue(runCatching {
            ZaiMangaV4Contract.parsePages(
                """{"errno":0,"data":{"data":{"canRead":true,"page_url":["http://evil.example/a.jpg"]}}}""",
                "1", "2", setOf("img.example"),
            )
        }.isFailure)
        assertTrue(runCatching {
            ZaiMangaV4Contract.parseSearch("""{"errno":0,"data":{"list":[{"id":"../x","title":"坏"}]}}""", emptySet())
        }.isFailure)
    }
}
