package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import okhttp3.HttpUrl.Companion.toHttpUrl

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaiMangaV4OnlineTest {

    @Test fun requestUsesCurrentV4HostAndMobileUserAgent() {
        val url = ZaiMangaV4Contract.searchUrl("测试", 1)
        val request = buildZaiMangaV4Request(url, null)
        assertEquals("GET", request.method)
        assertEquals("application/json", request.header("Accept"))
        assertEquals("Dart/3.4 (dart:io)", request.header("User-Agent"))
        assertEquals("h5", request.header("Platform"))
        assertEquals("2.3.4", request.url.queryParameter("_v"))
        assertNull(request.header("Authorization"))
    }

    @Test fun bearerTokenIsOptionalAndNeverAcceptedWithHeaderInjection() {
        val url = ZaiMangaV4Contract.detailUrl("123")
        val request = buildZaiMangaV4Request(url, "user.token_123+/abc==")
        assertEquals("Bearer user.token_123+/abc==", request.header("Authorization"))
        assertEquals("2.3.4", request.url.queryParameter("_v"))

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
        assertTrue(runCatching { buildZaiMangaV4Request(foreign, null) }.isFailure)
        assertTrue(runCatching { buildZaiMangaV4Request(wrongPath, null) }.isFailure)
    }
}
