package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegadoNovelSourceEngineTest {

    private val sourceJson = """
        {
          "bookSourceName": "Fixture Novel",
          "bookSourceUrl": "https://example.test/",
          "searchUrl": "https://example.test/search?q={{key}}&page={{page}}",
          "header": {"X-Test": "reader-next"},
          "ruleSearch": {
            "bookList": "div.book",
            "name": "h2 a@text",
            "author": ".author@text",
            "bookUrl": "h2 a@href",
            "coverUrl": "img.cover@src",
            "lastChapter": ".latest@text"
          },
          "ruleBookInfo": {
            "name": "h1@text",
            "author": ".detail-author@text",
            "intro": ".intro@text",
            "coverUrl": "img.detail-cover@src",
            "tocUrl": "a.toc@href"
          },
          "ruleToc": {
            "chapterList": "ul.chapters li",
            "chapterName": "a@text",
            "chapterUrl": "a@href"
          },
          "ruleContent": {
            "content": "#content@text",
            "preContentUrl": "a.prev@href"
          }
        }
    """.trimIndent()

    @Test
    fun supportsSearchDetailChapterListAndContentFlow() = runBlocking {
        val pages = mapOf(
            "https://example.test/search?q=Moon+Light&page=1" to """
                <div class="book">
                  <h2><a href="/book/1">Moon Light</a></h2>
                  <span class="author">A. Writer</span>
                  <img class="cover" src="/covers/1.jpg">
                  <span class="latest">Chapter 12</span>
                </div>
            """.trimIndent(),
            "https://example.test/book/1" to """
                <h1>Moon Light</h1>
                <span class="detail-author">A. Writer</span>
                <div class="intro">A short description.</div>
                <img class="detail-cover" src="/covers/1.jpg">
                <a class="toc" href="/toc/1">TOC</a>
            """.trimIndent(),
            "https://example.test/toc/1" to """
                <ul class="chapters">
                  <li><a href="/chapter/1">Chapter 1</a></li>
                  <li><a href="/chapter/2">Chapter 2</a></li>
                </ul>
            """.trimIndent(),
            "https://example.test/chapter/1" to """
                <div id="content">
                  <p>First paragraph.</p>
                  <p>Second paragraph.</p>
                </div>
            """.trimIndent()
        )
        val transport = FakeTransport(pages)
        val engine = LegadoNovelSourceEngine(transport)
        val source = SourceDescriptor(
            id = "fixture",
            name = "Fixture Novel",
            baseUrl = "https://example.test/",
            rawConfiguration = sourceJson,
            enabled = true
        )

        val results = engine.search(source, NovelSearchRequest("Moon Light"))
        assertEquals(1, results.size)
        assertEquals("Moon Light", results.single().title)
        assertEquals("A. Writer", results.single().author)
        assertEquals("https://example.test/book/1", results.single().detailUrl)
        assertEquals("https://example.test/covers/1.jpg", results.single().coverUrl)

        val detail = engine.loadDetail(source, results.single().detailUrl)
        assertEquals("Moon Light", detail.title)
        assertEquals("A. Writer", detail.author)
        assertEquals("A short description.", detail.description)
        assertEquals("https://example.test/toc/1", detail.chapterIndexUrl)

        val chapters = engine.loadChapters(source, detail)
        assertEquals(2, chapters.size)
        assertEquals("Chapter 1", chapters.first().title)
        assertEquals("https://example.test/chapter/1", chapters.first().url)

        val content = engine.loadContent(source, chapters.first())
        assertEquals("First paragraph.\nSecond paragraph.", content.text)
        assertEquals(1, content.pagesLoaded)
        assertEquals(null, content.nextPageUrl)
    }

    @Test
    fun supportsLegadoClassTagIndexRegexAndJoinRules() = runBlocking {
        val source = SourceDescriptor(
            id = "grammar",
            name = "Grammar fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = """
                {
                  "bookSourceName": "Grammar fixture",
                  "bookSourceUrl": "https://example.test/",
                  "searchUrl": "/search?q={{key}}",
                  "ruleSearch": {
                    "bookList": "class.results@tag.li",
                    "name": "class.title@text##\\s+\\(.*?\\)",
                    "author": "class.author@text&&class.translator@text",
                    "bookUrl": "class.link@href||@js:throw new Error('fallback')",
                    "coverUrl": "tag.img.0@src"
                  }
                }
            """.trimIndent(),
            enabled = false
        )
        val transport = FakeTransport(
            mapOf(
                "https://example.test/search?q=Novel" to """
                    <ul class="results">
                      <li>
                        <span class="title">A Novel (web edition)</span>
                        <span class="author">Writer</span>
                        <span class="translator">Translator</span>
                        <a class="link" href="/book/9">Open</a>
                        <img src="/cover/9.jpg">
                      </li>
                    </ul>
                """.trimIndent()
            )
        )

        val results = LegadoNovelSourceEngine(transport)
            .search(source, NovelSearchRequest("Novel"))

        assertEquals(1, results.size)
        assertEquals("A Novel", results.single().title)
        assertEquals("Writer\nTranslator", results.single().author)
        assertEquals("https://example.test/book/9", results.single().detailUrl)
        assertEquals("https://example.test/cover/9.jpg", results.single().coverUrl)
    }

    @Test
    fun followsBoundedTocPaginationAndStopsAtLastPage() = runBlocking {
        val source = SourceDescriptor(
            id = "toc-pages",
            name = "TOC pages fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = """
                {
                  "bookSourceName": "TOC pages fixture",
                  "bookSourceUrl": "https://example.test/",
                  "ruleToc": {
                    "chapterList": "ul.chapters@tag.li",
                    "chapterName": "a@text",
                    "chapterUrl": "a@href",
                    "nextTocUrl": "a.next-page@href"
                  }
                }
            """.trimIndent(),
            enabled = false
        )
        val detail = NovelDetail(
            sourceId = source.id,
            title = "Paged novel",
            author = null,
            description = null,
            coverUrl = null,
            chapterIndexUrl = "https://example.test/toc"
        )
        val transport = FakeTransport(
            mapOf(
                "https://example.test/toc" to """
                    <ul class="chapters">
                      <li><a href="/chapter/1">Chapter 1</a></li>
                      <li><a href="/chapter/2">Chapter 2</a></li>
                    </ul>
                    <a class="next-page" href="/toc?page=2">Next</a>
                """.trimIndent(),
                "https://example.test/toc?page=2" to """
                    <ul class="chapters">
                      <li><a href="/chapter/3">Chapter 3</a></li>
                    </ul>
                """.trimIndent()
            )
        )

        val chapters = LegadoNovelSourceEngine(transport).loadChapters(source, detail)

        assertEquals(3, chapters.size)
        assertEquals("Chapter 3", chapters.last().title)
        assertEquals("https://example.test/chapter/3", chapters.last().url)
    }

    @Test
    fun supportsCssPrefixedCurrentNodeAttributeRules() = runBlocking {
        val source = SourceDescriptor(
            id = "css-current-node",
            name = "CSS current node fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = """
                {
                  "bookSourceName": "CSS current node fixture",
                  "bookSourceUrl": "https://example.test/",
                  "searchUrl": "/search?q={{key}}",
                  "ruleSearch": {
                    "bookList": "@css:a.result",
                    "name": "@css:@text",
                    "bookUrl": "@css:@href"
                  }
                }
            """.trimIndent(),
            enabled = false
        )
        val transport = FakeTransport(
            mapOf(
                "https://example.test/search?q=Book" to
                    """<a class="result" href="/book/4">Book Four</a>"""
            )
        )

        val result = LegadoNovelSourceEngine(transport)
            .search(source, NovelSearchRequest("Book"))
            .single()

        assertEquals("Book Four", result.title)
        assertEquals("https://example.test/book/4", result.detailUrl)
    }

    @Test
    fun loadsMultiPageChapterContentAndStopsWhenPaginationCycles() = runBlocking {
        val source = SourceDescriptor(
            id = "content-pages",
            name = "Content pages fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = """
                {
                  "bookSourceName": "Content pages fixture",
                  "bookSourceUrl": "https://example.test/",
                  "ruleContent": {
                    "content": "#content@text",
                    "nextContentUrl": "a.next@href",
                    "preContentUrl": "a.prev@href"
                  }
                }
            """.trimIndent(),
            enabled = false
        )
        val chapter = NovelChapter(
            title = "Paged chapter",
            url = "https://example.test/chapter/1",
            order = 0
        )
        val transport = FakeTransport(
            mapOf(
                "https://example.test/chapter/1" to """
                    <div id="content">
                      <p>Part one.</p>
                      <p>Part two.</p>
                    </div>
                    <a class="prev" href="/chapter/0?page=2">Previous page</a>
                    <a class="next" href="/chapter/1?page=2">Next page</a>
                """.trimIndent(),
                "https://example.test/chapter/1?page=2" to """
                    <div id="content">
                      <p>Part three.</p>
                    </div>
                    <a class="next" href="/chapter/1">Loop back</a>
                """.trimIndent()
            )
        )

        val content = LegadoNovelSourceEngine(transport).loadContent(source, chapter)

        assertEquals("Part one.\nPart two.\n\nPart three.", content.text)
        assertEquals(2, content.pagesLoaded)
        assertEquals("https://example.test/chapter/0?page=2", content.previousPageUrl)
        assertEquals(null, content.nextPageUrl)
        assertTrue(content.isTruncated)
    }

    @Test
    fun identicalPageTextAtDifferentUrlsIsNotAppendedAndMarksTruncation() = runBlocking {
        val source = SourceDescriptor(
            id = "duplicate-content",
            name = "Duplicate page fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = sourceJson.replace(
                "\"preContentUrl\": \"a.prev@href\"",
                "\"nextContentUrl\": \"a.next@href\""
            ),
            enabled = false
        )
        val transport = FakeTransport(mapOf(
            "https://example.test/chapter/1" to
                "<div id='content'>First page.</div><a class='next' href='/chapter/1?page=2'>Next</a>",
            "https://example.test/chapter/1?page=2" to "<div id='content'>First page.</div>"
        ))
        val content = LegadoNovelSourceEngine(transport).loadContent(
            source, NovelChapter("Repeated page", "https://example.test/chapter/1", 0)
        )
        assertEquals("First page.", content.text)
        assertEquals(1, content.pagesLoaded)
        assertTrue(content.isTruncated)
    }

    @Test
    fun capsContentPaginationAtTwentyPagesAndReportsTruncation() = runBlocking {
        val source = SourceDescriptor(
            id = "content-limit",
            name = "Content limit fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = """
                {
                  "bookSourceName": "Content limit fixture",
                  "bookSourceUrl": "https://example.test/",
                  "ruleContent": {
                    "content": "#content@text",
                    "nextContentUrl": "a.next@href"
                  }
                }
            """.trimIndent(),
            enabled = false
        )
        val pages = (1..21).associate { index ->
            val next = if (index < 21) {
                "<a class=\"next\" href=\"/chapter/1?page=" + (index + 1) + "\">Next</a>"
            } else {
                ""
            }
            "https://example.test/chapter/1?page=" + index to
                "<div id=\"content\"><p>Page " + index + ".</p></div>" + next
        } + (
            "https://example.test/chapter/1" to
                "<div id=\"content\"><p>Page 0.</p></div><a class=\"next\" href=\"/chapter/1?page=2\">Next</a>"
        )
        val chapter = NovelChapter(
            title = "Long chapter",
            url = "https://example.test/chapter/1?page=1",
            order = 0
        )

        val content = LegadoNovelSourceEngine(FakeTransport(pages)).loadContent(source, chapter)

        assertEquals(20, content.pagesLoaded)
        assertTrue(content.isTruncated)
        assertEquals("https://example.test/chapter/1?page=21", content.nextPageUrl)
        assertTrue(content.text.contains("Page 20."))
        assertTrue(!content.text.contains("Page 21."))
    }

    @Test
    fun rejectsJavascriptRulesInsteadOfExecutingImportedCode() = runBlocking {
        val source = SourceDescriptor(
            id = "unsafe",
            name = "Unsafe fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = """
                {
                  "bookSourceName":"Unsafe fixture",
                  "bookSourceUrl":"https://example.test/",
                  "searchUrl":"https://example.test/search?q={{key}}",
                  "ruleSearch":{"bookList":"@js:throw new Error('no')","name":"h1@text","bookUrl":"a@href"}
                }
            """.trimIndent(),
            enabled = false
        )
        val engine = LegadoNovelSourceEngine(
            FakeTransport(mapOf("https://example.test/search?q=test" to "<html></html>"))
        )
        val failure = runCatching {
            engine.search(source, NovelSearchRequest("test"))
        }.exceptionOrNull()

        assertTrue(failure is LegadoSourceException)
        assertTrue(failure?.message.orEmpty().contains("JavaScript"))
    }

    @Test
    fun rejectsPostSearchRuleWithExplicitMessage() = runBlocking {
        val source = SourceDescriptor(
            id = "post",
            name = "POST fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = """
                {"bookSourceName":"POST fixture","bookSourceUrl":"https://example.test/","searchUrl":"@post:https://example.test/search"}
            """.trimIndent(),
            enabled = false
        )
        val engine = LegadoNovelSourceEngine(FakeTransport(emptyMap()))
        val failure = runCatching {
            engine.search(source, NovelSearchRequest("test"))
        }.exceptionOrNull()

        assertTrue(failure is LegadoSourceException)
        assertTrue(failure?.message.orEmpty().contains("POST"))
    }

    @Test
    fun supportsStaticPostJsonSearchAndGbkEncoding() = runBlocking {
        val source = SourceDescriptor(
            id = "json-post",
            name = "JSON POST fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = """
                {
                  "bookSourceName": "JSON POST fixture",
                  "bookSourceUrl": "https://example.test/",
                  "searchUrl": "/search?q={{key}},{\"method\":\"POST\",\"body\":\"q={{key}}&page={{page}}\",\"charset\":\"GBK\"}",
                  "ruleSearch": {
                    "bookList": "$.novels",
                    "name": "$.title",
                    "author": "$.author",
                    "bookUrl": "https://example.test/book/{{$.id}}",
                    "coverUrl": "/cover/{{$.id}}"
                  }
                }
            """.trimIndent(),
            enabled = false
        )
        val transport = PostFakeTransport(
            """{"novels":[{"id":7,"title":"测试书","author":"作者"}]}"""
        )
        val result = LegadoNovelSourceEngine(transport)
            .search(source, NovelSearchRequest("测试", page = 2))
            .single()

        assertEquals("测试书", result.title)
        assertEquals("作者", result.author)
        assertEquals("https://example.test/book/7", result.detailUrl)
        assertEquals("https://example.test/cover/7", result.coverUrl)
        assertEquals("https://example.test/search?q=%B2%E2%CA%D4", transport.url)
        assertEquals("q=%B2%E2%CA%D4&page=2", transport.body)
        assertEquals("GBK", transport.charsetName)
        assertEquals("application/x-www-form-urlencoded; charset=GBK", transport.contentType)
    }

    @Test
    fun jsonRelativeUrlsCharsetAndChapterOrderingRemainCorrectAcrossStages() = runBlocking {
        val source = SourceDescriptor(
            id = "json-flow", name = "JSON flow", baseUrl = "https://example.test/",
            rawConfiguration = """
                {
                  "bookSourceUrl": "https://example.test/",
                  "searchUrl": "/api/search?q={{key}},{\"charset\":\"GBK\"}",
                  "ruleSearch": {"bookList":"$.books","name":"$.name","bookUrl":"$.url"},
                  "ruleBookInfo": {"name":"$.name","tocUrl":"$.toc"},
                  "ruleToc": {"chapterList":"$.chapters","chapterName":"$.title","chapterUrl":"$.url"},
                  "ruleContent": {"content":"$.text","nextContentUrl":"$.next"}
                }
            """.trimIndent(), enabled = false
        )
        val pages = mapOf(
            "https://example.test/api/search?q=book" to """{"books":[{"name":"Book","url":"book/1"}]}""",
            "https://example.test/api/book/1" to """{"name":"Book","toc":"toc"}""",
            "https://example.test/api/book/toc" to """{"chapters":[{"title":"One","url":"ch/1"},{"title":"Two","url":"ch/2"}]}""",
            "https://example.test/api/book/ch/1" to """{"text":"第一段","next":"?page=2"}""",
            "https://example.test/api/book/ch/1?page=2" to """{"text":"第二段"}"""
        )
        val charsets = mutableListOf<String?>()
        val transport = object : LegadoHtmlTransport {
            override suspend fun get(url: String, headers: Map<String, String>): String = error("Missing charset")
            override suspend fun get(url: String, headers: Map<String, String>, charsetName: String?): String {
                charsets += charsetName
                return pages.getValue(url)
            }
        }
        val engine = LegadoNovelSourceEngine(transport)
        val hit = engine.search(source, NovelSearchRequest("book")).single()
        val detail = engine.loadDetail(source, hit.detailUrl)
        val chapters = engine.loadChapters(source, detail)
        assertEquals(listOf(0, 1), chapters.map { it.order })
        val content = engine.loadContent(source, chapters.first())
        assertEquals("第一段\n\n第二段", content.text)
        assertEquals(2, content.pagesLoaded)
        assertEquals(List(5) { "GBK" }, charsets)
    }

    @Test
    fun responseLimitRejectsUnknownLengthWithoutReadingEntireBody() {
        val input = java.io.ByteArrayInputStream(ByteArray(4096))
        val result = runCatching { readBoundedNovelResponse(input, 16) }
        assertTrue(result.exceptionOrNull() is LegadoSourceException)
        assertEquals(4096 - 17, input.available())
        assertEquals(16, readBoundedNovelResponse(java.io.ByteArrayInputStream(ByteArray(16)), 16).size)
    }

    @Test
    fun testRunsSearchDetailTocAndContentWhenCheckKeywordIsDeclared() = runBlocking {
        val acceptanceJson = sourceJson.replace(
            "\"lastChapter\": \".latest@text\"",
            "\"lastChapter\": \".latest@text\", \"checkKeyWord\": \"Moon Light\""
        )
        val source = SourceDescriptor(
            id = "acceptance",
            name = "Acceptance fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = acceptanceJson,
            enabled = false
        )
        val transport = FakeTransport(
            mapOf(
                "https://example.test/" to "<html>Home</html>",
                "https://example.test/search?q=Moon+Light&page=1" to """
                    <div class="book">
                      <h2><a href="/book/1">Moon Light</a></h2>
                      <span class="author">A. Writer</span>
                      <img class="cover" src="/covers/1.jpg">
                      <span class="latest">Chapter 12</span>
                    </div>
                """.trimIndent(),
                "https://example.test/book/1" to """
                    <h1>Moon Light</h1>
                    <span class="detail-author">A. Writer</span>
                    <div class="intro">A short description.</div>
                    <img class="detail-cover" src="/covers/1.jpg">
                    <a class="toc" href="/toc/1">TOC</a>
                """.trimIndent(),
                "https://example.test/toc/1" to """
                    <ul class="chapters"><li><a href="/chapter/1">Chapter 1</a></li></ul>
                """.trimIndent(),
                "https://example.test/chapter/1" to """
                    <div id="content"><p>${"The travelers crossed the mountain at dawn and followed the river toward the old village. ".repeat(3)}</p></div>
                """.trimIndent()
            )
        )

        val report = LegadoNovelSourceEngine(transport).test(source)

        assertEquals(SourceVerification.CONTENT_PASSED, report.verification)
        assertEquals("CONTENT", report.stage)
        assertTrue(report.safeMessage.contains("完整链路通过"))
        assertEquals(
            listOf(
                "https://example.test/",
                "https://example.test/search?q=Moon+Light&page=1",
                "https://example.test/book/1",
                "https://example.test/toc/1",
                "https://example.test/chapter/1"
            ),
            transport.requestedUrls
        )
    }


    @Test
    fun testSkipsAnInaccessibleFirstChapterAndAcceptsTwoConsecutiveReadableChapters() = runBlocking {
        val acceptanceJson = sourceJson.replace(
            "\"lastChapter\": \".latest@text\"",
            "\"lastChapter\": \".latest@text\", \"checkKeyWord\": \"Moon Light\""
        )
        val source = SourceDescriptor(
            id = "acceptance",
            name = "Acceptance fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = acceptanceJson,
            enabled = false
        )
        val transport = FakeTransport(
            mapOf(
                "https://example.test/" to "<html>Home</html>",
                "https://example.test/search?q=Moon+Light&page=1" to """
                    <div class="book">
                      <h2><a href="/book/1">Moon Light</a></h2>
                      <span class="author">A. Writer</span>
                      <img class="cover" src="/covers/1.jpg">
                      <span class="latest">Chapter 12</span>
                    </div>
                """.trimIndent(),
                "https://example.test/book/1" to """
                    <h1>Moon Light</h1>
                    <span class="detail-author">A. Writer</span>
                    <div class="intro">A short description.</div>
                    <img class="detail-cover" src="/covers/1.jpg">
                    <a class="toc" href="/toc/1">TOC</a>
                """.trimIndent(),
                "https://example.test/toc/1" to """
                    <ul class="chapters">
                      <li><a href="/chapter/1">Chapter 1</a></li>
                      <li><a href="/chapter/2">Chapter 2</a></li>
                      <li><a href="/chapter/3">Chapter 3</a></li>
                    </ul>
                """.trimIndent(),
                "https://example.test/chapter/1" to """<div id="content">請先登入後閱讀本章。</div>""",
                "https://example.test/chapter/2" to """
                    <div id="content"><p>${"The lanterns along the narrow road were glowing in the rain. The travelers stopped to rest beside a quiet courtyard. ".repeat(3)}</p></div>
                """.trimIndent(),
                "https://example.test/chapter/3" to """
                    <div id="content"><p>${"Beyond the river, a gardener opened a wooden gate and welcomed the visitors into a warm kitchen. ".repeat(3)}</p></div>
                """.trimIndent()
            )
        )

        val report = LegadoNovelSourceEngine(transport).test(source)

        assertEquals(SourceVerification.CONTENT_PASSED, report.verification)
        assertEquals("CONTENT", report.stage)
        assertTrue(report.safeMessage.contains("第 2 章起连续 2 章"))
        assertEquals(
            listOf(
                "https://example.test/",
                "https://example.test/search?q=Moon+Light&page=1",
                "https://example.test/book/1",
                "https://example.test/toc/1",
                "https://example.test/chapter/1",
                "https://example.test/chapter/2",
                "https://example.test/chapter/3"
            ),
            transport.requestedUrls
        )
    }

    @Test
    fun verificationFallsBackToSecondDistinctWorkWithoutTryingThird() = runBlocking {
        val acceptanceJson = sourceJson.replace(
            "\"lastChapter\": \".latest@text\"",
            "\"lastChapter\": \".latest@text\", \"checkKeyWord\": \"Moon Light\""
        )
        val source = SourceDescriptor("multi-work", "Fixture", "https://example.test/", acceptanceJson, false)
        val transport = FakeTransport(mapOf(
            "https://example.test/" to "<html>Home</html>",
            "https://example.test/search?q=Moon+Light&page=1" to """
                <div class="book"><h2><a href="/book/1">First</a></h2></div>
                <div class="book"><h2><a href="/book/1">Duplicate</a></h2></div>
                <div class="book"><h2><a href="/book/2">Second</a></h2></div>
                <div class="book"><h2><a href="/book/3">Third</a></h2></div>
            """.trimIndent(),
            "https://example.test/book/1" to "<h1>First</h1><a class='toc' href='/toc/1'>TOC</a>",
            "https://example.test/toc/1" to "<ul class='chapters'><li><a href='/chapter/1'>Chapter 1</a></li></ul>",
            "https://example.test/chapter/1" to "<div id='content'>請先登入後閱讀本章。</div>",
            "https://example.test/book/2" to "<h1>Second</h1><a class='toc' href='/toc/2'>TOC</a>",
            "https://example.test/toc/2" to """
                <ul class="chapters"><li><a href="/chapter/2">Chapter 1</a></li>
                <li><a href="/chapter/3">Chapter 2</a></li></ul>
            """.trimIndent(),
            "https://example.test/chapter/2" to "<div id='content'>${"The travelers walked along the river and arrived at the old stone bridge before sunset. ".repeat(3)}</div>",
            "https://example.test/chapter/3" to "<div id='content'>${"The gardener opened the gate and invited the visitors into the kitchen for a warm meal. ".repeat(3)}</div>"
        ))
        val report = LegadoNovelSourceEngine(transport).test(source)
        assertEquals(SourceVerification.CONTENT_PASSED, report.verification)
        assertTrue(report.safeMessage.contains("第 2 部作品"))
        assertTrue(report.safeMessage.contains("连续 2 章"))
        assertEquals(1, transport.requestedUrls.count { it == "https://example.test/book/1" })
        assertTrue("https://example.test/book/3" !in transport.requestedUrls)
    }

    @Test
    fun bilinovelNativePublicPaginationReadsSameChapterWithoutExecutingImportedScript() = runBlocking {
        val base = "https://www.bilinovel.com"
        val source = SourceDescriptor(
            id = "bilinovel-public-fixture", name = "Fixture", baseUrl = base,
            rawConfiguration = """
                {"bookSourceUrl":"$base","ruleContent":{"content":"@js: throw new Error('must not run')",
                "nextContentUrl":"@js: throw new Error('must not run')"}}
            """.trimIndent(), enabled = false
        )
        val transport = FakeTransport(mapOf(
            "$base/novel/1/123.html" to """
                <div id="acontent"><p>第一部分。</p></div>
                <script>var data={chapterid:'123',url_next:'123_2.html'};</script>
            """.trimIndent(),
            "$base/novel/1/123_2.html" to """
                <div id="acontent"><p>第二部分。</p></div>
                <script>var data={chapterid:'123',url_next:'124.html'};</script>
            """.trimIndent()
        ))
        val content = LegadoNovelSourceEngine(transport).loadContent(
            source, NovelChapter("Fixture chapter", "$base/novel/1/123.html", 0)
        )
        assertEquals("第一部分。\n\n第二部分。", content.text)
        assertEquals(2, content.pagesLoaded)
        assertTrue(!content.isTruncated)
        assertEquals(listOf("$base/novel/1/123.html", "$base/novel/1/123_2.html"), transport.requestedUrls)
    }


    @Test
    fun rejectsLongPartialChapterDespiteSubstantiveProseAndStopsPagination() = runBlocking {
        val base = "https://www.bilinovel.com"
        val source = SourceDescriptor("partial-fixture", "Fixture", base,
            """{"bookSourceUrl":"$base","ruleContent":{"content":"#acontent@text",
                "nextContentUrl":"@js: unsupported"}}""", false)
        val prose = "夜色渐渐深了，旅人沿着河岸慢慢走向前方的小村庄。".repeat(15)
        val transport = FakeTransport(mapOf(
            "$base/novel/1/123.html" to """
                <div id="acontent"><p>$prose</p><p>……（內容加載失敗，請重新整理）</p></div>
                <script>var data={chapterid:'123',url_next:'123_2.html'};</script>
            """.trimIndent()
        ))
        val content = LegadoNovelSourceEngine(transport).loadContent(
            source, NovelChapter("Fixture", "$base/novel/1/123.html", 0)
        )
        assertTrue(NovelContentAcceptance.meaningfulCharacters(content.text) > 120)
        assertTrue(content.isTruncated)
        assertEquals(null, content.nextPageUrl)
        assertTrue(NovelContentAcceptance.rejectionReason(content.text) != null)
        assertEquals(listOf("$base/novel/1/123.html"), transport.requestedUrls)
    }

    @Test
    fun incompleteNoticeDetectionDoesNotRejectOrdinaryNarrative() {
        val prose = "旅人向村庄前进。".repeat(40)
        listOf("（內容加載失敗）", "【正文加载失败，请重试】", "内容加载失败。请刷新",
            "（内容载入失败，请重试）").forEach {
            assertTrue(NovelContentAcceptance.hasIncompleteNotice(prose + "\n" + it))
            assertTrue(NovelContentAcceptance.rejectionReason(prose + "\n" + it) != null)
        }
        assertTrue(!NovelContentAcceptance.hasIncompleteNotice(
            prose + "他低声说：系统提示内容加载失败，但还是继续走了。"))
        assertEquals(null, NovelContentAcceptance.rejectionReason(prose))
    }


    @Test
    fun lkPublicReaderExtractsOnlyUniqueBodyAndPreservesParagraphs() = runBlocking {
        val base = "https://www.lightnovel.fun"
        val url = "$base/reader/1043/20"
        val source = SourceDescriptor("lk-public", "Fixture", base, """{"bookSourceUrl":"$base"}""", false)
        val chapter = NovelChapter("第一章", url, 0)
        val transport = FakeTransport(mapOf(url to """
            <main><div class="reader-body"><h1>第一章</h1>
            <div class="reader-text"><p>第一段。</p><p>第二段。</p><script>not prose</script></div>
            </div><div class="reader-comments"><p>不应混入正文的评论。</p></div></main>
        """.trimIndent()))
        val result = LegadoNovelSourceEngine(transport).loadContent(source, chapter)
        assertEquals("第一段。\n第二段。", result.text)
        assertTrue(!result.isTruncated)
        assertEquals(listOf(url), transport.requestedUrls)
        for (body in listOf(
            "<div class='reader-text'>请先登录后阅读。</div>",
            "<div class='reader-text'></div>",
            "<div class='reader-text'>一</div><div class='reader-text'>二</div>",
            "<div class='reader-comments'>只有评论。</div>"
        )) {
            val engine = LegadoNovelSourceEngine(FakeTransport(mapOf(url to body)))
            assertTrue(runCatching { engine.loadContent(source, chapter) }.isFailure)
        }
        val partial = LegadoNovelSourceEngine(FakeTransport(mapOf(url to
            "<div class='reader-text'><p>部分正文。</p><p>（內容加載失敗）</p></div>")))
            .loadContent(source, chapter)
        assertTrue(partial.isTruncated)
        val locked = FakeTransport(emptyMap())
        assertTrue(runCatching { LegadoNovelSourceEngine(locked).loadContent(source, chapter.copy(locked = true)) }.isFailure)
        assertTrue(locked.requestedUrls.isEmpty())
    }

    @Test
    fun supportsEsjForumContentSelectorsAndHtmlExtraction() = runBlocking {
        val source = SourceDescriptor(
            id = "esj-content",
            name = "ESJ content fixture",
            baseUrl = "https://example.test/",
            rawConfiguration = sourceJson.replace(
                "\"#content@text\"",
                "\"@css:div.forum-content.mt-3,div.d_post_content.j_d_post_content@all\""
            ),
            enabled = false
        )
        val transport = FakeTransport(
            mapOf(
                "https://example.test/chapter/1" to """
                    <div class="d_post_content j_d_post_content">
                      <p>First paragraph.</p>
                      <p>Second paragraph.</p>
                    </div>
                """.trimIndent()
            )
        )

        val content = LegadoNovelSourceEngine(transport).loadContent(
            source,
            NovelChapter(
                title = "Chapter 1",
                url = "https://example.test/chapter/1",
                order = 0
            )
        )

        assertEquals("First paragraph.\nSecond paragraph.", content.text)
        assertEquals(1, content.pagesLoaded)
    }

    private class PostFakeTransport(private val response: String) : LegadoHtmlTransport {
        lateinit var url: String
        lateinit var body: String
        var charsetName: String? = null
        lateinit var contentType: String

        override suspend fun get(url: String, headers: Map<String, String>): String =
            error("Unexpected GET request")

        override suspend fun post(
            url: String,
            body: String,
            headers: Map<String, String>,
            charsetName: String?,
            contentType: String
        ): String {
            this.url = url
            this.body = body
            this.charsetName = charsetName
            this.contentType = contentType
            return response
        }
    }

    private class FakeTransport(
        private val pages: Map<String, String>
    ) : LegadoHtmlTransport {
        val requestedUrls = mutableListOf<String>()

        override suspend fun get(url: String, headers: Map<String, String>): String {
            requestedUrls += url
            return pages[url] ?: error("No fixture for $url")
        }
    }
}
