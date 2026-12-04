package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.legado.LegadoUrl
import java.nio.file.Files

class ZaiMangaAdapterTest {
    private val sourceId = "legado:zaimanhua"
    private val base = LegadoUrl.parse("https://manhua.zaimanhua.com/")
    private class FakeTransport : ZaiMangaTransport {
    private val detailRaw = """
        {"data":{
          "comicInfo":{"id":101,"title":"作品甲","authorName":"作者甲","cover":"/cover.jpg"},
          "chapterList":[
            {"title":"第一卷","data":[
              {"chapter_title":"第一话","chapter_id":11},
              {"chapter_title":"第二话","chapter_id":12}
            ]},
            {"title":"第二卷","data":[
              {"chapter_title":"第三话","chapter_id":21},
              {"chapter_title":"第四话","chapter_id":22}
            ]}
          ]
        }}
    """.trimIndent()

        val htmlUrls = mutableListOf<String>()
        val jsonUrls = mutableListOf<String>()
        val imageUrls = mutableListOf<String>()
        var cleared = 0

        override suspend fun html(url: okhttp3.HttpUrl): String {
            htmlUrls += url.toString()
            return """
                <ul class="update_con">
                  <li><div class="title"><a href="/sample-info.abc_123.html">作品甲</a></div>
                      <div class="auth">作者甲</div><img src="/cover.jpg"></li>
                </ul>
            """.trimIndent()
        }

        override suspend fun json(url: okhttp3.HttpUrl): String {
            jsonUrls += url.toString()
            return when (url.encodedPath) {
                "/api/v1/comic1/comic/detail" -> detailRaw
                "/api/v1/comic1/chapter/detail" ->
                    """{"data":{"page_url":"[\"/img/001.jpg\",\"/img/002.jpg\"]"}}"""
                else -> error("Unexpected API path")
            }
        }

        override suspend fun image(url: okhttp3.HttpUrl): Response {
            imageUrls += url.toString()
            return Response.Builder()
                .request(Request.Builder().url(url).get().build())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("fixture-image".toResponseBody("image/png".toMediaType()))
                .build()
        }

        override fun clearCookies() { cleared++ }
    }

    private fun adapter(
        enabled: Boolean = true,
        allowed: () -> Boolean = { true },
        transport: FakeTransport = FakeTransport(),
    ): Pair<ZaiMangaAdapter, FakeTransport> {
        val directory = Files.createTempDirectory("zaimanhua-adapter").toFile().apply { deleteOnExit() }
        val source = ZaiMangaAdapter(
            sourceId = sourceId,
            cookieDirectory = directory,
            enabled = enabled,
            ensureSourceEnabled = {},
            allowed = allowed,
            transport = transport,
        )
        return source to transport
    }

    @Test fun searchDirectoryAndPagesFlowThroughSharedComicEngine() = runBlocking {
        val (source, transport) = adapter()
        val engine = ComicSourceEngine(listOf(source))
        val section = engine.search("测试作品", listOf(sourceId)).single()
        val work = section.works.single()
        assertEquals("作品甲", work.title)
        assertEquals("https://manhua.zaimanhua.com/dynamic/%E6%B5%8B%E8%AF%95%E4%BD%9C%E5%93%81", transport.htmlUrls.single())

        val chapters = engine.chapters(work)
        assertEquals(
            listOf("第二卷 · 第四话", "第二卷 · 第三话", "第一卷 · 第二话", "第一卷 · 第一话"),
            chapters.map { it.title },
        )
        val pages = engine.pages(chapters.first())
        assertEquals(listOf(
            "https://manhua.zaimanhua.com/img/001.jpg",
            "https://manhua.zaimanhua.com/img/002.jpg",
        ), pages.map { it.url })

        val content = requireNotNull(engine.loadPageContent(pages.first()))
        requireNotNull(content.response).use { response ->
            assertEquals(pages.first().url, content.url)
            assertEquals("fixture-image", response.body.string())
        }
        assertEquals(1, transport.imageUrls.size)
        assertEquals("101", LegadoUrl.parse(transport.jsonUrls.last()).queryParameter("comic_id"))
        source.clearCookies()
        assertEquals(1, transport.cleared)
    }

    @Test fun disabledAndRevokedSourcesDoNotIssueRequests() = runBlocking {
        val (disabled, disabledTransport) = adapter(enabled = false)
        assertTrue(runCatching { disabled.search("作品") }.isFailure)
        assertTrue(disabledTransport.htmlUrls.isEmpty())

        var allowed = true
        val (source, transport) = adapter(allowed = { allowed })
        allowed = false
        assertTrue(runCatching { source.search("作品") }.isFailure)
        assertTrue(transport.htmlUrls.isEmpty())
    }

    @Test fun rejectsForgedWorkChapterAndPageReferences() = runBlocking {
        val (source, transport) = adapter()
        assertTrue(runCatching {
            source.chapters(ComicWork(sourceId, "伪造作品", "https://outside.example/sample-info.abc.html"))
        }.isFailure)
        assertTrue(transport.jsonUrls.isEmpty())

        val work = source.search("作品").single()
        val chapter = source.chapters(work).first()
        val pages = source.pages(chapter)
        assertTrue(runCatching { source.loadPageContent(pages.first().copy(url = "https://outside.example/fake.png")) }.isFailure)
        assertTrue(transport.imageUrls.isEmpty())
    }

    @Test fun rejectsChapterUrlWithDuplicateOrModifiedQueryParameters() = runBlocking {
        val (source, transport) = adapter()
        val work = source.search("作品").single()
        val chapter = source.chapters(work).first()
        val forged = chapter.copy(url = chapter.url + "&comic_id=999")
        assertTrue(runCatching { source.pages(forged) }.isFailure)
        assertTrue(transport.jsonUrls.none { it.contains("chapter/detail") })
    }

    @Test fun descriptorIsExplicitlyUnverifiedAndDoesNotAdvertisePagination() {
        val (source) = adapter()
        assertEquals("再漫画", source.descriptor.name)
        assertEquals("UNVERIFIED", source.descriptor.trust.name)
        assertFalse(source.descriptor.capabilities.contains(org.koitharu.kotatsu.comic.source.ComicSourceCapability.PAGINATION))
    }
}
