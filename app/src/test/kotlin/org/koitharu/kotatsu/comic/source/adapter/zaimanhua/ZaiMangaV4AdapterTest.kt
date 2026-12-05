package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaiMangaV4AdapterTest {

    @Test fun adapterRoutesSearchWorkAndPagesThroughSharedComicContracts() = runBlocking {
        val transport = ZaiMangaV4Transport { url: HttpUrl ->
            when {
                url.encodedPath.endsWith("/search/index") ->
                    """{"errno":0,"data":{"list":[{"comic_id":123,"title":"作品甲","cover":"https://unverified.example/c.jpg"}]}}"""
                url.encodedPath.endsWith("/comic/detail/123") ->
                    """{"errno":0,"data":{"data":{"comic_id":123,"title":"作品甲","chapters":[{"title":"第一卷","data":[{"chapter_id":11,"chapter_title":"第一话"}]}]}}}"""
                url.encodedPath.endsWith("/comic/chapter/123/11") ->
                    """{"errno":0,"data":{"data":{"canRead":true,"page_url_hd":["https://img.example/p.jpg"]}}}"""
                else -> error("Unexpected route: $url")
            }
        }
        val adapter = ZaiMangaV4Adapter(
            service = ZaiMangaV4Service(transport),
            enabled = true,
            allowed = { true },
            allowedImageHosts = setOf("img.example"),
        )

        val work = adapter.search("作品").single()
        assertEquals(ZAI_MANGA_V4_SOURCE_ID, work.sourceId)
        assertEquals("作品甲", work.title)
        assertTrue(work.url.contains("/comic/detail/123"))

        val chapter = adapter.chapters(work).single()
        assertEquals("第一话", chapter.title)
        assertEquals(work.url, chapter.workUrl)
        assertEquals(ZaiMangaV4Contract.chapterUrl("123", "11").toString(), chapter.url)

        val pages = adapter.pages(chapter)
        assertEquals(1, pages.size)
        assertEquals("https://img.example/p.jpg", pages.single().url)
        assertEquals(chapter.url, pages.single().chapterUrl)
    }

    @Test fun adapterRechecksLiveSourceEnablementAfterEngineCreation() = runBlocking {
        var enabled = true
        val transport = ZaiMangaV4Transport { url ->
            if (url.encodedPath.endsWith("/search/index")) {
                """{"errno":0,"data":{"list":[{"comic_id":123,"title":"作品甲"}]}}"""
            } else {
                error("Search-only test must not request other endpoints")
            }
        }
        val adapter = ZaiMangaV4Adapter(
            service = ZaiMangaV4Service(transport),
            enabled = true,
            allowed = { true },
            ensureSourceEnabled = { check(enabled) { "source disabled" } },
        )
        assertEquals(1, adapter.search("作品").size)
        enabled = false
        assertTrue(runCatching { runBlocking { adapter.search("作品") } }.isFailure)
    }

    @Test fun adapterFailsClosedWhenDisabledOrImageUrlIsUnsafe() = runBlocking {
        val noImageAllowlistTransport = ZaiMangaV4Transport { url ->
            when {
                url.encodedPath.endsWith("/search/index") ->
                    """{"errno":0,"data":{"list":[{"comic_id":123,"title":"作品甲"}]}}"""
                url.encodedPath.endsWith("/comic/detail/123") ->
                    """{"errno":0,"data":{"data":{"comic_id":123,"title":"作品甲","chapters":[{"data":[{"chapter_id":11,"chapter_title":"第一话"}]}]}}}"""
                else -> """{"errno":0,"data":{"data":{"page_url":["http://unknown.example/p.jpg"]}}}"""
            }
        }
        val disabled = ZaiMangaV4Adapter(ZaiMangaV4Service(noImageAllowlistTransport), false, { true })
        assertFalse(disabled.descriptor.enabled)
        assertTrue(runCatching { runBlocking { disabled.search("作品") } }.isFailure)

        val adapter = ZaiMangaV4Adapter(
            ZaiMangaV4Service(noImageAllowlistTransport),
            true,
            { true },
            emptySet(),
        )
        val work = adapter.search("作品").single()
        val chapter = adapter.chapters(work).single()
        assertTrue(runCatching { adapter.pages(chapter) }.isFailure)
    }
}
