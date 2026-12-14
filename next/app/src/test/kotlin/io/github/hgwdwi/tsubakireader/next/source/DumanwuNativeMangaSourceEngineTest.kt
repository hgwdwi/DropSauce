package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DumanwuNativeMangaSourceEngineTest {

    @Test
    fun connectivityCheckPropagatesCoroutineCancellation() = runBlocking {
        val record = DumanwuNativeSourcePreset.record()
        val transport = object : DumanwuTransport {
            override suspend fun request(
                url: String,
                method: DumanwuHttpMethod,
                fields: Map<String, String>,
                headers: Map<String, String>,
                maxBytes: Int,
                responseKind: DumanwuResponseKind
            ): ByteArray = throw CancellationException("test cancellation")
        }
        val engine = DumanwuNativeMangaSourceEngine(transport)

        val failure = runCatching { engine.test(descriptor(record)) }.exceptionOrNull()
        assertTrue("Cancellation must propagate to the caller", failure is CancellationException)
    }

    @Test
    fun allowlistAcceptsKnownHostsButRejectsUnrelatedDumanwuNumberedDomains() {
        assertTrue(DumanwuNativeSource.isAllowedHost("www.dumanwu.com"))
        assertTrue(DumanwuNativeSource.isAllowedHost("img2.dumanwu1.com"))
        assertFalse(DumanwuNativeSource.isAllowedHost("www.dumanwu2.com"))
        assertFalse(DumanwuNativeSource.isAllowedHost("img.dumanwu99.com"))
        assertFalse(DumanwuNativeSource.isAllowedHost("dumanwu.com.evil.example"))
    }

    @Test
    fun imageCdnIsAllowedForImagesButNeverAsASiteOrBaseHost() {
        val base = DumanwuNativeSource.defaultBase
        assertTrue(DumanwuNativeSource.isAllowedImageHost("p6.ecombdimg.com"))
        assertTrue(DumanwuNativeSource.isAllowedImageHost("img.zhuxiaobang.com"))
        assertTrue(DumanwuNativeSource.isAllowedImageHost("cdn.shimolife.com"))
        assertTrue(DumanwuNativeSource.isAllowedImageHost("ecombdimg.com"))
        assertFalse(DumanwuNativeSource.isAllowedImageHost("img.p6.ecombdimg.com"))
        assertFalse(DumanwuNativeSource.isAllowedHost("p6.ecombdimg.com"))
        assertEquals(
            "https://p6.ecombdimg.com/covers/a.jpeg",
            DumanwuNativeSource.parseImageUrl(
                "https://p6.ecombdimg.com/covers/a.jpeg", base
            ).toString()
        )
        assertEquals(
            "https://p6.ecombdimg.com/covers/legacy.jpeg",
            DumanwuNativeSource.parseImageUrl(
                "http://p6.ecombdimg.com/covers/legacy.jpeg", base
            ).toString()
        )
        assertEquals(
            "https://img.zhuxiaobang.com/pages/001.webp",
            DumanwuNativeSource.parseImageUrl(
                "http://img.zhuxiaobang.com/pages/001.webp", base
            ).toString()
        )
        assertEquals(
            "https://cdn.shimolife.com/pages/001.webp",
            DumanwuNativeSource.parseImageUrl(
                "http://cdn.shimolife.com/pages/001.webp", base
            ).toString()
        )
        assertTrue(runCatching {
            DumanwuNativeSource.parseBase("https://p6.ecombdimg.com/")
        }.isFailure)
        for (host in listOf(
            "ecombdimg.com.evil.example",
            "p6.ecombdimg.com.evil.example",
            "evil-ecombdimg.com",
            "ecombdimg.net",
            "p6.ecombdimg.net",
            "img.p6.ecombdimg.com",
            "zhuxiaobang.com.evil.example",
            "shimolife.net",
            "127.0.0.1"
        )) {
            assertFalse("Should reject image host " + host,
                DumanwuNativeSource.isAllowedImageHost(host))
        }
    }

    @Test
    fun readerContainerPackedImagePayloadIsUnpackedAndDecryptedWithoutExecutingJavaScript() {
        val base = DumanwuNativeSource.defaultBase
        val chapter = base.resolve("/OMssxtS/12.html")!!
        val urls = listOf(
            "https://p6.ecombdimg.com/images/001.webp",
            "https://p6.ecombdimg.com/images/002.webp",
            "https://p6.ecombdimg.com/images/003.webp"
        )
        val json = """["${urls[0]}","${urls[1]}","${urls[2]}"]"""
        val innerBase64 = java.util.Base64.getEncoder().encodeToString(json.encodeToByteArray())
        val key = "cawf151c".encodeToByteArray()
        val xored = innerBase64.encodeToByteArray().mapIndexed { index, byte ->
            (byte.toInt() xor key[index % key.size].toInt()).toByte()
        }.toByteArray()
        val encrypted = java.util.Base64.getEncoder().encodeToString(xored)
        val script = """eval(function(p,a,c,k,e,d){return p}('var __c0rst96="0";','$encrypted'.split('|'),0,{}))"""
        val html = """<div class="readerContainer" data-id="5"></div><script>$script</script>"""

        assertEquals(urls, DumanwuNativeSource.pageUrls(html, chapter, base))
    }

    @Test
    fun readerPageFallsBackToStaticImagesWhenPackedReaderVariantIsUnsupported() {
        val base = DumanwuNativeSource.defaultBase
        val chapter = base.resolve("/OMssxtS/IIXpKIIi.html")!!
        val html = """
            <div class="readerContainer" data-id="99"></div>
            <script>eval(function(p,a,c,k,e,d){return p}('unsupported packed payload'))</script>
            <div class="main_img">
              <img data-src="https://p6.ecombdimg.com/images/001.webp">
              <img data-original="https://p6.ecombdimg.com/images/002.webp">
              <img src="https://p6.ecombdimg.com/images/003.webp">
            </div>
        """.trimIndent()

        assertEquals(
            listOf(
                "https://p6.ecombdimg.com/images/001.webp",
                "https://p6.ecombdimg.com/images/002.webp",
                "https://p6.ecombdimg.com/images/003.webp"
            ),
            DumanwuNativeSource.pageUrls(html, chapter, base)
        )
    }

    @Test
    fun chapterDirectoryAcceptsIdBasedChapterlistloadContainer() {
        val base = DumanwuNativeSource.defaultBase
        val detail = base.resolve("/OMssxtS/")!!
        val html = """
            <meta property="og:url" content="https://dumanwu.com/OMssxtS/">
            <h1>斗罗大陆 II 绝世唐门</h1>
            <div id="chapterlistload">
              <ul>
                <li><a href="/OMssxtS/IIXpKIIi.html">520 再探死神</a></li>
                <li><a href="/OMssxtS/IIXpKIIj.html">519 前情回顾</a></li>
              </ul>
            </div>
        """.trimIndent()

        val directory = DumanwuNativeSource.chapterDirectory(html, detail, base)

        assertEquals("OMssxtS", directory.workId)
        assertEquals(
            listOf("520 再探死神", "519 前情回顾"),
            directory.chapters.map { it.first }
        )
        assertEquals(2, directory.chapters.size)
    }

    @Test
    fun workInfoUpgradesLegacyHttpCanonicalMetadataForAnAllowlistedHost() {
        val base = DumanwuNativeSource.defaultBase
        val detail = base.resolve("/OMssxtS/")!!
        val html = """
            <meta property="og:url" content="http://www.dumanwu1.com/OMssxtS/">
            <div class="himg"><img title="作品甲" data-src="/cover/a.jpg"></div>
            <h1>作品甲</h1>
        """.trimIndent()

        val info = DumanwuNativeSource.workInfo(html, detail, base)

        assertEquals("OMssxtS", info.id)
        assertEquals("作品甲", info.title)
    }

    @Test
    fun searchResultParserAcceptsKnownImageCdnForCoverOnly() {
        val base = DumanwuNativeSource.defaultBase
        val response = base.resolve("/s")!!
        val html = """
            <div class="item-data"><div class="itemnar">
              <a href="/OMssxtS/"><img alt="作品甲"
                data-src="https://p6.ecombdimg.com/covers/a.jpeg"></a>
              <span>第十二话</span>
            </div></div>
        """.trimIndent()
        val item = DumanwuNativeSource.searchItems(html, response, base).single()
        assertEquals("作品甲", item.title)
        assertEquals("https://p6.ecombdimg.com/covers/a.jpeg", item.coverUrl)
        assertEquals("https://dumanwu.com/OMssxtS/", item.url)
    }

    @Test
    fun searchResultParserAcceptsDirectItemnarTitleLinkWithoutImageOrItemDataWrapper() {
        val base = DumanwuNativeSource.defaultBase
        val response = base.resolve("/s")!!
        val html = """
            <div class="itemnar">
              <p><a href="/ABCD12/" title="作品乙">作品乙</a></p>
              <span>第十二话</span>
            </div>
            <div class="itemnar">
              <p><a href="/ignored/" title="开始阅读">开始阅读</a></p>
            </div>
        """.trimIndent()
        val items = DumanwuNativeSource.searchItems(html, response, base)
        assertEquals(1, items.size)
        assertEquals("作品乙", items.single().title)
        assertEquals("https://dumanwu.com/ABCD12/", items.single().url)
        assertEquals(null, items.single().coverUrl)
        assertEquals("第十二话", items.single().lastChapter)
    }

    @Test
    fun searchResultParserAcceptsCurrentJsonArrayResponse() {
        val base = DumanwuNativeSource.defaultBase
        val response = base.resolve("/s")!!
        val json = """{"code":"200","data":[{"id":"ABC123","name":"作品丙","imgurl":"https://p6.ecombdimg.com/covers/a.jpeg","remarks":"最新章节"}]}"""
        val item = DumanwuNativeSource.searchItems(json, response, base).single()
        assertEquals("作品丙", item.title)
        assertEquals("https://dumanwu.com/ABC123/", item.url)
        assertEquals("https://p6.ecombdimg.com/covers/a.jpeg", item.coverUrl)
        assertEquals("最新章节", item.lastChapter)
    }

    @Test
    fun searchResultParserAcceptsJsonEncodedDataString() {
        val base = DumanwuNativeSource.defaultBase
        val response = base.resolve("/s")!!
        val json = """{"code":"200","data":"[{\"id\":\"XYZ789\",\"name\":\"作品丁\",\"imgurl\":\"\",\"remarks\":\"更新\"}]"}"""
        val item = DumanwuNativeSource.searchItems(json, response, base).single()
        assertEquals("作品丁", item.title)
        assertEquals("https://dumanwu.com/XYZ789/", item.url)
        assertEquals(null, item.coverUrl)
        assertEquals("更新", item.lastChapter)
    }

    @Test
    fun migrationPreservesSourceIdAndInvalidatesOldAcceptanceWhenHostChanges() {
        val preset = DumanwuNativeSourcePreset.record()
        val legacy = preset.copy(
            id = "legacy-dumanwu-source-id",
            sourceKey = "legacy-dumanwu-source-key",
            sourceUrl = "https://www.dumanwu1.com",
            rawJson = preset.rawJson.replace("https://dumanwu.com", "https://www.dumanwu1.com"),
            sourcePackHash = "legacy-pack-hash",
            enabled = true,
            verificationState = "MANGA_ACCEPTANCE_PASSED",
            mangaAcceptanceJson = """{"passed":true}"""
        )

        val plan = DumanwuNativeSourceReconciler.plan(listOf(legacy), preset)
        assertEquals(null, plan.insert)
        val updated = requireNotNull(plan.update)
        assertEquals(legacy.id, updated.id)
        assertEquals(legacy.sourceIndex, updated.sourceIndex)
        assertEquals(legacy.importedAtEpochMs, updated.importedAtEpochMs)
        assertEquals(preset.sourceKey, updated.sourceKey)
        assertEquals(preset.sourceUrl, updated.sourceUrl)
        assertEquals(preset.rawJson, updated.rawJson)
        assertEquals(preset.sourcePackHash, updated.sourcePackHash)
        assertFalse(updated.enabled)
        assertEquals("IMPORTED_UNVERIFIED", updated.verificationState)
        assertEquals("", updated.mangaAcceptanceJson)
    }

    @Test
    fun migrationSeedsMissingSourceAndLeavesCurrentSourceUntouched() {
        val preset = DumanwuNativeSourcePreset.record()

        val seedPlan = DumanwuNativeSourceReconciler.plan(emptyList(), preset)
        assertEquals(preset, seedPlan.insert)
        assertEquals(null, seedPlan.update)

        val currentPlan = DumanwuNativeSourceReconciler.plan(listOf(preset), preset)
        assertEquals(null, currentPlan.insert)
        assertEquals(null, currentPlan.update)
    }

    @Test
    fun nativeSourceCompletesSearchDetailMoreChaptersPagesAndThreeImageAcceptance() = runBlocking {
        val record = DumanwuNativeSourcePreset.record()
        val source = descriptor(record)
        val transport = FakeTransport()
        val engine = DumanwuNativeMangaSourceEngine(transport)

        assertTrue(DumanwuNativeMangaSourceEngine.supports(source))
        assertEquals("DUMANWU_NATIVE_V1", record.ruleCompatibility)
        assertFalse(record.enabled)

        val report = MangaAcceptance { 720 to 960 }.run(
            engine = engine,
            source = source,
            revision = record.sourcePackHash,
            keyword = "测试作品",
            title = "作品甲",
            chapterTitle = "第十二话"
        )

        assertTrue(
            "读漫屋五级验收失败：" + report.failedStage + "/" + report.failureCode,
            report.passed
        )
        assertEquals(1, report.searchCount)
        assertEquals(2, report.chapterCount)
        assertEquals(3, report.pageCount)
        assertEquals(3, report.pages.map { it.sha256 }.distinct().size)

        val search = transport.calls.single {
            it.method == DumanwuHttpMethod.POST && it.url.endsWith("/s")
        }
        assertEquals(mapOf("k" to "测试作品"), search.fields)

        val more = transport.calls.single { it.url.endsWith("/morechapter") }
        assertEquals(mapOf("id" to "OMssxtS"), more.fields)
        assertEquals("https://dumanwu.com/OMssxtS/", more.headers["Referer"])

        val imageCalls = transport.calls.filter { it.kind == DumanwuResponseKind.IMAGE }
        assertEquals(3, imageCalls.size)
        assertTrue(imageCalls.all {
            it.headers["Referer"] == "https://dumanwu.com/OMssxtS/12.html"
        })
    }

    @Test
    fun presetIsDisabledAndHostPolicyRejectsLookalikesAndHttp() {
        val record = DumanwuNativeSourcePreset.record()
        assertFalse(record.enabled)
        assertEquals("MANGA_NATIVE_JSON", record.classification)
        assertEquals("DUMANWU_NATIVE_V1", record.ruleCompatibility)
        assertEquals("https://dumanwu.com", record.sourceUrl)
        assertEquals(
            "https://dumanwu.com/",
            DumanwuNativeSource.parseBase("https://www.dumanwu1.com").toString()
        )
        assertTrue(DumanwuNativeSource.isAllowedHost("img2.dumanwu1.com"))
        assertEquals(
            "https://dumanwu.com/OMssxtS/",
            DumanwuNativeSource.parseSiteUrl("https://www.dumanwu1.com/OMssxtS/", DumanwuNativeSource.defaultBase).toString()
        )
        listOf(
            "https://m.dumanwu.com/OMssxtS/",
            "https://dumanwu1.com/OMssxtS/",
            "https://img2.dumanwu1.com/OMssxtS/",
            "https://xn--ogt125bh6u.luoyacheng.ip-ddns.com/OMssxtS/"
        ).forEach { alias ->
            assertEquals(
                "approved Dumanwu alias should normalize: " + alias,
                "https://dumanwu.com/OMssxtS/",
                DumanwuNativeSource.parseSiteUrl(alias, DumanwuNativeSource.defaultBase).toString()
            )
        }
        assertEquals(
            "https://dumanwu.com/images/001.webp",
            DumanwuNativeSource.parseImageUrl("https://www.dumanwu1.com/images/001.webp", DumanwuNativeSource.defaultBase).toString()
        )
        assertTrue(DumanwuNativeSource.isAllowedHost("xn--ogt125bh6u.luoyacheng.ip-ddns.com"))
        assertFalse(DumanwuNativeSource.isAllowedHost("www.dumanwu1.com.evil.example"))
        assertFalse(DumanwuNativeSource.isAllowedHost("evil-dumanwu1.com"))
        assertTrue(runCatching { DumanwuNativeSource.parseBase("http://www.dumanwu1.com") }.isFailure)
        assertTrue(runCatching { DumanwuNativeSource.parseBase("https://www.dumanwu1.com/path") }.isFailure)
    }

    @Test
    fun rejectsUnsafeBaseAndForgedImageBeforeNetworkAccess() = runBlocking {
        val record = DumanwuNativeSourcePreset.record()
        val transport = FakeTransport()
        val engine = DumanwuNativeMangaSourceEngine(transport)
        val invalidRaw = record.rawJson.replace("https://dumanwu.com", "https://evil.example")
        val invalid = SourceDescriptor(
            record.id, record.name, "https://evil.example", invalidRaw, false
        )
        assertTrue(runCatching {
            engine.search(invalid, MangaSearchRequest("作品"))
        }.isFailure)
        assertTrue(transport.calls.isEmpty())

        val source = descriptor(record)
        val forged = MangaPageRef(
            pageNumber = 0,
            imageUrl = "https://outside.example/fake.jpg",
            referer = "https://www.dumanwu1.com/OMssxtS/12.html"
        )
        assertTrue(runCatching { engine.fetchImage(source, forged) }.isFailure)
        assertTrue(transport.calls.isEmpty())
    }

    @Test
    fun rejectsUnsupportedSearchPaginationAndOversizedPageLists() = runBlocking {
        val record = DumanwuNativeSourcePreset.record()
        val transport = FakeTransport()
        val engine = DumanwuNativeMangaSourceEngine(transport)
        assertTrue(runCatching {
            engine.searchPage(descriptor(record), MangaSearchRequest("作品", page = 2))
        }.isFailure)
        assertTrue(transport.calls.isEmpty())

        val base = DumanwuNativeSource.defaultBase
        val chapter = base.newBuilder().addPathSegments("OMssxtS/12.html").build()
        val oversized = buildString {
            append("<div class='main_img'>")
            repeat(513) { append("<img src='/images/").append(it).append(".webp'>") }
            append("</div>")
        }
        assertTrue(runCatching {
            DumanwuNativeSource.pageUrls(oversized, chapter, base)
        }.isFailure)
    }

    private fun descriptor(record: io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity) =
        SourceDescriptor(
            id = record.id,
            name = record.name,
            baseUrl = record.sourceUrl,
            rawConfiguration = record.rawJson,
            enabled = record.enabled
        )

    private data class RecordedCall(
        val url: String,
        val method: DumanwuHttpMethod,
        val fields: Map<String, String>,
        val headers: Map<String, String>,
        val kind: DumanwuResponseKind
    )

    private class FakeTransport : DumanwuTransport {
        val calls = mutableListOf<RecordedCall>()

        private val searchHtml = """
            <div class="item-data"><div class="itemnar">
              <a href="/OMssxtS/"><img alt="作品甲" data-src="/cover/a.jpg"></a>
              <span>第十二话</span>
            </div></div>
        """.trimIndent()

        private val detailHtml = """
            <meta property="og:url" content="https://www.dumanwu1.com/OMssxtS/">
            <div class="himg"><img title="作品甲" data-src="/cover/a.jpg"></div>
            <span>作者：作者甲</span>
            <span>标签：动作 科幻</span>
            <div class="detinfo"><div class="content">作品简介</div></div>
            <div class="chapterlistload"><ul>
              <a href="/OMssxtS/12.html"><li>第十二话</li></a>
            </ul></div>
            <div class="chaplist-more"><button>更多章节</button></div>
        """.trimIndent()

        private val chapterHtml = """
            <div class="main_img">
              <img data-src="/images/001.webp">
              <img data-original="/images/002.webp">
              <img src="/images/003.webp">
            </div>
        """.trimIndent()

        private val imageBytes = mapOf(
            "https://dumanwu.com/images/001.webp" to byteArrayOf(1, 2, 3, 4),
            "https://dumanwu.com/images/002.webp" to byteArrayOf(5, 6, 7, 8),
            "https://dumanwu.com/images/003.webp" to byteArrayOf(9, 10, 11, 12)
        )

        override suspend fun request(
            url: String,
            method: DumanwuHttpMethod,
            fields: Map<String, String>,
            headers: Map<String, String>,
            maxBytes: Int,
            responseKind: DumanwuResponseKind
        ): ByteArray {
            calls += RecordedCall(url, method, fields.toMap(), headers.toMap(), responseKind)
            val parsed = url.toHttpUrl()
            val bytes = when (responseKind) {
                DumanwuResponseKind.HTML -> when {
                    method == DumanwuHttpMethod.POST && parsed.encodedPath == "/s" ->
                        searchHtml.encodeToByteArray()
                    parsed.encodedPath == "/" -> "<html>读漫屋</html>".encodeToByteArray()
                    parsed.encodedPath == "/OMssxtS/" -> detailHtml.encodeToByteArray()
                    parsed.encodedPath == "/OMssxtS/12.html" -> chapterHtml.encodeToByteArray()
                    else -> error("Unexpected Dumanwu HTML request: " + url)
                }
                DumanwuResponseKind.JSON ->
                    """{"code":"200","data":[{"chapterid":"10","chaptername":"第十话"}]}""".encodeToByteArray()
                DumanwuResponseKind.IMAGE ->
                    imageBytes[url] ?: error("Unexpected Dumanwu image request: " + url)
            }
            require(bytes.size <= maxBytes)
            return bytes
        }
    }
}
