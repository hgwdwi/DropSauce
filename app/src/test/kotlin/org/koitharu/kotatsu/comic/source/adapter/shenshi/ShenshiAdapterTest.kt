package org.koitharu.kotatsu.comic.source.adapter.shenshi

import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.comic.source.ComicSourceTrust

class ShenshiAdapterTest {
    private val base = ShenshiSource.defaultBase

    private class FakeTransport : ShenshiTransport {
        val requests = mutableListOf<String>()
        val referers = mutableListOf<HttpUrl>()

        override suspend fun htmlGet(url: HttpUrl): String {
            requests += "GET $url"
            return when (url.encodedPath) {
                "/q/" -> when (url.queryParameter("q")) {
                    "合集" -> if (url.queryParameter("p") == "2") {
                        """
                            <ul id="classify_container">
                              <li class="cate-1"><a href="/albums/ghi.html"><img alt="作品丙"></a></li>
                            </ul>
                        """.trimIndent()
                    } else {
                        """
                            <ul id="classify_container">
                              <li class="cate-1"><a href="/albums/abc.html"><img alt="作品甲"></a></li>
                              <li class="cate-1"><a href="/albums/def.html"><img alt="作品乙"></a></li>
                            </ul>
                            <div class="block-pagination">
                              <a href="/q/?q=合集&p=1">1</a>
                              <a href="/q/?q=合集&p=2">2</a>
                            </div>
                        """.trimIndent()
                    }
                    else -> if (url.queryParameter("p") == "2") {
                        """
                            <ul id="classify_container">
                              <li class="cate-1"><a href="/albums/def.html"><img alt="作品乙"></a></li>
                            </ul>
                        """.trimIndent()
                    } else {
                        """
                            <ul id="classify_container">
                              <li class="cate-1"><a href="/albums/abc.html"><img alt="作品甲"></a></li>
                            </ul>
                            <div class="block-pagination">
                              <a href="/q/?q=测试&p=1">1</a>
                              <a href="/q/?q=测试&p=2">2</a>
                            </div>
                        """.trimIndent()
                    }
                }
                "/albums/abc.html" -> """
                    <div class="album-content">
                      <img src="//cdn.wn03.ru/images/001.png">
                      <img src="//cdn.wn03.ru/images/002.png">
                    </div>
                """.trimIndent()
                else -> error("Unexpected URL")
            }
        }

        override suspend fun image(url: HttpUrl, referer: HttpUrl): Response {
            requests += "IMAGE $url"
            referers += referer
            val bytes = byteArrayOf(
                0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a,
                0x00, 0x00, 0x00, 0x00,
            )
            return Response.Builder()
                .request(Request.Builder().url(url).get().build())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body(bytes.toResponseBody("image/png".toMediaType()))
                .build()
        }
    }

    private fun adapter(
        enabled: Boolean = true,
        allowed: () -> Boolean = { true },
        transport: FakeTransport = FakeTransport(),
    ): Triple<ShenshiAdapter, FakeTransport, ComicSourceEngine> {
        val source = ShenshiAdapter(
            base = base,
            enabled = enabled,
            ensureSourceEnabled = { check(enabled) },
            allowed = allowed,
            transport = transport,
        )
        return Triple(source, transport, ComicSourceEngine(listOf(source)))
    }

    @Test fun searchChapterPageAndImageUseTheSameSourceEngine() = runBlocking {
        val (source, transport, engine) = adapter()
        assertEquals("UNVERIFIED", source.descriptor.trust.name)
        assertEquals(ComicSourceTrust.UNVERIFIED, source.descriptor.trust)

        val result = engine.searchPage(SHENSHI_SOURCE_ID, "测试")
        val work = result.works.single()
        assertEquals("作品甲", work.title)
        val next = requireNotNull(result.next)
        val secondPage = engine.searchPage(SHENSHI_SOURCE_ID, "测试", next)
        assertEquals("作品乙", secondPage.works.single().title)
        assertEquals(null, secondPage.next)

        val chapter = engine.chapters(work).single()
        assertEquals("单章", chapter.title)
        val pages = engine.pages(chapter)
        assertEquals(
            listOf(
                "https://cdn.wn03.ru/images/001.png",
                "https://cdn.wn03.ru/images/002.png",
            ),
            pages.map { it.url },
        )

        val content = requireNotNull(engine.loadPageContent(pages.first()))
        requireNotNull(content.response).use { response ->
            assertEquals(pages.first().url, content.url)
            assertTrue(response.isSuccessful)
            assertEquals("image/png", response.body.contentType()?.let { "${it.type}/${it.subtype}" })
        }
        assertTrue(transport.requests.any { it.startsWith("IMAGE ") })
        assertEquals(base.toString(), transport.referers.single().toString())
    }

    @Test fun collectionPrefixBuildsOneWorkAndLoadsAlbumsAcrossSearchPages() = runBlocking {
        val (_, transport, engine) = adapter()
        val work = engine.search("@合集", listOf(SHENSHI_SOURCE_ID)).single().works.single()
        assertEquals("📚合集", work.title)
        assertEquals("1", org.koitharu.kotatsu.legado.LegadoUrl.parse(work.url)
            .queryParameter("dropsauce_collection"))

        val chapters = engine.chapters(work)
        assertEquals(listOf("作品甲", "作品乙", "作品丙"), chapters.map { it.title })
        assertEquals(listOf(0, 1, 2), chapters.map { it.ordinal })
        assertTrue(chapters.all { it.workUrl == work.url })
        assertTrue(transport.requests.count { it.startsWith("GET https://www.wn03.ru/q/") } >= 3)
    }

    @Test fun disabledOrRevokedSourceDoesNotIssueRequests() = runBlocking {
        val (_, disabledTransport, disabledEngine) = adapter(enabled = false)
        assertTrue(disabledEngine.searchPage(SHENSHI_SOURCE_ID, "作品").works.isEmpty())
        assertTrue(disabledTransport.requests.isEmpty())

        var allowed = true
        val (_, revokedTransport, revokedEngine) = adapter(allowed = { allowed })
        allowed = false
        assertTrue(revokedEngine.searchPage(SHENSHI_SOURCE_ID, "作品").works.isEmpty())
        assertTrue(revokedTransport.requests.isEmpty())
    }

    @Test fun rejectsForgedWorkAndImageReferences() = runBlocking {
        val (source, transport, _) = adapter()
        assertTrue(runCatching {
            source.chapters(
                org.koitharu.kotatsu.comic.source.ComicWork(
                    SHENSHI_SOURCE_ID,
                    "伪造作品",
                    "https://outside.example/albums/abc.html",
                ),
            )
        }.isFailure)
        assertTrue(transport.requests.isEmpty())

        val work = source.search("作品").single()
        val chapter = source.chapters(work).single()
        val page = source.pages(chapter).first()
        assertTrue(runCatching {
            source.loadPageContent(page.copy(url = "https://outside.example/fake.jpg"))
        }.isFailure)
        assertTrue(transport.requests.none { it.startsWith("IMAGE ") })
    }
}
