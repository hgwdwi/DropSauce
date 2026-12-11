package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaCssSourceEngineTest {

    private val sourceJson = """
        {
          "schema": "tsubaki-manga-source",
          "schemaVersion": "1",
          "name": "Fixture Manga",
          "baseUrl": "https://manga.example.test/",
          "headers": {"X-Reader-Test": "native-manga"},
          "search": {
            "url": "/search?q={{keyword}}&page={{page}}",
            "itemSelector": ".comic-card",
            "title": ".title@text",
            "detailUrl": "a.detail@href",
            "cover": "img.cover@data-src",
            "author": ".author@text",
            "latestChapter": ".latest@text"
          },
          "detail": {
            "title": "h1@text",
            "description": ".summary@text",
            "cover": "img.cover@src",
            "chapterListUrl": "a.chapter-index@href"
          },
          "chapters": {
            "itemSelector": ".chapter-list a",
            "title": "@text",
            "url": "@href"
          },
          "pages": {
            "itemSelector": ".reader-page img",
            "imageUrl": "@data-src"
          }
        }
    """.trimIndent()

    @Test
    fun nativeCssDetailAndChapterRulesExposeOptionalMetadata() = runBlocking {
        val metadataConfig = sourceJson
            .replace(
                "\"detail\": {",
                "\"detail\": {\n" +
                    "    \"author\": \".author@text\",\n" +
                    "    \"artist\": \".artist@text\",\n" +
                    "    \"genres\": \".genres .genre@text\",\n" +
                    "    \"status\": \".status@text\",\n" +
                    "    \"alternativeTitles\": \".alternative-titles .title@text\","
            )
            .replace(
                "\"chapters\": {",
                "\"chapters\": {\n" +
                    "    \"chapterNumber\": \".number@text\",\n" +
                    "    \"dateUpload\": \".date@data-timestamp\",\n" +
                    "    \"scanlator\": \".scanlator@text\",\n" +
                    "    \"locked\": \".locked@text\","
            )
            .replace("\"title\": \"@text\"", "\"title\": \".title@text\"")
        val detailUrl = "https://manga.example.test/manga/metadata"
        val chapterIndexUrl = "https://manga.example.test/manga/metadata/chapters"
        val transport = FakeTransport(
            mapOf(
                detailUrl to """
                    <h1>Metadata Manga</h1>
                    <div class="summary">A fixture description.</div>
                    <img class="cover" src="/images/metadata-cover.jpg">
                    <span class="author">椿作者</span>
                    <span class="artist">椿画师</span>
                    <div class="genres"><span class="genre">动作</span><span class="genre">奇幻</span></div>
                    <span class="status">连载中</span>
                    <div class="alternative-titles"><span class="title">别名一</span><span class="title">别名二</span></div>
                    <a class="chapter-index" href="/manga/metadata/chapters">目录</a>
                """.trimIndent(),
                chapterIndexUrl to """
                    <div class="chapter-list">
                      <a href="/manga/metadata/chapter/1">
                        <span class="title">第1话</span><span class="number">1</span>
                        <span class="date" data-timestamp="1700000000"></span>
                        <span class="scanlator">测试汉化组</span><span class="locked">锁定</span>
                      </a>
                    </div>
                """.trimIndent()
            )
        )
        val source = SourceDescriptor(
            id = "native-manga-metadata",
            name = "Metadata fixture",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = metadataConfig,
            enabled = false
        )
        val engine = MangaCssSourceEngine(transport)

        val detail = engine.loadDetail(source, detailUrl)
        assertEquals("Metadata Manga", detail.title)
        assertEquals("椿作者", detail.author)
        assertEquals("椿画师", detail.artist)
        assertEquals(listOf("动作", "奇幻"), detail.genres)
        assertEquals("连载中", detail.status)
        assertEquals(listOf("别名一", "别名二"), detail.alternativeTitles)
        assertEquals("https://manga.example.test/images/metadata-cover.jpg", detail.coverUrl)

        val chapters = engine.loadChapters(source, detail)
        assertEquals(1, chapters.size)
        assertEquals("第1话", chapters.single().title)
        assertEquals(1f, chapters.single().chapterNumber ?: -1f, 0.001f)
        assertEquals(1_700_000_000_000L, chapters.single().uploadedAtEpochMs)
        assertEquals("测试汉化组", chapters.single().scanlator)
        assertTrue(chapters.single().locked)
    }

    @Test
    fun `popular and latest native CSS feeds use explicit rules and continuation metadata`() = runBlocking {
        val browseConfig = sourceJson.replace(
            "  \"detail\": {",
            """
  "popular": {
    "url": "/popular?page={{page}}",
    "itemSelector": ".comic-card",
    "title": ".title@text",
    "detailUrl": "a.detail@href",
    "nextPageUrl": "a.next@href"
  },
  "latest": {
    "url": "/latest?page={{page}}",
    "itemSelector": ".comic-card",
    "title": ".title@text",
    "detailUrl": "a.detail@href",
    "nextPageUrl": "a.next@href"
  },
  "detail": {
            """.trimIndent()
        )
        val popularUrl = "https://manga.example.test/popular?page=1"
        val latestUrl = "https://manga.example.test/latest?page=1"
        val transport = FakeTransport(
            mapOf(
                popularUrl to """
                    <div class="comic-card"><span class="title">Popular Cat</span><a class="detail" href="/manga/popular-cat">Open</a></div>
                    <a class="next" href="/popular?page=2">Next</a>
                """.trimIndent(),
                "https://manga.example.test/popular?page=2" to """
                    <div class="comic-card"><span class="title">Popular Cat 2</span><a class="detail" href="/manga/popular-cat-2">Open</a></div>
                """.trimIndent(),
                latestUrl to """
                    <div class="comic-card"><span class="title">Latest Cat</span><a class="detail" href="/manga/latest-cat">Open</a></div>
                """.trimIndent()
            )
        )
        val source = SourceDescriptor(
            id = "native-manga-discovery",
            name = "Fixture Manga",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = browseConfig,
            enabled = false
        )
        val engine = MangaCssSourceEngine(transport)

        val popular = engine.browsePage(source, MangaBrowseRequest(MangaDiscoveryMode.POPULAR))
        val popularSecond = engine.browsePage(
            source,
            MangaBrowseRequest(MangaDiscoveryMode.POPULAR, page = 2)
        )
        val latest = engine.browsePage(source, MangaBrowseRequest(MangaDiscoveryMode.LATEST))

        assertEquals("Popular Cat", popular.hits.single().title)
        assertEquals("https://manga.example.test/manga/popular-cat", popular.hits.single().detailUrl)
        assertEquals(true, popular.hasNextPage)
        assertEquals(2, popularSecond.page)
        assertEquals("Popular Cat 2", popularSecond.hits.single().title)
        assertEquals(false, popularSecond.hasNextPage)
        assertEquals("Latest Cat", latest.hits.single().title)
        assertEquals(false, latest.hasNextPage)
    }

    @Test
    fun `native CSS search exposes category author status checkbox and sort filters`() = runBlocking {
        val filteredConfig = sourceJson.replace(
            "  \"detail\": {",
            """
  "filters": [
    {"id":"category","name":"分类","type":"select","param":"category","options":[
      {"label":"全部","value":""},{"label":"动作","value":"action"},{"label":"恋爱","value":"romance"}
    ]},
    {"id":"author","name":"作者","type":"text","param":"author"},
    {"id":"complete","name":"只看完结","type":"checkbox","param":"complete","checkedValue":"1"},
    {"id":"status","name":"状态","type":"tristate","param":"status","options":[
      {"label":"不限","value":""},{"label":"连载","value":"ongoing"},{"label":"完结","value":"completed"}
    ]},
    {"id":"sort","name":"排序","type":"sort","param":"sort","directionParam":"direction","options":[
      {"label":"更新时间","value":"updated"},{"label":"人气","value":"popular"}
    ]},
    {"id":"tags","name":"标签","type":"multi_select","param":"tags","separator":",","options":[
      {"label":"热血","value":"action"},{"label":"奇幻","value":"fantasy"}
    ]}
  ],
  "detail": {
            """.trimIndent()
        )
        val expectedUrl = "https://manga.example.test/search?q=cat+manga&page=1" +
            "&category=action&author=%E6%A4%BF&complete=1&status=completed&sort=popular&direction=desc&tags=action%2Cfantasy"
        val expectedPageTwoUrl = expectedUrl.replace("page=1", "page=2")
        val transport = FakeTransport(
            mapOf(
                expectedUrl to """
                    <div class="comic-card"><span class="title">Filtered Cat</span>
                    <a class="detail" href="/manga/filtered-cat">Open</a></div>
                """.trimIndent(),
                expectedPageTwoUrl to """
                    <div class="comic-card"><span class="title">Filtered Cat 2</span>
                    <a class="detail" href="/manga/filtered-cat-2">Open</a></div>
                """.trimIndent()
            )
        )
        val source = SourceDescriptor(
            id = "native-manga-filtered",
            name = "Filtered fixture",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = filteredConfig,
            enabled = false
        )
        val engine = MangaCssSourceEngine(transport)

        val descriptors = engine.loadFilters(source)
        assertEquals(
            listOf(
                MangaSourceFilterKind.SELECT,
                MangaSourceFilterKind.TEXT,
                MangaSourceFilterKind.CHECKBOX,
                MangaSourceFilterKind.TRISTATE,
                MangaSourceFilterKind.SORT,
                MangaSourceFilterKind.MULTI_SELECT
            ),
            descriptors.map { it.kind }
        )
        assertEquals(listOf("全部", "动作", "恋爱"), descriptors[0].options)
        assertEquals("0", descriptors[0].initialValue)
        assertEquals("false", descriptors[2].initialValue)
        assertEquals(listOf("热血", "奇幻"), descriptors[5].options)
        assertEquals("", descriptors[5].initialValue)

        val filterValues = listOf(
                    MangaSourceFilterValue(0, "1"),
                    MangaSourceFilterValue(1, "椿"),
                    MangaSourceFilterValue(2, "true"),
                    MangaSourceFilterValue(3, "2"),
                    MangaSourceFilterValue(4, "1|false"),
                    MangaSourceFilterValue(5, "0,1")
                )
        val result = engine.searchPage(
            source,
            MangaSearchRequest(keyword = "cat manga", page = 1, filters = filterValues)
        )
        val secondPage = engine.searchPage(
            source,
            MangaSearchRequest(keyword = "cat manga", page = 2, filters = filterValues)
        )

        assertEquals("Filtered Cat", result.hits.single().title)
        assertEquals("Filtered Cat 2", secondPage.hits.single().title)
        assertEquals(listOf(expectedUrl, expectedPageTwoUrl), transport.requestedUrls)
    }

    @Test
    fun `native CSS filters reject unknown indexes invalid values and duplicate query parameters`() = runBlocking {
        val filteredConfig = sourceJson.replace(
            "  \"detail\": {",
            """
  "filters": [
    {"id":"category","name":"分类","type":"select","param":"category","options":[
      {"label":"全部","value":""},{"label":"动作","value":"action"}
    ]}
  ],
  "detail": {
            """.trimIndent()
        )
        val source = SourceDescriptor(
            id = "native-manga-invalid-filter",
            name = "Invalid filter fixture",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = filteredConfig,
            enabled = false
        )
        val transport = FakeTransport(emptyMap())
        val engine = MangaCssSourceEngine(transport)

        val invalidIndex = runCatching {
            engine.searchPage(source, MangaSearchRequest("cat", filters = listOf(MangaSourceFilterValue(9, "0"))))
        }.exceptionOrNull()
        val invalidOption = runCatching {
            engine.searchPage(source, MangaSearchRequest("cat", filters = listOf(MangaSourceFilterValue(0, "9"))))
        }.exceptionOrNull()
        val duplicate = runCatching {
            engine.searchPage(
                source,
                MangaSearchRequest("cat", filters = listOf(
                    MangaSourceFilterValue(0, "0"), MangaSourceFilterValue(0, "1")
                ))
            )
        }.exceptionOrNull()

        assertTrue(invalidIndex is IllegalArgumentException)
        assertTrue(invalidOption is IllegalArgumentException)
        assertTrue(duplicate is IllegalArgumentException)
        assertTrue(transport.requestedUrls.isEmpty())
    }

    @Test
    fun `native CSS filter schema rejects unsafe or duplicate query parameter names`() = runBlocking {
        val unsafeConfig = sourceJson.replace(
            "  \"detail\": {",
            """
  "filters": [
    {"id":"category","name":"分类","type":"select","param":"x&admin=true","options":["全部","动作"]}
  ],
  "detail": {
            """.trimIndent()
        )
        val source = SourceDescriptor(
            id = "native-manga-unsafe-filter",
            name = "Unsafe filter fixture",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = unsafeConfig,
            enabled = false
        )
        val failure = runCatching {
            MangaCssSourceEngine(FakeTransport(emptyMap())).loadFilters(source)
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }

    @Test
    fun `native CSS popular feed does not receive search-only filter parameters`() = runBlocking {
        val config = sourceJson.replace(
            "  \"detail\": {",
            """
  "popular": {
    "url": "/popular?page={{page}}",
    "itemSelector": ".comic-card",
    "title": ".title@text",
    "detailUrl": "a.detail@href"
  },
  "filters": [
    {"id":"sort","name":"排序","type":"sort","param":"sort","directionParam":"direction",
     "options":[{"label":"更新时间","value":"updated"},{"label":"人气","value":"popular"}]}
  ],
  "detail": {
            """.trimIndent()
        )
        val url = "https://manga.example.test/popular?page=1"
        val transport = FakeTransport(
            mapOf(url to """
                <div class="comic-card"><span class="title">Popular Cat</span>
                <a class="detail" href="/manga/popular-cat">Open</a></div>
            """.trimIndent())
        )
        val source = SourceDescriptor(
            id = "native-manga-popular-filter-isolation",
            name = "Popular filter isolation",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = config,
            enabled = false
        )

        val page = MangaCssSourceEngine(transport)
            .browsePage(source, MangaBrowseRequest(MangaDiscoveryMode.POPULAR))

        assertEquals("Popular Cat", page.hits.single().title)
        assertEquals(listOf(url), transport.requestedUrls)
    }

    @Test
    fun `native CSS source without a popular feed reports unsupported explicitly`() = runBlocking {
        val source = SourceDescriptor(
            id = "native-manga-no-popular",
            name = "Fixture Manga",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = sourceJson,
            enabled = false
        )
        val failure = runCatching {
            MangaCssSourceEngine(FakeTransport(emptyMap()))
                .browsePage(source, MangaBrowseRequest(MangaDiscoveryMode.POPULAR))
        }.exceptionOrNull()

        assertTrue(failure is UnsupportedOperationException)
        assertTrue(failure?.message.orEmpty().contains("未配置热门列表"))
    }

    @Test
    fun supportsIndependentSearchDetailChapterAndImageUrlFlow() = runBlocking {
        val pages = mapOf(
            "https://manga.example.test/" to "<html>home</html>",
            "https://manga.example.test/search?q=cat+manga&page=1" to """
                <div class="comic-card">
                  <h2 class="title">Cat Manga</h2>
                  <a class="detail" href="/manga/1">Open</a>
                  <img class="cover" data-src="/covers/1.jpg">
                  <span class="author">A. Artist</span>
                  <span class="latest">Chapter 8</span>
                </div>
            """.trimIndent(),
            "https://manga.example.test/manga/1" to """
                <h1>Cat Manga</h1>
                <div class="summary">A cat story.</div>
                <img class="cover" src="/covers/1-large.jpg">
                <a class="chapter-index" href="/manga/1/chapters">Chapters</a>
            """.trimIndent(),
            "https://manga.example.test/manga/1/chapters" to """
                <div class="chapter-list">
                  <a href="/manga/1/chapter/2">Chapter 2</a>
                  <a href="/manga/1/chapter/1">Chapter 1</a>
                </div>
            """.trimIndent(),
            "https://manga.example.test/manga/1/chapter/2" to """
                <div class="reader-page">
                  <img data-src="/images/2-001.jpg">
                  <img data-src="/images/2-002.jpg">
                </div>
            """.trimIndent()
        )
        val transport = FakeTransport(pages)
        val engine = MangaCssSourceEngine(transport)
        val source = SourceDescriptor(
            id = "native-manga-fixture",
            name = "Fixture Manga",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = sourceJson,
            enabled = false
        )

        val report = engine.test(source)
        assertEquals(SourceFamily.MANGA, report.family)
        assertEquals(SourceVerification.CONNECTIVITY_PASSED, report.verification)

        val hits = engine.search(source, MangaSearchRequest("cat manga"))
        assertEquals(1, hits.size)
        assertEquals("Cat Manga", hits.single().title)
        assertEquals("A. Artist", hits.single().author)
        assertEquals("https://manga.example.test/manga/1", hits.single().detailUrl)
        assertEquals("https://manga.example.test/covers/1.jpg", hits.single().coverUrl)

        val detail = engine.loadDetail(source, hits.single().detailUrl)
        assertEquals("Cat Manga", detail.title)
        assertEquals("A cat story.", detail.description)
        assertEquals("https://manga.example.test/covers/1-large.jpg", detail.coverUrl)
        assertEquals("https://manga.example.test/manga/1/chapters", detail.chapterIndexUrl)

        val chapters = engine.loadChapters(source, detail)
        assertEquals(2, chapters.size)
        assertEquals("Chapter 2", chapters.first().title)

        val images = engine.loadPages(source, chapters.first())
        assertEquals(2, images.size)
        assertEquals("https://manga.example.test/images/2-001.jpg", images.first().imageUrl)
        assertEquals("https://manga.example.test/manga/1/chapter/2", images.first().referer)
        assertEquals(
            "https://manga.example.test/search?q=cat+manga&page=1",
            transport.requestedUrls[1]
        )
    }

    @Test
    fun searchPageUsesExplicitPageAndLeavesUnknownContinuationUnclaimed() = runBlocking {
        val html = """
            <div class="comic-card">
              <h2 class="title">Cat Manga Page 2</h2>
              <a class="detail" href="/manga/2">Open</a>
            </div>
        """.trimIndent()
        val transport = FakeTransport(
            mapOf("https://manga.example.test/search?q=cat+manga&page=2" to html)
        )
        val source = SourceDescriptor(
            id = "native-manga-page-2",
            name = "Fixture Manga",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = sourceJson,
            enabled = false
        )

        val page = MangaCssSourceEngine(transport).searchPage(
            source,
            MangaSearchRequest("cat manga", page = 2)
        )

        assertEquals(2, page.page)
        assertEquals("Cat Manga Page 2", page.hits.single().title)
        assertNull(page.hasNextPage)
        assertEquals(
            "https://manga.example.test/search?q=cat+manga&page=2",
            transport.requestedUrls.single()
        )
    }

    @Test
    fun loadsChapterDirectoryAcrossRelativeNextPagesAndDeduplicatesUrls() = runBlocking {
        val pagedConfig = sourceJson.replace(
            "\"url\": \"@href\"\n  },",
            "\"url\": \"@href\",\n            \"nextPageUrl\": \"a.next@href\"\n          },"
        )
        val transport = FakeTransport(
            mapOf(
                "https://manga.example.test/manga/1/chapters" to """
                    <div class="chapter-list">
                      <a href="chapter/2">Chapter 2</a>
                    </div>
                    <a class="next" href="page/2">Next</a>
                """.trimIndent(),
                "https://manga.example.test/manga/1/page/2" to """
                    <div class="chapter-list">
                      <a href="/manga/1/chapter/1">Chapter 1</a>
                      <a href="/manga/1/chapter/2">Duplicate Chapter 2</a>
                    </div>
                """.trimIndent()
            )
        )
        val source = SourceDescriptor(
            id = "native-manga-chapter-pages",
            name = "Fixture Manga",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = pagedConfig,
            enabled = false
        )
        val detail = MangaDetail(
            sourceId = source.id,
            title = "Cat Manga",
            description = null,
            coverUrl = null,
            chapterIndexUrl = "https://manga.example.test/manga/1/chapters"
        )

        val chapters = MangaCssSourceEngine(transport).loadChapters(source, detail)

        assertEquals(listOf("Chapter 2", "Chapter 1"), chapters.map { it.title })
        assertEquals(listOf(0, 1), chapters.map { it.order })
        assertEquals(
            listOf(
                "https://manga.example.test/manga/1/chapters",
                "https://manga.example.test/manga/1/page/2"
            ),
            transport.requestedUrls
        )
    }

    @Test
    fun loadsImagesAcrossHtmlPagesAndKeepsTheCorrectRefererPerImage() = runBlocking {
        val pagedConfig = sourceJson.replace(
            "\"imageUrl\": \"@data-src\"",
            "\"imageUrl\": \"@data-src\",\n            \"nextPageUrl\": \"a.next@href\""
        )
        val firstPage = "https://manga.example.test/manga/1/chapter/2"
        val secondPage = "$firstPage?page=2"
        val transport = FakeTransport(
            mapOf(
                firstPage to """
                    <div class="reader-page"><img data-src="/images/2-001.jpg"></div>
                    <a class="next" href="?page=2">Next</a>
                """.trimIndent(),
                secondPage to """
                    <div class="reader-page"><img data-src="/images/2-002.jpg"></div>
                """.trimIndent()
            )
        )
        val source = SourceDescriptor(
            id = "native-manga-image-pages",
            name = "Fixture Manga",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = pagedConfig,
            enabled = false
        )

        val pages = MangaCssSourceEngine(transport).loadPages(
            source,
            MangaChapter("Chapter 2", firstPage, 0)
        )

        assertEquals(listOf(0, 1), pages.map { it.pageNumber })
        assertEquals(
            listOf(
                "https://manga.example.test/images/2-001.jpg",
                "https://manga.example.test/images/2-002.jpg"
            ),
            pages.map { it.imageUrl }
        )
        assertEquals(listOf(firstPage, secondPage), pages.map { it.referer })
        assertEquals(listOf(firstPage, secondPage), transport.requestedUrls)
    }

    @Test
    fun rejectsChapterAndImagePaginationLoops() = runBlocking {
        val chapterConfig = sourceJson.replace(
            "\"url\": \"@href\"\n  },",
            "\"url\": \"@href\",\n            \"nextPageUrl\": \"a.next@href\"\n          },"
        )
        val source = SourceDescriptor(
            id = "native-manga-pagination-loop",
            name = "Fixture Manga",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = chapterConfig,
            enabled = false
        )
        val chapterUrl = "https://manga.example.test/manga/1/chapters"
        val chapterFailure = runCatching {
            MangaCssSourceEngine(
                FakeTransport(
                    mapOf(
                        chapterUrl to """
                            <div class="chapter-list"><a href="/manga/1/chapter/1">Chapter 1</a></div>
                            <a class="next" href="$chapterUrl">Next</a>
                        """.trimIndent()
                    )
                )
            ).loadChapters(
                source,
                MangaDetail(source.id, "Cat Manga", null, null, chapterUrl)
            )
        }.exceptionOrNull()
        assertTrue(chapterFailure is MangaSourceException)
        assertTrue(chapterFailure?.message.orEmpty().contains("循环"))

        val imageConfig = sourceJson.replace(
            "\"imageUrl\": \"@data-src\"",
            "\"imageUrl\": \"@data-src\",\n            \"nextPageUrl\": \"a.next@href\""
        )
        val imageSource = source.copy(rawConfiguration = imageConfig)
        val imageFailure = runCatching {
            MangaCssSourceEngine(
                FakeTransport(
                    mapOf(
                        chapterUrl to """
                            <div class="reader-page"><img data-src="/images/1.jpg"></div>
                            <a class="next" href="$chapterUrl">Next</a>
                        """.trimIndent()
                    )
                )
            ).loadPages(imageSource, MangaChapter("Chapter 1", chapterUrl, 0))
        }.exceptionOrNull()
        assertTrue(imageFailure is MangaSourceException)
        assertTrue(imageFailure?.message.orEmpty().contains("循环"))
    }

    @Test
    fun refusesLegadoSourceJsonInsteadOfGuessingItsRules() = runBlocking {
        val source = SourceDescriptor(
            id = "wrong-format",
            name = "Legado-shaped input",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = """{"bookSourceUrl":"https://manga.example.test/","ruleSearch":{}}""",
            enabled = false
        )

        val failure = runCatching {
            MangaCssSourceEngine(FakeTransport(emptyMap()))
                .search(source, MangaSearchRequest("test"))
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException || failure is MangaSourceException)
        assertTrue(failure?.message.orEmpty().contains("椿阅原生漫画来源配置"))
    }

    @Test
    fun rejectsScriptRulesAndNonHttpImageUrls() = runBlocking {
        val scriptConfig = sourceJson.replace(
            """.title@text""",
            """@js:throw new Error('no')"""
        )
        val scriptSource = SourceDescriptor(
            id = "script",
            name = "Script fixture",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = scriptConfig,
            enabled = false
        )
        val engine = MangaCssSourceEngine(
            FakeTransport(mapOf(
                "https://manga.example.test/search?q=test&page=1" to
                    """<div class="comic-card"><a class="detail" href="/m/1">Open</a></div>"""
            ))
        )
        val scriptFailure = runCatching {
            engine.search(scriptSource, MangaSearchRequest("test"))
        }.exceptionOrNull()
        assertTrue(scriptFailure is MangaSourceException)
        assertTrue(scriptFailure?.message.orEmpty().contains("不执行 JavaScript"))

        val invalidUrlConfig = sourceJson.replace(
            """/images/2-001.jpg""",
            """javascript:alert(1)"""
        )
        val invalidUrlSource = scriptSource.copy(rawConfiguration = invalidUrlConfig)
        val urlFailure = runCatching {
            MangaCssSourceEngine(
                FakeTransport(mapOf(
                    "https://manga.example.test/manga/1/chapter/2" to
                        """<div class="reader-page"><img data-src="javascript:alert(1)"></div>"""
                ))
            ).loadPages(
                invalidUrlSource,
                MangaChapter("Chapter 2", "https://manga.example.test/manga/1/chapter/2", 0)
            )
        }.exceptionOrNull()
        assertTrue(urlFailure is MangaSourceException)
    }

    @Test
    fun fetchesBoundedImageWithSourceHeadersAndReferer() = runBlocking {
        val imageBytes = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 0x00)
        val imageTransport = FakeImageTransport(imageBytes)
        val engine = MangaCssSourceEngine(
            transport = FakeTransport(emptyMap()),
            imageTransport = imageTransport
        )
        val source = SourceDescriptor(
            id = "image-fetch",
            name = "Image fetch fixture",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = sourceJson,
            enabled = false
        )
        val page = MangaPageRef(
            pageNumber = 0,
            imageUrl = "https://cdn.example.test/page-1.jpg",
            referer = "https://manga.example.test/chapter/1"
        )

        val result = engine.fetchImage(source, page)

        assertTrue(result.contentEquals(imageBytes))
        assertEquals("native-manga", imageTransport.lastHeaders["X-Reader-Test"])
        assertEquals("https://manga.example.test/chapter/1", imageTransport.lastHeaders["Referer"])
    }

    @Test
    fun rejectsHtmlReturnedFromImageEndpoint() = runBlocking {
        val engine = MangaCssSourceEngine(
            transport = FakeTransport(emptyMap()),
            imageTransport = FakeImageTransport("<html>blocked</html>".encodeToByteArray())
        )
        val source = SourceDescriptor(
            id = "bad-image",
            name = "Bad image fixture",
            baseUrl = "https://manga.example.test/",
            rawConfiguration = sourceJson,
            enabled = false
        )
        val failure = runCatching {
            engine.fetchImage(
                source,
                MangaPageRef(0, "https://cdn.example.test/page-1.jpg")
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure?.message.orEmpty().contains("不是受支持的图片格式"))
    }

    private class FakeImageTransport(
        private val bytes: ByteArray
    ) : MangaImageTransport {
        var lastHeaders: Map<String, String> = emptyMap()

        override suspend fun get(url: String, headers: Map<String, String>): ByteArray {
            lastHeaders = headers
            return bytes
        }
    }

    private class FakeTransport(
        private val pages: Map<String, String>
    ) : MangaHtmlTransport {
        val requestedUrls = mutableListOf<String>()

        override suspend fun get(url: String, headers: Map<String, String>): String {
            requestedUrls += url
            return pages[url] ?: error("No manga fixture for $url")
        }
    }
}
