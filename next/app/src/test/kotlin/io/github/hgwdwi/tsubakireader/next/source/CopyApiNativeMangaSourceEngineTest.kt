package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CopyApiNativeMangaSourceEngineTest {

    @Test
    fun builtInCopyAndRelaPresetsAreNativeDisabledAndRoundTripThroughMangaPack() {
        val records = NativeCopyApiMangaSourcePresets.records()
        assertEquals(2, records.size)
        assertEquals(listOf("拷贝漫画（原生）", "热辣漫画（原生）"), records.map { it.name })
        assertTrue(records.all { !it.enabled && !it.originalEnabled })
        assertEquals(listOf("COPY_API_NATIVE_V1", "RELA_API_NATIVE_V1"), records.map { it.ruleCompatibility })
        assertTrue(records.all { it.classification == "MANGA_NATIVE_JSON" })
        assertTrue(records.all {
            CopyApiNativeMangaSourceEngine.supports(
                SourceDescriptor(it.id, it.name, it.sourceUrl, it.rawJson, false)
            )
        })

        val restored = MangaSourcePackImporter.parse(MangaSourcePackExporter.encode(records)).first
        assertEquals(2, restored.size)
        assertEquals(records.map { it.rawJson }, restored.map { it.rawJson })
        assertEquals(listOf("COPY_API_NATIVE_V1", "RELA_API_NATIVE_V1"), restored.map { it.ruleCompatibility })
    }

    @Test
    fun copyMangaReversesChapterOrderAcrossMultipleApiPages() = runBlocking {
        val record = NativeCopyApiMangaSourcePresets.records().first()
        val source = descriptor(record)
        val detailUrl = "https://www.mangacopy.com/comic/test-comic"
        val comicApi = apiUrl(
            "https://api.copy4000.com/api/v3",
            "comic2/test-comic",
            listOf("platform" to "1")
        )
        val page0Url = apiUrl(
            "https://api.copy4000.com/api/v3",
            "comic/test-comic/group/default/chapters",
            listOf("limit" to "500", "offset" to "0")
        )
        val page1Url = apiUrl(
            "https://api.copy4000.com/api/v3",
            "comic/test-comic/group/default/chapters",
            listOf("limit" to "500", "offset" to "500")
        )
        val comic = """
            {
              "name":"分页顺序测试",
              "path_word":"test-comic",
              "cover":"https://img.example.test/test-comic.jpg",
              "author":[],
              "theme":[],
              "females":[],
              "males":[],
              "brief":"分页章节顺序测试",
              "status":{"value":0,"display":"连载中"},
              "region":{"value":1,"display":"日本"},
              "restrict":{"value":0,"display":"一般向"}
            }
        """.trimIndent()
        val details = """{"comic":$comic,"groups":{"default":{"path_word":"default","name":"默认"}}}"""
        val page0List = (501 downTo 2).joinToString(prefix = "[", postfix = "]") { number ->
            """{"uuid":"chapter-$number","name":"第" + number + "话","comic_path_word":"test-comic"}"""
        }
        val page1List = """[{"uuid":"chapter-1","name":"第1话","comic_path_word":"test-comic"}]"""
        val transport = FakeTransport(
            textResponses = mapOf(
                comicApi to envelope(details),
                page0Url to envelope("""{"list":$page0List,"total":501,"offset":0}"""),
                page1Url to envelope("""{"list":$page1List,"total":501,"offset":500}""")
            ),
            byteResponses = emptyMap()
        )
        val engine = CopyApiNativeMangaSourceEngine(transport)
        val detail = engine.loadDetail(source, detailUrl)
        val chapters = engine.loadChapters(source, detail)

        assertEquals(501, chapters.size)
        assertEquals("第1话", chapters.first().title)
        assertEquals("第501话", chapters.last().title)
        assertEquals((0..500).toList(), chapters.map { it.order })
        assertTrue(transport.requestedUrls.contains(page0Url))
        assertTrue(transport.requestedUrls.contains(page1Url))
    }

    @Test
    fun copyMangaCompletesSearchDetailGroupedChaptersDecryptionAndThreeImageAcceptance() = runBlocking {
        val record = NativeCopyApiMangaSourcePresets.records().first()
        val source = descriptor(record)
        val keyword = "测试漫画"
        val searchUrl = apiUrl(
            "https://api.copy4000.com/api/v3",
            "search/comic",
            listOf("platform" to "1", "q" to keyword, "q_type" to "", "limit" to "30", "offset" to "0")
        )
        val detailUrl = "https://www.mangacopy.com/comic/test-comic"
        val comicApi = apiUrl(
            "https://api.copy4000.com/api/v3",
            "comic2/test-comic",
            listOf("platform" to "1")
        )
        val chapterApi = apiUrl(
            "https://api.copy4000.com/api/v3",
            "comic/test-comic/group/default/chapters",
            listOf("limit" to "500", "offset" to "0")
        )
        val chapterPage = "https://www.mangacopy.com/comic/test-comic/chapter/chapter-1"
        val imageUrls = listOf(
            "https://img.example.test/copy-1.jpg",
            "https://img.example.test/copy-2.jpg",
            "https://img.example.test/copy-3.jpg"
        )
        val imageJson = imageUrls.joinToString(prefix = "[", postfix = "]") { """{"url":"$it"}""" }
        val key = "0123456789abcdef"
        val iv = "abcdefghijklmnop"
        val encryptedContent = encryptAesCbc(key, iv, imageJson)
        val contentKey = iv + encryptedContent.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val desktopHtml = """
            <html><body><script>
              var cct = '$key';
              var contentKey = '$contentKey';
            </script></body></html>
        """.trimIndent()

        val comic = """
            {
              "name":"测试漫画",
              "path_word":"test-comic",
              "cover":"https://img.example.test/test-comic.328x422.jpg",
              "alias":"测试别名, Test Comic",
              "author":[{"name":"测试作者"}],
              "theme":[{"name":"校园"}],
              "females":[],
              "males":[],
              "brief":"测试简介",
              "status":{"value":0,"display":"连载中"},
              "region":{"value":1,"display":"日本"},
              "restrict":{"value":0,"display":"一般向"}
            }
        """.trimIndent()
        val details = """{"comic":$comic,"groups":{"default":{"path_word":"default","name":"默认"}}}"""
        val chapterList = """
            {"list":[
              {"uuid":"chapter-1","name":"第1话","comic_path_word":"test-comic","datetime_created":"2026-12-01T00:00:00Z"}
            ],"total":1}
        """.trimIndent()
        val transport = FakeTransport(
            textResponses = mapOf(
                searchUrl to envelope("""{"list":[$comic],"total":1,"offset":0}"""),
                comicApi to envelope(details),
                chapterApi to envelope(chapterList),
                chapterPage to desktopHtml
            ),
            byteResponses = imageUrls.mapIndexed { index, url -> url to byteArrayOf((index + 1).toByte(), 2, 3, 4) }.toMap()
        )
        val engine = CopyApiNativeMangaSourceEngine(transport)
        val report = MangaAcceptance { 720 to 960 }.run(
            engine = engine,
            source = source,
            revision = record.sourcePackHash,
            keyword = keyword,
            title = "测试漫画",
            chapterTitle = "第1话"
        )

        assertTrue("Copy Manga acceptance failed at " + report.failedStage + ": " + report.failureCode, report.passed)
        assertEquals(1, report.searchCount)
        assertEquals(1, report.chapterCount)
        assertEquals(3, report.pages.size)
        assertEquals(3, report.pages.map { it.sha256 }.distinct().size)
        assertTrue(transport.requestedUrls.contains(searchUrl))
        assertTrue(transport.requestedUrls.contains(comicApi))
        assertTrue(transport.requestedUrls.contains(chapterApi))
        assertTrue(transport.requestedUrls.contains(chapterPage))
        assertTrue(transport.requestedUrls.containsAll(imageUrls))
        assertEquals("1", transport.requestHeaders[searchUrl]?.get("platform"))
        assertEquals("2026.10.16", transport.requestHeaders[searchUrl]?.get("version"))
        assertEquals(chapterPage, transport.requestHeaders[imageUrls.first()]?.get("Referer"))
    }

    @Test
    fun relaMangaCompletesSearchDetailChaptersAndThreeImageAcceptance() = runBlocking {
        val record = NativeCopyApiMangaSourcePresets.records().last()
        val source = descriptor(record)
        val keyword = "测试热辣漫画"
        val searchUrl = apiUrl(
            "https://api.manga2026.xyz/api/v3",
            "search/comic",
            listOf("platform" to "1", "q" to keyword, "q_type" to "", "limit" to "30", "offset" to "0")
        )
        val comicApi = apiUrl(
            "https://api.manga2026.xyz/api/v3",
            "comic2/test-rela",
            listOf("platform" to "1")
        )
        val chapterApi = apiUrl(
            "https://api.manga2026.xyz/api/v3",
            "comic/test-rela/group/default/chapters",
            listOf("limit" to "500", "offset" to "0")
        )
        val pageApi = apiUrl(
            "https://api.manga2026.xyz/api/v3",
            "comic/test-rela/chapter/rela-chapter-1",
            listOf("platform" to "1")
        )
        val imageUrls = listOf(
            "https://img.example.test/rela-1.jpg",
            "https://img.example.test/rela-2.jpg",
            "https://img.example.test/rela-3.jpg"
        )
        val comic = """
            {
              "name":"测试热辣漫画",
              "path_word":"test-rela",
              "cover":"https://img.example.test/rela-cover.jpg",
              "alias":"Rela Test",
              "author":[{"name":"热辣作者"}],
              "theme":[{"name":"冒险"}],
              "females":[],
              "males":[],
              "brief":"热辣测试简介",
              "status":{"value":1,"display":"完结"},
              "region":{"value":1,"display":"日本"},
              "restrict":{"value":0,"display":"一般向"}
            }
        """.trimIndent()
        val details = """{"comic":$comic,"groups":{"default":{"path_word":"default","name":"默认"}}}"""
        val chapterList = """
            {"list":[
              {"uuid":"rela-chapter-1","name":"第1话","comic_path_word":"test-rela","datetime_created":"2026-12-02T00:00:00Z"}
            ],"total":1}
        """.trimIndent()
        val imageJson = imageUrls.joinToString(prefix = "[", postfix = "]") { """{"url":"$it"}""" }
        val pageResult = """{"is_lock":false,"chapter":{"contents":$imageJson}}"""
        val transport = FakeTransport(
            textResponses = mapOf(
                searchUrl to envelope("""{"list":[$comic],"total":1,"offset":0}"""),
                comicApi to envelope(details),
                chapterApi to envelope(chapterList),
                pageApi to envelope(pageResult)
            ),
            byteResponses = imageUrls.mapIndexed { index, url -> url to byteArrayOf((index + 5).toByte(), 6, 7, 8) }.toMap()
        )
        val engine = CopyApiNativeMangaSourceEngine(transport)
        val report = MangaAcceptance { 720 to 960 }.run(
            engine = engine,
            source = source,
            revision = record.sourcePackHash,
            keyword = keyword,
            title = "测试热辣漫画",
            chapterTitle = "第1话"
        )

        assertTrue("ReLa Manga acceptance failed at " + report.failedStage + ": " + report.failureCode, report.passed)
        assertEquals(3, report.pages.size)
        assertEquals(3, report.pages.map { it.sha256 }.distinct().size)
        assertTrue(transport.requestedUrls.contains(searchUrl))
        assertTrue(transport.requestedUrls.contains(comicApi))
        assertTrue(transport.requestedUrls.contains(chapterApi))
        assertTrue(transport.requestedUrls.contains(pageApi))
        assertTrue(transport.requestedUrls.containsAll(imageUrls))
        assertEquals("1", transport.requestHeaders[pageApi]?.get("platform"))
        assertEquals(
            "https://m.2024manga.com/v2h5/comicContent/test-rela/rela-chapter-1",
            transport.requestHeaders[imageUrls.first()]?.get("Referer")
        )
    }

    @Test
    fun relaMangaLockedChapterReturnsNoPagesAndNeverAttemptsAContentBypass() = runBlocking {
        val record = NativeCopyApiMangaSourcePresets.records().last()
        val source = descriptor(record)
        val pageApi = apiUrl(
            "https://api.manga2026.xyz/api/v3",
            "comic/test-rela/chapter/locked-chapter",
            listOf("platform" to "1")
        )
        val transport = FakeTransport(
            textResponses = mapOf(
                pageApi to envelope("""{"is_lock":true,"chapter":{"contents":[{"url":"https://img.example.test/locked.jpg"}]}}""")
            ),
            byteResponses = emptyMap()
        )
        val pages = CopyApiNativeMangaSourceEngine(transport).loadPages(
            source,
            MangaChapter(
                title = "付费章节",
                url = "https://m.2024manga.com/v2h5/comicContent/test-rela/locked-chapter",
                order = 0
            )
        )
        assertTrue(pages.isEmpty())
        assertEquals(listOf(pageApi), transport.requestedUrls)
    }

    @Test
    fun engineRejectsHttpAndUntrustedSourceHostsBeforeNetworkAccess() = runBlocking {
        val record = NativeCopyApiMangaSourcePresets.records().first()
        val transport = FakeTransport(emptyMap(), emptyMap())
        val engine = CopyApiNativeMangaSourceEngine(transport)
        val httpConfig = record.rawJson.replace("https://www.mangacopy.com", "http://www.mangacopy.com")
        val wrongHost = record.rawJson.replace("https://www.mangacopy.com", "https://evil.example")
        listOf(httpConfig, wrongHost).forEach { raw ->
            val source = SourceDescriptor(record.id, record.name, record.sourceUrl, raw, false)
            assertTrue(runCatching {
                engine.searchPage(source, MangaSearchRequest("测试"))
            }.isFailure)
        }
        assertTrue(transport.requestedUrls.isEmpty())
    }

    private fun descriptor(record: SourceRecordEntity) =
        SourceDescriptor(record.id, record.name, record.sourceUrl, record.rawJson, false)

    private fun apiUrl(base: String, path: String, query: List<Pair<String, String>>) =
        base.toHttpUrl().newBuilder()
            .addPathSegments(path)
            .apply { query.forEach { (name, value) -> addQueryParameter(name, value) } }
            .build()
            .toString()

    private fun envelope(results: String) =
        """{"code":200,"message":"ok","results":$results}"""

    private fun encryptAesCbc(key: String, iv: String, plaintext: String): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8))
        )
        return cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
    }

    private class FakeTransport(
        private val textResponses: Map<String, String>,
        private val byteResponses: Map<String, ByteArray>
    ) : NativeMangaApiTransport {
        val requestedUrls = mutableListOf<String>()
        val requestHeaders = linkedMapOf<String, Map<String, String>>()

        override suspend fun get(
            url: String,
            headers: Map<String, String>,
            maxBytes: Int
        ): ByteArray {
            requestedUrls += url
            requestHeaders[url] = headers
            val bytes = byteResponses[url] ?: textResponses[url]?.encodeToByteArray()
                ?: error("Unexpected native manga request: " + url)
            require(bytes.size <= maxBytes)
            return bytes
        }
    }
}
