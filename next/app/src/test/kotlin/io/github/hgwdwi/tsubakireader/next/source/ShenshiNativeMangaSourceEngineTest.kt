package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShenshiNativeMangaSourceEngineTest {

    @Test
    fun nativeSourceCompletesSearchDetailSingleChapterAndThreeImageAcceptance() = kotlinx.coroutines.runBlocking {
        val record = ShenshiNativeSourcePreset.record()
        val source = descriptor(record)
        val transport = FakeTransport()
        val engine = ShenshiNativeMangaSourceEngine(transport)

        assertTrue(ShenshiNativeMangaSourceEngine.supports(source))
        assertEquals("SHENSHI_NATIVE_V1", record.ruleCompatibility)
        assertFalse(record.enabled)

        val report = MangaAcceptance { 720 to 960 }.run(
            engine = engine,
            source = source,
            revision = record.sourcePackHash,
            keyword = "测试作品",
            title = "作品甲",
            chapterTitle = "单章"
        )

        assertTrue(
            "绅士漫画五级验收失败：" + report.failedStage + "/" + report.failureCode,
            report.passed
        )
        assertEquals(1, report.searchCount)
        assertEquals(1, report.chapterCount)
        assertEquals(3, report.pageCount)
        assertEquals(3, report.pages.map { it.sha256 }.distinct().size)
        assertTrue(transport.htmlCalls.any { it.first.encodedPath == "/q/" })
        assertEquals(3, transport.imageCalls.size)
        // The image Referer must be the exact document that supplied the page URLs.
        val imageDocumentUrl = transport.htmlCalls.last().first
        assertTrue(transport.imageCalls.all {
            it.second == imageDocumentUrl
        })
    }

    @Test
    fun supportsTagCategorySearchAndForwardPagination() {
        val base = ShenshiNativeSource.defaultBase
        val tag = ShenshiNativeSource.searchRequest(base, "#同人")
        assertEquals("tag", tag.mode)
        assertEquals("/albums-index-page-1-tag-%E5%90%8C%E4%BA%BA.html", tag.url.encodedPath)

        val category = ShenshiNativeSource.searchRequest(base, "■1")
        assertEquals("category", category.mode)
        assertEquals("/albums-index-page-1-cate-1.html", category.url.encodedPath)
        assertEquals(
            "/albums-index-page-2-cate-1.html",
            ShenshiNativeSource.searchRequest(base, "■1", 2).url.encodedPath
        )
        assertTrue(runCatching { ShenshiNativeSource.searchRequest(base, "■999") }.isFailure)
        assertTrue(runCatching { ShenshiNativeSource.searchRequest(base, "#") }.isFailure)

        val response = base.resolve("/q/?q=作品&p=1")!!
        val html = """
            <div class="block-pagination">
              <a href="/q/?q=作品&amp;p=1">1</a>
              <a href="/q/?q=作品&amp;p=2">2</a>
              <a href="/q/?q=作品&amp;p=3">3</a>
            </div>
        """.trimIndent()
        assertEquals(2, ShenshiNativeSource.nextPage(html, response, base, 1))
        assertEquals(3, ShenshiNativeSource.nextPage(html, response, base, 2))
        assertEquals(null, ShenshiNativeSource.nextPage(html, response, base, 3))
    }

    @Test
    fun collectionSearchCreatesSyntheticWorkAndLoadsAllPagesAsChapters() = kotlinx.coroutines.runBlocking {
        val record = ShenshiNativeSourcePreset.record()
        val source = descriptor(record)
        val transport = FakeTransport()
        val engine = ShenshiNativeMangaSourceEngine(transport)

        val result = engine.searchPage(source, MangaSearchRequest("@合集"))
        assertEquals(1, result.hits.size)
        assertEquals("📚合集", result.hits.single().title)

        val detail = engine.loadDetail(source, result.hits.single().detailUrl)
        assertEquals("📚合集", detail.title)
        val chapters = engine.loadChapters(source, detail)
        assertEquals(listOf("作品甲", "作品乙", "作品丙"), chapters.map { it.title })
        assertEquals(listOf(0, 1, 2), chapters.map { it.order })
        assertTrue(transport.htmlCalls.count { it.first.encodedPath == "/q/" } >= 3)
    }

    @Test
    fun presetRoundTripsAndOnlyRecognizedEngineUsesNativeCompatibility() {
        val record = ShenshiNativeSourcePreset.record()
        assertFalse(record.enabled)
        assertEquals("MANGA_NATIVE_JSON", record.classification)
        assertEquals("SHENSHI_NATIVE_V1", record.ruleCompatibility)

        val restored = MangaSourcePackImporter.parse(
            MangaSourcePackExporter.encode(listOf(record))
        ).first.single()
        assertEquals("SHENSHI_NATIVE_V1", restored.ruleCompatibility)
        assertTrue(ShenshiNativeMangaSourceEngine.supports(descriptor(restored)))

        val other = SourceDescriptor(
            restored.id, restored.name, restored.sourceUrl,
            restored.rawJson.replace(ShenshiNativeMangaSourceEngine.ENGINE_ID, "unknown-engine"),
            false
        )
        assertFalse(ShenshiNativeMangaSourceEngine.supports(other))
    }

    @Test
    fun rejectsUnsafeBaseForeignAlbumAndForgedImageBeforeNetworkAccess() = kotlinx.coroutines.runBlocking {
        val record = ShenshiNativeSourcePreset.record()
        val transport = FakeTransport()
        val engine = ShenshiNativeMangaSourceEngine(transport)

        val invalidRaw = record.rawJson.replace("https://www.wnacg.buzz", "https://www.wnacg.buzz.evil.example")
        val invalid = SourceDescriptor(
            record.id, record.name, "https://www.wnacg.buzz.evil.example",
            invalidRaw, false
        )
        assertTrue(runCatching {
            engine.search(invalid, MangaSearchRequest("作品"))
        }.isFailure)
        assertTrue(transport.htmlCalls.isEmpty())

        val source = descriptor(record)
        val forged = MangaPageRef(
            pageNumber = 0,
            imageUrl = "https://outside.example/fake.jpg",
            referer = "https://www.wnacg.buzz/albums/abc.html"
        )
        assertTrue(runCatching { engine.fetchImage(source, forged) }.isFailure)
        assertTrue(transport.imageCalls.isEmpty())
    }

    @Test
    fun baseAndImagePoliciesRejectHttpPrivateAndLookalikeHosts() {
        assertEquals(
            "https://www.wnacg.buzz/",
            ShenshiNativeSource.parseBase("https://www.wnacg.buzz").toString()
        )
        assertEquals(
            "https://www.wnacg.site/",
            ShenshiNativeSource.parseBase("https://www.wnacg.site").toString()
        )
        assertEquals(
            "https://xn--zqss13cbje92k.luoyacheng.ip-ddns.com/",
            ShenshiNativeSource.parseBase(
                "https://xn--zqss13cbje92k.luoyacheng.ip-ddns.com"
            ).toString()
        )
        for (invalid in listOf(
            "http://www.wn03.ru/",
            "https://user@www.wn03.ru/",
            "https://www.wnacg.buzz/path/",
            "https://www.wnacg.buzz.evil.example/",
            "https://localhost/",
            "https://127.0.0.1/",
            "https://example.test/",
            "https://www.wnacg.buzz:8443/"
        )) {
            assertTrue("Should reject " + invalid,
                runCatching { ShenshiNativeSource.parseBase(invalid) }.isFailure)
        }
        val base = ShenshiNativeSource.defaultBase
        assertTrue(ShenshiNativeSource.isAllowedImageUrl(
            "https://cdn.wnacg.buzz/001.webp".toHttpUrl(), base
        ))
        assertFalse(ShenshiNativeSource.isAllowedImageUrl(
            "http://cdn.wnacg.buzz/001.webp".toHttpUrl(), base
        ))
        assertFalse(ShenshiNativeSource.isAllowedImageUrl(
            "https://127.0.0.1/001.webp".toHttpUrl(), base
        ))
        assertFalse(ShenshiNativeSource.isAllowedImageUrl(
            "https://cdn.example.test/001.webp".toHttpUrl(), base
        ))
    }

    @Test
    fun galleryUrlUsesTheSiteReaderEndpointForIndexPages() {
        val base = ShenshiNativeSource.defaultBase
        val index = base.resolve("/photos-index-aid-123.html")!!
        assertEquals(
            "/photos-gallery-aid-123.html",
            ShenshiNativeSource.galleryUrl(index, base).encodedPath
        )
        val legacy = base.resolve("/albums/abc.html")!!
        assertEquals(legacy, ShenshiNativeSource.galleryUrl(legacy, base))
    }

    @Test
    fun extractsLazyAndScriptImageUrlsButRejectsForeignAlbumUrls() {
        val base = ShenshiNativeSource.defaultBase
        val chapter = base.resolve("/albums/abc.html")!!
        val html = """
            <div class="album-content">
              <img data-src="//cdn.wnacg.buzz/images/001.webp">
            </div>
            <script>var pageImage = "//cdn.wnacg.buzz/images/002.jpg";</script>
        """.trimIndent()
        assertEquals(
            listOf(
                "https://cdn.wnacg.buzz/images/001.webp",
                "https://cdn.wnacg.buzz/images/002.jpg"
            ),
            ShenshiNativeSource.pageUrls(html, chapter, base)
        )
        val foreign = "https://outside.example/albums/abc.html".toHttpUrl()
        assertTrue(runCatching {
            ShenshiNativeSource.requireSiteOrigin(foreign, base)
        }.isFailure)
        assertTrue(runCatching {
            ShenshiNativeSource.pageUrls(
                """<div><img src="https://outside.example/001.jpg"></div>""",
                chapter,
                base
            )
        }.isFailure)
    }

    @Test
    fun fetchesGalleryPageAndUsesGalleryUrlAsImageReferer() = kotlinx.coroutines.runBlocking {
        val record = ShenshiNativeSourcePreset.record()
        val source = descriptor(record)
        val transport = FakeTransport()
        val engine = ShenshiNativeMangaSourceEngine(transport)
        val chapter = MangaChapter(
            title = "单章",
            url = "https://www.wnacg.buzz/photos-index-aid-123.html",
            order = 0
        )

        val pages = engine.loadPages(source, chapter)
        assertEquals("/photos-gallery-aid-123.html", transport.htmlCalls.last().first.encodedPath)
        assertTrue(pages.isNotEmpty())
        val galleryReferer = "https://www.wnacg.buzz/photos-gallery-aid-123.html"
        assertTrue(pages.all { it.referer == galleryReferer })

        engine.fetchImage(source, pages.first())
        assertEquals(galleryReferer, transport.imageCalls.single().second.toString())
    }

    @Test
    fun retriesImageOnceWithSiteOriginWhenGalleryRefererIsRejected() = kotlinx.coroutines.runBlocking {
        val source = descriptor(ShenshiNativeSourcePreset.record())
        val transport = FakeTransport().apply { failFirstImageRequest = true }
        val engine = ShenshiNativeMangaSourceEngine(transport)
        val chapter = MangaChapter(
            title = "单章",
            url = "https://www.wnacg.buzz/photos-index-aid-123.html",
            order = 0
        )
        val page = engine.loadPages(source, chapter).first()

        assertTrue(engine.fetchImage(source, page).isNotEmpty())
        assertEquals(
            listOf(
                "https://www.wnacg.buzz/photos-gallery-aid-123.html",
                ShenshiNativeSource.defaultBase.toString()
            ),
            transport.imageCalls.map { it.second.toString() }
        )
    }

    @Test
    fun decodesPackedReaderImagesAndResolvesThemAgainstTheShenshiImagePolicy() {
        val base = ShenshiNativeSource.defaultBase
        val chapter = base.resolve("/photos-gallery-aid-123.html")!!
        val urls = listOf(
            "https://cdn.wnacg.buzz/images/001.webp",
            "https://cdn.wnacg.buzz/images/002.webp",
            "https://cdn.wnacg.buzz/images/003.webp"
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

        assertEquals(urls, ShenshiNativeSource.pageUrls(html, chapter, base))
    }

    @Test
    fun sourceFiltersExposeStableCategoryOptionsAndTagInput() = kotlinx.coroutines.runBlocking {
        val source = descriptor(ShenshiNativeSourcePreset.record())
        val filters = ShenshiNativeMangaSourceEngine(FakeTransport()).loadFilters(source)

        assertEquals(2, filters.size)
        assertEquals("分类", filters[0].name)
        assertEquals(MangaSourceFilterKind.SELECT, filters[0].kind)
        assertEquals("0", filters[0].initialValue)
        assertEquals("全部", filters[0].options.first())
        assertTrue(filters[0].options.contains("同人/汉化"))
        assertEquals("标签", filters[1].name)
        assertEquals(MangaSourceFilterKind.TEXT, filters[1].kind)
    }

    @Test
    fun categoryAndTagFiltersRouteToTheirOwnDirectoriesAndRefineByKeyword() = kotlinx.coroutines.runBlocking {
        val source = descriptor(ShenshiNativeSourcePreset.record())
        val transport = FakeTransport()
        val engine = ShenshiNativeMangaSourceEngine(transport)

        val category = engine.searchPage(
            source,
            MangaSearchRequest(
                keyword = "作品甲",
                filters = listOf(MangaSourceFilterValue(index = 0, value = "1"))
            )
        )
        assertEquals("/albums-index-page-1-cate-1.html", transport.htmlCalls.last().first.encodedPath)
        assertEquals(listOf("作品甲"), category.hits.map { it.title })

        val tag = engine.searchPage(
            source,
            MangaSearchRequest(
                keyword = "作品甲",
                filters = listOf(MangaSourceFilterValue(index = 1, value = "同人"))
            )
        )
        assertEquals("/albums-index-page-1-tag-%E5%90%8C%E4%BA%BA.html",
            transport.htmlCalls.last().first.encodedPath)
        assertEquals(listOf("作品甲"), tag.hits.map { it.title })

        val filteredOut = engine.searchPage(
            source,
            MangaSearchRequest(
                keyword = "不存在的作品",
                filters = listOf(MangaSourceFilterValue(index = 0, value = "1"))
            )
        )
        assertTrue(filteredOut.hits.isEmpty())

        val beforeInvalid = transport.htmlCalls.size
        assertTrue(runCatching {
            engine.searchPage(
                source,
                MangaSearchRequest(
                    keyword = "作品甲",
                    filters = listOf(
                        MangaSourceFilterValue(index = 0, value = "1"),
                        MangaSourceFilterValue(index = 1, value = "同人")
                    )
                )
            )
        }.isFailure)
        assertEquals(beforeInvalid, transport.htmlCalls.size)
    }

    private fun descriptor(record: SourceRecordEntity) = SourceDescriptor(
        id = record.id,
        name = record.name,
        baseUrl = record.sourceUrl,
        rawConfiguration = record.rawJson,
        enabled = record.enabled
    )

    private class FakeTransport : ShenshiTransport {
        val htmlCalls = mutableListOf<Pair<HttpUrl, HttpUrl>>()
        val imageCalls = mutableListOf<Pair<HttpUrl, HttpUrl>>()
        var failFirstImageRequest: Boolean = false

        private val firstCollectionPage = """
            <ul id="classify_container">
              <li class="cate-1">
                <a href="/albums/abc.html"><img alt="[作者甲]-作品甲" data-src="//cdn.wnacg.buzz/covers/a.webp"></a>
                <div class="info">120张图</div>
              </li>
              <li class="cate-12">
                <a href="/albums/def.html"><img alt="作品乙" src="/covers/b.jpg"></a>
                <div class="info">42张图</div>
              </li>
            </ul>
            <div class="block-pagination">
              <a href="/q/?q=合集&amp;p=2">2</a>
            </div>
        """.trimIndent()

        private val secondCollectionPage = """
            <ul id="classify_container">
              <li class="cate-9">
                <a href="/albums/ghi.html"><img alt="作品丙" src="/covers/c.jpg"></a>
                <div class="info">18张图</div>
              </li>
            </ul>
        """.trimIndent()

        private val singleSearchPage = """
            <ul id="classify_container">
              <li class="cate-1">
                <a href="/albums/abc.html"><img alt="[作者甲]-作品甲" data-src="//cdn.wnacg.buzz/covers/a.webp"></a>
                <div class="info">120张图</div>
              </li>
            </ul>
        """.trimIndent()

        private val detailAndPages = """
            <html>
              <head><meta property="og:title" content="作品甲"></head>
              <body>
                <h1>作品甲</h1>
                <span>作者：作者甲</span>
                <p class="description">作品简介</p>
                <div class="album-content">
                  <img data-src="//cdn.wnacg.buzz/images/001.webp">
                  <img data-original="//cdn.wnacg.buzz/images/002.webp">
                  <img src="//cdn.wnacg.buzz/images/003.webp">
                </div>
              </body>
            </html>
        """.trimIndent()

        private val imageBytes = mapOf(
            "https://cdn.wnacg.buzz/images/001.webp" to byteArrayOf(1, 2, 3, 4),
            "https://cdn.wnacg.buzz/images/002.webp" to byteArrayOf(5, 6, 7, 8),
            "https://cdn.wnacg.buzz/images/003.webp" to byteArrayOf(9, 10, 11, 12)
        )

        override suspend fun htmlGet(url: HttpUrl, referer: HttpUrl): String {
            htmlCalls += url to referer
            return when {
                url.encodedPath == "/q/" && url.queryParameter("p") == "2" ->
                    secondCollectionPage
                url.encodedPath == "/q/" && url.queryParameter("q") == "合集" ->
                    firstCollectionPage
                url.encodedPath == "/q/" -> singleSearchPage
                url.encodedPath.startsWith("/albums-index-") -> singleSearchPage
                url.encodedPath == "/albums/abc.html" -> detailAndPages
                url.encodedPath == "/photos-gallery-aid-123.html" -> detailAndPages
                else -> error("Unexpected Shenshi HTML request: " + url)
            }
        }

        override suspend fun image(url: HttpUrl, referer: HttpUrl): ByteArray {
            imageCalls += url to referer
            if (failFirstImageRequest && imageCalls.size == 1) {
                error("HTTP 403")
            }
            return imageBytes[url.toString()]
                ?: error("Unexpected Shenshi image request: " + url)
        }
    }
}
