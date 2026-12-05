package org.koitharu.kotatsu.comic.source.adapter.dumanwu

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.comic.source.ComicWork

class DumanwuAdapterTest {
    private val base = DumanwuSource.defaultBase

    private class FakeTransport(private val pageCount: Int = 2) : DumanwuTransport {
        val requests = mutableListOf<String>()
        val forms = mutableListOf<Pair<String, Map<String, String>>>()
        val imageReferers = mutableListOf<okhttp3.HttpUrl?>()

        override suspend fun htmlGet(url: okhttp3.HttpUrl): String {
            requests += "GET $url"
            return when (url.encodedPath) {
                "/OMssxtS/" -> """
                    <meta property="og:url" content="https://www.dumanwu1.com/OMssxtS/">
                    <div class="himg"><img title="作品甲" data-src="/cover.jpg"></div>
                    <span>作者：作者甲</span>
                    <div class="chapterlistload"><ul>
                      <a href="/OMssxtS/12.html"><li>第十二话</li></a>
                    </ul></div>
                    <div class="chaplist-more"><button>更多章节</button></div>
                """.trimIndent()
                "/OMssxtS/12.html", "/OMssxtS/10.html" -> buildString {
                    append("""<div class="main_img">""")
                    repeat(pageCount) { index ->
                        val number = (index + 1).toString().padStart(3, '0')
                        append("""<img src="/images/$number.jpg">""")
                    }
                    append("</div>")
                }
                else -> error("Unexpected GET URL: $url")
            }
        }

        override suspend fun htmlPostForm(url: okhttp3.HttpUrl, fields: Map<String, String>): String {
            requests += "POST_HTML $url"
            forms.add(url.toString() to fields)
            return """
                <div class="item-data"><div class="itemnar">
                  <a href="/OMssxtS/"><img alt="作品甲" data-src="/cover.jpg"></a>
                </div></div>
            """.trimIndent()
        }

        override suspend fun jsonPostForm(url: okhttp3.HttpUrl, fields: Map<String, String>, referer: okhttp3.HttpUrl?): String {
            requests += "POST_JSON $url"
            forms.add(url.toString() to fields)
            assertEquals("https://www.dumanwu1.com/OMssxtS/", referer?.toString())
            return """{"code":"200","data":[{"chapterid":"10","chaptername":"第十话"}]}"""
        }

        override suspend fun image(url: okhttp3.HttpUrl, referer: okhttp3.HttpUrl?): Response {
            requests += "IMAGE $url"
            imageReferers += referer
            return Response.Builder()
                .request(Request.Builder().url(url).get().build())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("fixture-image".toResponseBody("image/png".toMediaType()))
                .build()
        }
    }

    private fun adapter(
        enabled: Boolean = true,
        allowed: () -> Boolean = { true },
        transport: FakeTransport = FakeTransport(),
    ): Pair<DumanwuAdapter, FakeTransport> {
        val source = DumanwuAdapter(
            base = base,
            enabled = enabled,
            ensureSourceEnabled = {},
            allowed = allowed,
            transport = transport,
        )
        return source to transport
    }

    @Test fun searchDirectoryMoreChaptersAndReaderTransportUseSharedEngine() = runBlocking {
        val (source, transport) = adapter()
        val engine = ComicSourceEngine(listOf(source))
        val work = engine.search("测试作品", listOf(DUMANWU_SOURCE_ID)).single().works.single()
        assertEquals("作品甲", work.title)
        assertEquals("https://www.dumanwu1.com/s", transport.forms.first().first)
        assertEquals(mapOf("k" to "测试作品"), transport.forms.first().second)

        val chapters = engine.chapters(work)
        assertEquals(listOf("第十二话", "第十话"), chapters.map { it.title })
        assertEquals("https://www.dumanwu1.com/morechapter", transport.forms.last().first)
        assertEquals(mapOf("id" to "OMssxtS"), transport.forms.last().second)

        val pages = engine.pages(chapters.first())
        assertEquals(listOf(
            "https://www.dumanwu1.com/images/001.jpg",
            "https://www.dumanwu1.com/images/002.jpg",
        ), pages.map { it.url })

        val content = requireNotNull(engine.loadPageContent(pages.first()))
        requireNotNull(content.response).use { response ->
            assertEquals(pages.first().url, content.url)
            assertEquals("fixture-image", response.body.string())
        }
        assertTrue(transport.requests.any { it.startsWith("IMAGE ") })
        assertEquals(
            "https://www.dumanwu1.com/OMssxtS/12.html",
            transport.imageReferers.single()?.toString(),
        )
    }

    @Test fun disabledOrRevokedSourceDoesNotIssueRequests() = runBlocking {
        val (disabled, disabledTransport) = adapter(enabled = false)
        assertTrue(runCatching { disabled.search("作品") }.isFailure)
        assertTrue(disabledTransport.requests.isEmpty())

        var allowed = true
        val (source, transport) = adapter(allowed = { allowed })
        allowed = false
        assertTrue(runCatching { source.search("作品") }.isFailure)
        assertTrue(transport.requests.isEmpty())
    }

    @Test fun rejectsForgedWorkAndImageReferences() = runBlocking {
        val (source, transport) = adapter()
        assertTrue(runCatching {
            source.chapters(ComicWork(
                DUMANWU_SOURCE_ID,
                "伪造作品",
                "https://outside.example/OMssxtS/",
            ))
        }.isFailure)
        assertTrue(transport.requests.isEmpty())

        val work = source.search("作品").single()
        val pages = source.pages(source.chapters(work).first())
        assertTrue(runCatching {
            source.loadPageContent(pages.first().copy(url = "https://outside.example/fake.jpg"))
        }.isFailure)
        assertTrue(transport.requests.none { it.startsWith("IMAGE ") })
    }

    @Test fun rejectsChapterPageListsAboveBoundedReferenceLimit() = runBlocking {
        val (source, transport) = adapter(transport = FakeTransport(pageCount = 513))
        val work = source.search("作品").single()
        val chapter = source.chapters(work).first()
        assertTrue(runCatching { source.pages(chapter) }.isFailure)
        assertTrue(transport.requests.none { it.startsWith("IMAGE ") })
    }

    @Test fun descriptorIsUnverifiedAndDoesNotAdvertiseSearchPagination() {
        val (source) = adapter()
        assertEquals("读漫屋", source.descriptor.name)
        assertEquals("UNVERIFIED", source.descriptor.trust.name)
        assertTrue(!source.descriptor.capabilities.contains(
            org.koitharu.kotatsu.comic.source.ComicSourceCapability.PAGINATION,
        ))
    }
}
