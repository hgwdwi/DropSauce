package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

class ZaiMangaV4ServiceTest {

    @Test fun serviceRoutesSearchDetailAndChapterThroughV4Transport() = runBlocking {
        val requests = mutableListOf<HttpUrl>()
        val transport = ZaiMangaV4Transport { url ->
            requests += url
            when {
                url.encodedPath.endsWith("/search/index") ->
                    """{"errno":0,"data":{"list":[{"comic_id":123,"title":"作品甲","cover":"https://img.example/c.jpg"}]}}"""
                url.encodedPath.endsWith("/comic/detail/123") ->
                    """{"errno":0,"data":{"data":{"comic_id":123,"title":"作品甲","chapters":[{"title":"第一卷","data":[{"chapter_id":11,"chapter_title":"第一话"}]}]}}}"""
                url.encodedPath.endsWith("/comic/chapter/123/11") ->
                    """{"errno":0,"data":{"data":{"canRead":true,"page_url_hd":["https://img.example/p.jpg"]}}}"""
                else -> error("Unexpected route: $url")
            }
        }
        val service = ZaiMangaV4Service(transport)
        val hosts = setOf("img.example")

        assertEquals("作品甲", service.search("作品", 1, hosts).single().title)
        assertEquals("第一话", service.work("123", hosts).chapters.single().title)
        assertEquals(listOf("https://img.example/p.jpg"), service.pages("123", "11", hosts))
        assertEquals(
            listOf(
                "/app/v1/search/index",
                "/app/v1/comic/detail/123",
                "/app/v1/comic/chapter/123/11",
            ),
            requests.map { it.encodedPath },
        )
    }

    @Test fun serviceDoesNotUsePcFallbackWhenHiddenChaptersAreNotReadable() = runBlocking {
        val requests = mutableListOf<HttpUrl>()
        val transport = ZaiMangaV4Transport { url ->
            requests += url
            if (url.encodedPath == "/app/v1/comic/detail/123") {
                """{"errno":0,"data":{"data":{"comic_id":123,"title":"作品甲","isHideChapter":1,"canRead":false,"chapters":[{"title":"试看","data":[{"chapter_id":11,"chapter_title":"试看章节"}]}]}}}"""
            } else {
                error("Unreadable hidden chapters must not call the PC fallback: $url")
            }
        }
        val work = ZaiMangaV4Service(transport).work("123", emptySet())
        assertEquals(listOf("11"), work.chapters.map { it.id })
        assertEquals(1, requests.size)
    }

    @Test fun serviceUsesOfficialPcFallbackOnlyForReadableHiddenChapters() = runBlocking {
        val requests = mutableListOf<HttpUrl>()
        val transport = ZaiMangaV4Transport { url ->
            requests += url
            when {
                url.encodedPath == "/app/v1/comic/detail/123" ->
                    """{"errno":0,"data":{"data":{"comic_id":123,"title":"作品甲","isHideChapter":1,"canRead":true,"chapters":[]}}}"""
                url.encodedPath == "/api/v1/comic2/comic/detail" ->
                    """{"errno":0,"data":{"data":{"id":123,"chapterList":[{"title":"第一卷","data":[{"chapter_id":11,"chapter_title":"第一话"}]}]}}}"""
                else -> error("Unexpected route: $url")
            }
        }
        val work = ZaiMangaV4Service(transport).work("123", emptySet())
        assertEquals(listOf("11"), work.chapters.map { it.id })
        assertEquals(
            listOf(
                "/app/v1/comic/detail/123",
                "/api/v1/comic2/comic/detail",
            ),
            requests.map { it.encodedPath },
        )
        assertEquals("123", requests.last().queryParameter("id"))
    }
}
