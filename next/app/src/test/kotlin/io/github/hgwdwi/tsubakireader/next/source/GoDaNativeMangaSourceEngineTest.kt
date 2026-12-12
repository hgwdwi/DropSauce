package io.github.hgwdwi.tsubakireader.next.source

import java.util.Base64
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import okhttp3.HttpUrl.Companion.toHttpUrl

class GoDaNativeMangaSourceEngineTest {

    @Test
    fun nativeGoDaSourceCompletesSearchDetailChapterDecoderAndImagePipeline() = runBlocking {
        val sourceRecord = GoDaNativeSourcePreset.record()
        val source = SourceDescriptor(
            id = sourceRecord.id,
            name = sourceRecord.name,
            baseUrl = sourceRecord.sourceUrl,
            rawConfiguration = sourceRecord.rawJson,
            enabled = false
        )
        assertTrue(GoDaNativeMangaSourceEngine.supports(source))
        assertEquals("MANGA_NATIVE_JSON", sourceRecord.classification)
        assertEquals("GODA_NATIVE_V1", sourceRecord.ruleCompatibility)
        assertEquals(false, sourceRecord.enabled)
        val restored = MangaSourcePackImporter.parse(
            MangaSourcePackExporter.encode(listOf(sourceRecord))
        ).first.single()
        assertEquals("GODA_NATIVE_V1", restored.ruleCompatibility)
        assertTrue(GoDaNativeMangaSourceEngine.supports(
            SourceDescriptor(restored.id, restored.name, restored.sourceUrl, restored.rawJson, false)
        ))

        val keyword = "脑洞学生会"
        val searchUrl = source.baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("s")
            .addPathSegment(keyword)
            .addQueryParameter("page", "1")
            .build()
            .toString()
        val detailUrl = "https://baozimh.org/manga/brain-student-council"
        val chapterApi = "https://api-get-v3.mgsearcher.com/api/manga/get?mid=12345&mode=all"
        val pagesApi = "https://api-get-v3.mgsearcher.com/api/v2/chapter/getinfo?m=12345&c=179"
        val imageJson = """[
            {"url":"/brain-179-1.jpg","order":0},
            {"url":"/brain-179-2.jpg","order":1},
            {"url":"/brain-179-3.jpg","order":2}
        ]""".trimIndent()
        val obfuscated = encodeChapterImages(imageJson)
        val listHtml = """
            <div class="container"><div class="cardlist">
              <div class="pb-2"><a href="/manga/brain-student-council">
                <img src="https://cover.example.test/proxy?url=https%3A%2F%2Fcover.example.test%2Fbrain.jpg">
                <h3>脑洞学生会</h3>
              </a></div>
            </div></div>
            <a aria-label="下一頁"><button>下一頁</button></a>
        """.trimIndent()
        val detailHtml = """
            <main>
              <div class="detail">
                <div class="metadata"><h1>脑洞学生会<span>连载中</span></h1></div>
                <p><span>作者</span><a>测试作者</a></p>
                <p><span>分类</span><a>校园</a></p>
                <p><a>#日常</a><a>#喜剧</a></p>
                <p>一部测试漫画简介。</p>
              </div>
              <img class="object-cover" src="https://cover.example.test/brain-detail.jpg">
              <div id="mangachapters" data-mid="12345"></div>
            </main>
        """.trimIndent()
        val chapterJson = """
            {"data":{"id":12345,"slug":"brain-student-council","chapters":[
              {"id":179,"attributes":{"title":"第179话","slug":"chapter-179","updatedAt":"2026-12-01T00:00:00Z"}},
              {"id":178,"attributes":{"title":"第178话","slug":"chapter-178","updatedAt":"2026-11-24T00:00:00Z"}}
            ]}}
        """.trimIndent()
        val pageJson = """{"data":{"info":{"images":{"images":"$obfuscated"}}}}"""
        val images = mapOf(
            "https://c-nd2-1.6wm.top/brain-179-1.jpg" to byteArrayOf(1, 2, 3),
            "https://c-nd2-1.6wm.top/brain-179-2.jpg" to byteArrayOf(4, 5, 6),
            "https://c-nd2-1.6wm.top/brain-179-3.jpg" to byteArrayOf(7, 8, 9)
        )
        val transport = FakeGoDaTransport(
            mapOf(
                searchUrl to listHtml,
                detailUrl to detailHtml,
                chapterApi to chapterJson,
                pagesApi to pageJson
            ),
            images
        )
        val engine = GoDaNativeMangaSourceEngine(transport)

        val report = MangaAcceptance { 720 to 960 }.run(
            engine = engine,
            source = source,
            revision = sourceRecord.sourcePackHash,
            keyword = keyword,
            title = "脑洞学生会",
            chapterTitle = "第179话"
        )

        assertTrue("GoDa acceptance failed at " + report.failedStage + ": " + report.failureCode, report.passed)
        assertEquals(1, report.searchCount)
        assertEquals(2, report.chapterCount)
        assertEquals(3, report.pages.size)
        assertEquals(listOf(0, 1, 2), report.pages.map { it.index })
        assertEquals(3, report.pages.map { it.sha256 }.distinct().size)
        assertTrue(transport.requestedUrls.contains(searchUrl))
        assertTrue(transport.requestedUrls.contains(chapterApi))
        assertTrue(transport.requestedUrls.contains(pagesApi))
        assertTrue(transport.requestedUrls.containsAll(images.keys))
        assertEquals("https://baozimh.org/", transport.requestHeaders[images.keys.first()]?.get("Referer"))
    }

