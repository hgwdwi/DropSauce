package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import okhttp3.HttpUrl.Companion.toHttpUrl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaiMangaV4OnlineTest {

    @Test fun searchRequestMatchesOfficialV4Contract() {
        val url = ZaiMangaV4Contract.searchUrl("测试", 1)
        val request = buildZaiMangaV4Request(url, null)
        assertEquals("GET", request.method)
        assertEquals("application/json", request.header("Accept"))
        assertEquals("Mozilla/5.0 (Linux; Android) Mobile", request.header("User-Agent"))
        assertEquals("0", request.url.queryParameter("source"))
        assertEquals("20", request.url.queryParameter("size"))
        assertNull(request.header("Platform"))
        assertNull(request.url.queryParameter("_v"))
        assertNull(request.header("Authorization"))
    }

    @Test fun detailAndChapterRequestsMatchOfficialV4VersionAndPlatform() {
        val detail = buildZaiMangaV4Request(ZaiMangaV4Contract.detailUrl("123"), null)
        assertEquals("2.2.5", detail.url.queryParameter("_v"))
        assertEquals("pc", detail.header("Platform"))

        val chapter = buildZaiMangaV4Request(ZaiMangaV4Contract.chapterUrl("123", "9"), null)
        assertEquals("2.2.5", chapter.url.queryParameter("_v"))
        assertEquals("h5", chapter.header("Platform"))

        val pcDetail = buildZaiMangaV4Request(ZaiMangaV4Contract.pcDetailUrl("123"), null)
        assertEquals("pc", pcDetail.header("Platform"))
        assertEquals("123", pcDetail.url.queryParameter("id"))
    }

    @Test fun bearerTokenIsOptionalAndNeverAcceptedWithHeaderInjection() {
        val url = ZaiMangaV4Contract.detailUrl("123")
        val request = buildZaiMangaV4Request(url, "user.token_123+/abc==")
        assertEquals("Bearer user.token_123+/abc==", request.header("Authorization"))

        assertNull(buildZaiMangaV4Request(url, null).header("Authorization"))
        assertNull(buildZaiMangaV4Request(url, "  ").header("Authorization"))
        assertTrue(runCatching {
            buildZaiMangaV4Request(url, "valid\r\nX-Evil: injected")
        }.isFailure)
        assertTrue(runCatching {
            buildZaiMangaV4Request(url, "token with spaces")
        }.isFailure)
    }

    @Test fun refusesForeignHostsAndPathsBeforeNetwork() {
        val foreign = "https://evil.example/app/v1/search/index".toHttpUrl()
        val wrongPath = "https://v4api.zaimanhua.com/private/token".toHttpUrl()
        val wrongPcPath = "https://manhua.zaimanhua.com/api/v1/comic/detail?id=123".toHttpUrl()
        assertTrue(runCatching { buildZaiMangaV4Request(foreign, null) }.isFailure)
        assertTrue(runCatching { buildZaiMangaV4Request(wrongPath, null) }.isFailure)
        assertTrue(runCatching { buildZaiMangaV4Request(wrongPcPath, null) }.isFailure)
    }
}
