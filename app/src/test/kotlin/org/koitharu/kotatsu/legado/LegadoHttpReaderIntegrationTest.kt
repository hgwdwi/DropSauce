package org.koitharu.kotatsu.legado

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/**
 * Exercises the real reader HTTP stack against a local deterministic server.
 * No public website, credentials, or external network access is involved.
 */
class LegadoHttpReaderIntegrationTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.close()
    }

    @Test
    fun searchSendsGetAndParsesBookResult() = runBlocking {
        server.enqueue(htmlResponse())
        val reader = LegadoHttpReader(source())

        val books = reader.search("first")

        assertEquals(1, books.size)
        assertEquals("Example Novel", books.single().title)
        assertEquals(server.url("/book/1").toString(), books.single().url)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/search?q=first", request.target)
    }

    @Test
    fun configuredOriginPacesRedirectsAndSeparateReaderInstances() = runBlocking {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/landing").build())
        server.enqueue(htmlResponse())
        server.enqueue(htmlResponse())
        val firstReader = LegadoHttpReader(source(rate = "200"))
        // A second instance for the same origin cannot bypass its registered rate.
        val secondReader = LegadoHttpReader(source())
        val start = System.nanoTime()
        assertEquals(1, firstReader.search("first").size)
        assertEquals(1, secondReader.search("second").size)
        assertTrue(System.nanoTime() - start >= 400_000_000L)
        assertEquals("/search?q=first", server.takeRequest().target)
        assertEquals("/landing", server.takeRequest().target)
        assertEquals("/search?q=second", server.takeRequest().target)
    }

    @Test
    fun staticChapterTitleIsRenderedOnceAcrossPagesAndSurvivesExistingCacheFormats() = runBlocking {
        server.enqueue(MockResponse.Builder()
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .body("<div id='content'><h1 id='atitle'>Actual &amp; &lt;title&gt;</h1><p>First body.</p></div><a class='next' href='/page2'>Next</a>")
            .build())
        server.enqueue(MockResponse.Builder()
            .addHeader("Content-Type", "text/html; charset=utf-8")
            .body("<div id='content'><div><h1>Actual &amp; &lt;title&gt;</h1><p>Second body.</p><h2>Subheading</h2></div></div>")
            .build())
        val inspection = source(titleRule = "id.atitle@text", nextContentRule = "@css:a.next@href")
        val reader = LegadoHttpReader(inspection)
        val chapter = LegadoCssReader.Chapter("Directory title", server.url("/chapter").toString())
        val html = reader.content(chapter, preserveIllustrations = true)
        val document = org.jsoup.Jsoup.parseBodyFragment(html)
        assertEquals(listOf("Actual & <title>"), document.select("h1").map { it.text() })
        assertEquals("Subheading", document.select("h2").single().text())
        assertEquals(listOf("First body.", "Second body."), document.select("p").map { it.text() })
        assertEquals("Directory title", chapter.title)
        assertEquals(2, server.requestCount)
        val cacheRoot = java.nio.file.Files.createTempDirectory("rc50f-cache").toFile()
        try {
            val cache = OnlineNovelDiskCache(cacheRoot, inspection.url, inspection.original.toString())
            val bookUrl = server.url("/book").toString()
            val text = LegadoTextExtractor.extract(document.body())
            assertTrue(cache.writeDirectory(bookUrl, "Book", listOf(chapter)))
            assertTrue(cache.writeRich(bookUrl, chapter.url, html))
            assertTrue(cache.writeChapter(bookUrl, chapter.url, text))
            assertEquals(chapter.title, cache.readDirectory(bookUrl)?.chapters?.single()?.title)
            assertEquals(html, cache.readRich(bookUrl, chapter.url))
            assertEquals(text, cache.readChapter(bookUrl, chapter.url))
            val reopened = OnlineNovelMixedContent.parse(requireNotNull(cache.readRich(bookUrl, chapter.url)), chapter.url, inspection.url)
            assertEquals(text, reopened.text)
        } finally {
            cacheRoot.deleteRecursively()
        }
    }

    @Test
    fun headingOnlyChapterDoesNotPassAsReadableBody() = runBlocking {
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/html")
            .body("<div id='content'><h1 id='atitle'>Only title</h1></div>").build())
        val reader = LegadoHttpReader(source(titleRule = "id.atitle@text"))
        val chapter = LegadoCssReader.Chapter("Directory", server.url("/chapter").toString())
        assertTrue(runCatching { reader.content(chapter) }.isFailure)
    }

    @Test
    fun staticLoginLinkDoesNotPreventOrdinaryPublicSearch() = runBlocking {
        server.enqueue(htmlResponse())
        val inspection = source(loginLink = "/login")
        assertTrue(inspection.issues.toString(), inspection.supportedSubset)
        assertTrue("loginUrl" in inspection.inactiveFeatures)
        val reader = LegadoHttpReader(inspection)
        assertEquals(1, reader.search("public").size)
        assertEquals("/search?q=public", server.takeRequest().target)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun redirectToKnownLoginPathIsNotFollowed() = runBlocking {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "/login/?next=/book").build())
        val reader = LegadoHttpReader(source(loginLink = "/login"))
        val failure = runCatching { reader.search("protected") }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertTrue(failure?.message.orEmpty().contains("authentication is unsupported"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun accessDeniedIsReportedWithoutLoginRetry() = runBlocking {
        for (code in listOf(401, 403)) {
            server.enqueue(MockResponse.Builder().code(code).build())
            val reader = LegadoHttpReader(source(loginLink = "/login"))
            val failure = runCatching { reader.search("protected") }.exceptionOrNull()
            assertTrue(failure is java.io.IOException)
            assertTrue(failure?.message.orEmpty().contains("HTTP $code"))
            assertTrue(failure?.message.orEmpty().contains("authentication is unsupported"))
        }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun searchCannotDirectlyTargetTheDeclaredLoginPath() = runBlocking {
        val reader = LegadoHttpReader(source(searchUrl = "/login?q={{key}}", loginLink = "/login"))
        val failure = runCatching { reader.search("blocked") }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun responseCookieIsSentOnTheNextRequest() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "text/html; charset=utf-8")
                .addHeader("Set-Cookie", "sid=abc123; Path=/; HttpOnly")
                .body(BOOK_HTML)
                .build(),
        )
        server.enqueue(htmlResponse())
        val reader = LegadoHttpReader(source())

        reader.search("first")
        reader.search("second")

        val first = server.takeRequest()
        val second = server.takeRequest()
        assertNull(first.headers["Cookie"])
        assertEquals("sid=abc123", second.headers["Cookie"])
    }

    @Test
    fun sameOriginRedirectIsFollowed() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(302)
                .addHeader("Location", "/landing")
                .build(),
        )
        server.enqueue(htmlResponse())
        val reader = LegadoHttpReader(source())

        val books = reader.search("redirect")

        assertEquals("Example Novel", books.single().title)
        assertEquals("/search?q=redirect", server.takeRequest().target)
        assertEquals("/landing", server.takeRequest().target)
    }

    @Test
    fun post302RedirectSwitchesToGet() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(302)
                .addHeader("Location", "/results")
                .build(),
        )
        server.enqueue(htmlResponse())
        val reader = LegadoHttpReader(source("""/search,{"method":"POST","body":"q={{key}}"}"""))

        reader.search("hello")

        val post = server.takeRequest()
        val redirected = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("q=hello", post.body?.utf8())
        assertEquals("GET", redirected.method)
        assertEquals("/results", redirected.target)
    }

    @Test
    fun post307RedirectPreservesMethodAndBody() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(307)
                .addHeader("Location", "/retry")
                .build(),
        )
        server.enqueue(htmlResponse())
        val reader = LegadoHttpReader(source("""/search,{"method":"POST","body":"q={{key}}"}"""))

        reader.search("hello")

        val post = server.takeRequest()
        val redirected = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("q=hello", post.body?.utf8())
        assertEquals("POST", redirected.method)
        assertEquals("q=hello", redirected.body?.utf8())
        assertEquals("/retry", redirected.target)
    }

    @Test
    fun javaAjaxRuleFetchesRawTextAndSharesSourceCookies() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "text/html; charset=utf-8")
                .addHeader("Set-Cookie", "sid=ajax-session; Path=/; HttpOnly")
                .body(BOOK_HTML)
                .build(),
        )
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "text/plain; charset=utf-8")
                .body("Ajax Novel Title")
                .build(),
        )
        val reader = LegadoHttpReader(source(nameRule = "@js:java.ajax('/title')"))

        val books = reader.search("first")

        assertEquals("Ajax Novel Title", books.single().title)
        assertNull(server.takeRequest().headers["Cookie"])
        val ajax = server.takeRequest()
        assertEquals("/title", ajax.target)
        assertEquals("sid=ajax-session", ajax.headers["Cookie"])
    }

    @Test
    fun batchModeDisallowsRuleAjaxBeforeSecondRequest() = runBlocking {
        server.enqueue(htmlResponse())
        val reader = LegadoHttpReader(source(nameRule = "@js:java.ajax('/title')"), allowRuleAjax = false)
        assertTrue(runCatching { reader.search("term", maxResults = 20) }.isFailure)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun javaAjaxRejectsCrossOriginBeforeSecondRequest() = runBlocking {
        server.enqueue(htmlResponse())
        val reader = LegadoHttpReader(source(nameRule = "@js:java.ajax('https://other.example/title')"))

        val failure = runCatching { reader.search("blocked") }.exceptionOrNull()

        assertTrue("Expected cross-origin AJAX rejection, got $failure", failure is IllegalArgumentException)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun crossOriginRedirectIsRejectedBeforeSecondRequest() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(302)
                .addHeader("Location", "https://other.example/collect")
                .build(),
        )
        val reader = LegadoHttpReader(source())

        val failure = runCatching { reader.search("blocked") }.exceptionOrNull()

        assertTrue("Expected cross-origin redirect rejection, got $failure", failure is IllegalArgumentException)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun illustratedContentKeepsSameOriginImageAndOrder() = runBlocking {
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/html; charset=utf-8")
            .body("""<div id="content"><p>Before</p><img src="/picture.png"><p>After</p></div>""").build())
        val reader = LegadoHttpReader(source())
        val html = reader.content(LegadoCssReader.Chapter("Chapter", server.url("/chapter/1").toString()), preserveIllustrations = true)
        val body = org.jsoup.Jsoup.parseBodyFragment(html).body()
        assertEquals(listOf("p", "img", "p"), body.children().map { it.tagName() })
        assertEquals(server.url("/picture.png").toString(), body.select("img").single().attr("src"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun illustratedDownloadRejectsCrossOriginRedirectBeforeDecode() = runBlocking {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "https://other.example/a.png").build())
        val reader = LegadoHttpReader(source())
        val url = server.url("/a.png").toString()
        val chapter = org.koitharu.kotatsu.local.data.input.IllustratedNovelEpubWriter.Chapter("Chapter", """<img src="$url">""")
        val failure = runCatching { reader.downloadIllustrations(listOf(chapter)) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals(1, server.requestCount)
    }


    @Test
    fun illustratedSnapshotDownloadsOncePerUrlSharesCookiesAndEmbedsOffline() = runBlocking {
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/html; charset=utf-8")
            .addHeader("Set-Cookie", "sid=illustrated; Path=/; HttpOnly")
            .body("""<div id="content"><p>Before</p><img src="/a.png"><p>Middle</p><img src="/a.png"><img src="/b.png"><p>After</p></div>""").build())
        val png = fixturePng()
        server.enqueue(imageResponse(png))
        server.enqueue(imageResponse(png))
        var inspected = 0
        val reader = LegadoHttpReader(source(), inspectImage = { bytes ->
            assertArrayEquals(png, bytes)
            inspected++
            IllustrationBounds("image/png", 1, 1)
        })
        val html = reader.content(LegadoCssReader.Chapter("Chapter", server.url("/chapter/1").toString()), true)
        val chapters = listOf(org.koitharu.kotatsu.local.data.input.IllustratedNovelEpubWriter.Chapter("Chapter", html))
        val assets = reader.downloadIllustrations(chapters)
        assertEquals(2, inspected)
        assertEquals(2, assets.size)
        assertEquals(3, server.requestCount)
        assertEquals("/chapter/1", server.takeRequest().target)
        val first = server.takeRequest()
        val second = server.takeRequest()
        assertEquals(listOf("/a.png", "/b.png"), listOf(first.target, second.target))
        assertEquals("sid=illustrated", first.headers["Cookie"])
        assertEquals("sid=illustrated", second.headers["Cookie"])
        assertEquals("image/png,image/jpeg", first.headers["Accept"])

        val output = java.io.ByteArrayOutputStream()
        org.koitharu.kotatsu.local.data.input.IllustratedNovelEpubWriter.write("Snapshot", chapters, assets, output)
        val entries = linkedMapOf<String, ByteArray>()
        java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(output.toByteArray())).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        val imagePath = entries.keys.single { it.startsWith("EPUB/images/") }
        assertArrayEquals(png, entries.getValue(imagePath))
        val body = org.jsoup.Jsoup.parse(entries.getValue("EPUB/ch1.xhtml").toString(Charsets.UTF_8)).body()
        assertEquals(listOf("p", "img", "p", "img", "img", "p"), body.children().drop(1).map { it.tagName() })
        assertEquals(List(3) { imagePath.removePrefix("EPUB/") }, body.select("img").map { it.attr("src") })
        assertFalse(body.html().contains(server.url("/").toString()))
    }

    @Test
    fun illustratedDownloadRejectsNonImageBeforeInspectingBytes() = runBlocking {
        server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/html").body("<html>Login</html>").build())
        val reader = LegadoHttpReader(source(), inspectImage = { error("Decoder must not be called") })
        val failure = runCatching { reader.downloadIllustrations(imageChapters()) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals("Unsupported illustration type", failure?.message)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun illustratedDownloadRejectsOversizedImageBeforeInspectingBytes() = runBlocking {
        val size = org.koitharu.kotatsu.local.data.input.NovelIllustration.MAX_BYTES + 1
        server.enqueue(imageResponse(ByteArray(size)))
        val reader = LegadoHttpReader(source(), inspectImage = { error("Decoder must not be called") })
        val failure = runCatching { reader.downloadIllustrations(imageChapters()) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals("Illustration exceeds byte limit", failure?.message)
    }

    @Test
    fun illustratedDownloadRejectsDecoderMimeMismatch() = runBlocking {
        server.enqueue(imageResponse(fixturePng()))
        val reader = LegadoHttpReader(source(), inspectImage = { IllustrationBounds("image/jpeg", 1, 1) })
        val failure = runCatching { reader.downloadIllustrations(imageChapters()) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals("Illustration decoder MIME mismatch", failure?.message)
    }

    @Test
    fun illustratedDownloadRejectsInvalidDimensions() = runBlocking {
        server.enqueue(imageResponse(fixturePng()))
        val reader = LegadoHttpReader(source(), inspectImage = { IllustrationBounds("image/png", 8192, 8192) })
        val failure = runCatching { reader.downloadIllustrations(imageChapters()) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals("Invalid illustration dimensions", failure?.message)
    }

    @Test
    fun illustratedDownloadRejectsInvalidSignatureEvenWithMatchingMetadata() = runBlocking {
        server.enqueue(imageResponse(ByteArray(16)))
        val reader = LegadoHttpReader(source(), inspectImage = { IllustrationBounds("image/png", 1, 1) })
        val failure = runCatching { reader.downloadIllustrations(imageChapters()) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertEquals("PNG signature mismatch", failure?.message)
    }

    @Test
    fun illustratedDownloadFailsWholeBatchWhenLaterImageReturns404() = runBlocking {
        server.enqueue(imageResponse(fixturePng()))
        server.enqueue(MockResponse.Builder().code(404).build())
        val reader = LegadoHttpReader(source(), inspectImage = { IllustrationBounds("image/png", 1, 1) })
        val chapter = org.koitharu.kotatsu.local.data.input.IllustratedNovelEpubWriter.Chapter(
            "Chapter", """<img src="${server.url("/a.png")}"><img src="${server.url("/b.png")}">""",
        )
        val failure = runCatching { reader.downloadIllustrations(listOf(chapter)) }.exceptionOrNull()
        assertTrue(failure is java.io.IOException)
        assertEquals("Illustration HTTP 404", failure?.message)
        assertEquals(2, server.requestCount)
    }

    private fun imageChapters() = listOf(org.koitharu.kotatsu.local.data.input.IllustratedNovelEpubWriter.Chapter(
        "Chapter", """<img src="${server.url("/a.png")}">""",
    ))

    private fun fixturePng(): ByteArray = java.util.Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jf2sAAAAASUVORK5CYII=",
    )

    private fun imageResponse(bytes: ByteArray): MockResponse = MockResponse.Builder()
        .addHeader("Content-Type", "image/png")
        .body(okio.Buffer().write(bytes))
        .build()

    private fun source(
        searchUrl: String = "/search?q={{key}}",
        nameRule: String = "@css:h2@text",
        rate: String? = null,
        titleRule: String? = null,
        nextContentRule: String? = null,
        loginLink: String? = null,
    ): LegadoSourcePreflight.Inspection {
        val json = buildJsonObject {
            put("bookSourceName", "Local Mock Source")
            put("bookSourceUrl", server.url("/").toString())
            put("searchUrl", searchUrl)
            if (loginLink != null) put("loginUrl", loginLink)
            if (rate != null) put("concurrentRate", rate)
            put(
                "ruleSearch",
                buildJsonObject {
                    put("bookList", "@css:.book")
                    put("name", nameRule)
                    put("bookUrl", "@css:a@href")
                },
            )
            put(
                "ruleToc",
                buildJsonObject {
                    put("chapterList", "@css:.chapter")
                    put("chapterName", "@css:a@text")
                    put("chapterUrl", "@css:a@href")
                },
            )
            put("ruleContent", buildJsonObject {
                put("content", "@css:#content@html")
                if (titleRule != null) put("title", titleRule)
                if (nextContentRule != null) put("nextContentUrl", nextContentRule)
            })
        }
        return LegadoSourcePreflight.inspect(json.toString()).single()
    }

    private fun htmlResponse(): MockResponse = MockResponse.Builder()
        .addHeader("Content-Type", "text/html; charset=utf-8")
        .body(BOOK_HTML)
        .build()

    private companion object {
        const val BOOK_HTML =
            """<div class="book"><h2>Example Novel</h2><a href="/book/1">Read</a></div>"""
    }
}