    @Test
    fun decoderReversesOfficialCustomAlphabetMarkersAndAlternatingBlocks() {
        val original = """[{"url":"/page-1.jpg","order":0},{"url":"/page-2.jpg","order":1}]"""
        assertEquals(original, GoDaChapterImageDecoder.decode(encodeChapterImages(original)))
    }

    @Test
    fun decoderRejectsUnknownPrefixesMarkersAndInvalidAlphabets() {
        assertTrue(runCatching { GoDaChapterImageDecoder.decode("not-a-goda-payload") }.isFailure)
        assertTrue(runCatching { GoDaChapterImageDecoder.decode("J7rbrokenW4snQ") }.isFailure)
    }

    @Test
    fun engineRejectsNonHttpsSourceBeforeNetworkAccess() = runBlocking {
        val record = GoDaNativeSourcePreset.record()
        val unsafeJson = record.rawJson.replace("https://baozimh.org", "http://baozimh.org")
        val source = SourceDescriptor(
            record.id, record.name, "http://baozimh.org", unsafeJson, false
        )
        val transport = FakeGoDaTransport(emptyMap(), emptyMap())
        val error = runCatching {
            GoDaNativeMangaSourceEngine(transport).searchPage(source, MangaSearchRequest("脑洞学生会"))
        }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
        assertTrue(transport.requestedUrls.isEmpty())
    }

    private class FakeGoDaTransport(
        private val textResponses: Map<String, String>,
        private val imageResponses: Map<String, ByteArray>
    ) : GoDaTransport {
        val requestedUrls = mutableListOf<String>()
        val requestHeaders = linkedMapOf<String, Map<String, String>>()

        override suspend fun get(
            url: String,
            headers: Map<String, String>,
            maxBytes: Int
        ): ByteArray {
            requestedUrls += url
            requestHeaders[url] = headers
            val bytes = imageResponses[url] ?: textResponses[url]?.encodeToByteArray()
                ?: error("Unexpected GoDa request: " + url)
            require(bytes.size <= maxBytes)
            return bytes
        }
    }

    private fun encodeChapterImages(json: String): String {
        val standard = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(json.toByteArray(Charsets.UTF_8))
        val standardAlphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val customAlphabet = "_-9876543210abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        val custom = standard.map { character ->
            customAlphabet[standardAlphabet.indexOf(character)]
        }.joinToString("")
        val zigzag = buildString(custom.length) {
            var offset = 0
            var block = 0
            while (offset < custom.length) {
                val end = minOf(offset + 7, custom.length)
                val chunk = custom.substring(offset, end)
                append(if (block % 2 == 1) chunk.reversed() else chunk)
                offset = end
                block++
            }
        }
        val length = zigzag.length
        val partThreeLength = length / 3
        val partOneLength = (length - partThreeLength) / 2
        val partThree = zigzag.substring(0, partThreeLength)
        val partOne = zigzag.substring(partThreeLength, partThreeLength + partOneLength)
        val partTwo = zigzag.substring(partThreeLength + partOneLength)
        return "J7r" + partOne + "kD" + partTwo + "W4s" + partThree + "nQ"
    }
}
