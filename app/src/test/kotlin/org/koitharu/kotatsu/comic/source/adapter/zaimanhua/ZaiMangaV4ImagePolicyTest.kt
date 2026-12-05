package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaiMangaV4ImagePolicyTest {

    @Test fun acceptsOnlyHttpsPublicHostUrlsOnDefaultPort() {
        assertTrue(isSafeZaiMangaV4ImageUrl("https://cdn.example.org/page.jpg".toHttpUrl()))
        assertFalse(isSafeZaiMangaV4ImageUrl("http://cdn.example.org/page.jpg".toHttpUrl()))
        assertFalse(isSafeZaiMangaV4ImageUrl("https://127.0.0.1/page.jpg".toHttpUrl()))
        assertFalse(isSafeZaiMangaV4ImageUrl("https://localhost/page.jpg".toHttpUrl()))
        assertFalse(isSafeZaiMangaV4ImageUrl("https://cdn.example.org:8443/page.jpg".toHttpUrl()))
        assertFalse(isSafeZaiMangaV4ImageUrl("https://user@cdn.example.org/page.jpg".toHttpUrl()))
    }

    @Test fun imageRequestUsesSourceHeadersAndOptionalBearerToken() {
        val url = "https://cdn.example.org/page.jpg?sig=abc".toHttpUrl()
        val request = buildZaiMangaV4ImageRequest(url, "user.token_123+/abc==")
        assertEquals("https://www.zaimanhua.com/", request.header("Referer"))
        assertEquals("Mozilla/5.0 (Linux; Android) Mobile", request.header("User-Agent"))
        assertNull(request.header("Authorization")) // API token must never leak to a third-party CDN.

        val apiImageRequest = buildZaiMangaV4ImageRequest(
            "https://v4api.zaimanhua.com/page.jpg?sig=abc".toHttpUrl(),
            "user.token_123+/abc==",
        )
        assertEquals("Bearer user.token_123+/abc==", apiImageRequest.header("Authorization"))
        assertEquals("GET", request.method)
        assertTrue(runCatching {
            buildZaiMangaV4ImageRequest(
                "https://v4api.zaimanhua.com/page.jpg".toHttpUrl(),
                "bad\\r\\nHeader: injection",
            )
        }.isFailure)
    }

    @Test fun imageProviderOnlyLoadsPagesReturnedByItsOwnChapterSession() = runBlocking {
        var requested: HttpUrl? = null
        val api = ZaiMangaV4Transport { url ->
            when {
                url.encodedPath.endsWith("/search/index") ->
                    """{"errno":0,"data":{"list":[{"comic_id":123,"title":"作品甲"}]}}"""
                url.encodedPath.endsWith("/comic/detail/123") ->
                    """{"errno":0,"data":{"data":{"comic_id":123,"title":"作品甲","chapters":[{"data":[{"chapter_id":11,"chapter_title":"第一话"}]}]}}}"""
                else ->
                    """{"errno":0,"data":{"data":{"canRead":true,"page_url":["https://cdn.example.org/p.jpg?sig=abc"]}}}"""
            }
        }
        val imageTransport = ZaiMangaV4ImageTransport { url ->
            requested = url
            Response.Builder()
                .request(Request.Builder().url(url).build())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(ByteArray(0).toResponseBody())
                .build()
        }
        val adapter = ZaiMangaV4Adapter(
            service = ZaiMangaV4Service(api),
            enabled = true,
            allowed = { true },
            imageTransport = imageTransport,
        )

        val work = adapter.search("作品").single()
        val chapter = adapter.chapters(work).single()
        val page = adapter.pages(chapter).single()
        val content = adapter.loadPageContent(page)
        assertEquals(page.url, content.url)
        assertEquals(page.url, requested.toString())
        content.response?.close()

        val forged = page.copy(url = "https://attacker.example/evil.jpg")
        assertTrue(runCatching { adapter.loadPageContent(forged) }.isFailure)
        assertEquals(page.url, requested.toString())
    }
}
