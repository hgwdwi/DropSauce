package org.koitharu.kotatsu.comic.source

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val VALID_HEALTH_PNG = Base64.getDecoder().decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR4nGP4z8DwHwAFAAH/iZk9HQAAAABJRU5ErkJggg==",
)

class ComicSourceHealthCheckTest {

    private class ConcurrencyProbe {
        val active = AtomicInteger(0)
        val maximum = AtomicInteger(0)

        suspend fun <T> measure(block: suspend () -> T): T {
            val current = active.incrementAndGet()
            maximum.updateAndGet { previous -> maxOf(previous, current) }
            try {
                delay(10)
                return block()
            } finally {
                active.decrementAndGet()
            }
        }
    }

    private class FixtureAdapter(
        private val withImageResponse: Boolean = true,
        private val failAt: String? = null,
        private val imageMime: String = "image/png",
        private val sourceId: String = "fixture:health",
        private val probe: ConcurrencyProbe? = null,
        private val failMessage: String? = null,
        private val imageBytes: ByteArray = VALID_HEALTH_PNG,
        private val responseUrl: String? = null,
        private val responseCode: Int = 200,
        private val contentLengthDelta: Long = 0L,
    ) : ComicSourceAdapter, ComicPageContentProvider {
        override val descriptor = ComicSourceDescriptor(
            id = sourceId,
            name = "Health fixture",
            kind = ComicSourceKind.CUSTOM_JSON,
            enabled = true,
            trust = ComicSourceTrust.USER_CONFIGURED,
            capabilities = setOf(ComicSourceCapability.SEARCH, ComicSourceCapability.CHAPTERS, ComicSourceCapability.PAGES),
        )

        private suspend fun <T> measured(block: suspend () -> T): T =
            probe?.measure(block) ?: block()

        override suspend fun search(query: String): List<ComicWork> = measured {
            if (failAt == "search") error(failMessage ?: "search unavailable")
            listOf(ComicWork(descriptor.id, "Fixture work", "https://fixture.example/work"))
        }

        override suspend fun chapters(work: ComicWork): List<ComicChapter> = measured {
            if (failAt == "chapters") error(failMessage ?: "chapter endpoint unavailable")
            listOf(ComicChapter(descriptor.id, work.url, "Chapter 1", "https://fixture.example/chapter", 0))
        }

        override suspend fun pages(chapter: ComicChapter): List<ComicPage> = measured {
            check(failAt != "pages") { "page endpoint unavailable" }
            listOf(ComicPage(descriptor.id, chapter.url, "https://fixture.example/page.webp", 0))
        }

        override suspend fun loadPageContent(page: ComicPage): ComicPageContent = measured {
            check(failAt != "image") { "image request failed" }
            if (!withImageResponse) return@measured ComicPageContent(page.url)
            val originalBody = imageBytes.toResponseBody(imageMime.toMediaType())
            val responseBody = if (contentLengthDelta == 0L) {
                originalBody
            } else {
                object : okhttp3.ResponseBody() {
                    override fun contentType() = originalBody.contentType()
                    override fun contentLength() = originalBody.contentLength() + contentLengthDelta
                    override fun source() = originalBody.source()
                }
            }
            val response = Response.Builder()
                .request(Request.Builder().url(responseUrl ?: page.url).build())
                .protocol(Protocol.HTTP_1_1)
                .code(responseCode)
                .message(if (responseCode == 200) "OK" else "Fixture error")
                .body(responseBody)
                .build()
            ComicPageContent(page.url, response = response)
        }
    }

    @Test fun selectedSourcesAreCheckedSequentiallyAndInRequestedOrder() = runBlocking {
        val probe = ConcurrencyProbe()
        val first = FixtureAdapter(sourceId = "fixture:first", probe = probe)
        val second = FixtureAdapter(sourceId = "fixture:second", probe = probe)
        val checker = ComicSourceHealthCheck(ComicSourceEngine(listOf(first, second)))
        val reports = checker.runSelected(listOf("fixture:second", "fixture:first"), "fixture")
        assertEquals(listOf("fixture:second", "fixture:first"), reports.map { it.sourceId })
        assertTrue(reports.all { it.overall == ComicHealthOverall.PASS })
        assertEquals("Only one source may be active at a time", 1, probe.maximum.get())
        assertEquals(0, probe.active.get())
    }

    @Test fun selectedSourceBatchRejectsDuplicatesUnknownIdsAndOversizedLists() = runBlocking {
        val first = FixtureAdapter(sourceId = "fixture:first")
        val checker = ComicSourceHealthCheck(ComicSourceEngine(listOf(first)))
        assertTrue(runCatching {
            checker.runSelected(listOf("fixture:first", "fixture:first"), "fixture")
        }.isFailure)
        assertTrue(runCatching {
            checker.runSelected(listOf("fixture:missing"), "fixture")
        }.isFailure)
        assertTrue(runCatching {
            checker.runSelected((1..6).map { "fixture:$it" }, "fixture", maxSources = 5)
        }.isFailure)
    }

    @Test fun healthCheckRejectsBlankOversizedAndControlCharacterQueries() = runBlocking {
        val adapter = FixtureAdapter()
        val checker = ComicSourceHealthCheck(ComicSourceEngine(listOf(adapter)))
        listOf("", " ".repeat(3), "x".repeat(257), "fixture\nquery").forEach { query ->
            assertTrue(runCatching { checker.run(adapter.descriptor.id, query) }.isFailure)
        }
    }

    @Test fun reportsPassOnlyAfterCompleteImageResponseIsVerified() = runBlocking {
        val adapter = FixtureAdapter()
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(adapter)))
            .run(adapter.descriptor.id, "fixture")
        assertEquals(ComicHealthOverall.PASS, report.overall)
        assertEquals(listOf("search", "chapters", "pages", "image"), report.stages.map { it.name })
        assertEquals(4, report.passedStages)
        assertTrue(report.stages.last().detail.contains("Full image response"))
    }

    @Test fun sharedDownloaderPathIsPartialNotFalsePositivePass() = runBlocking {
        val adapter = FixtureAdapter(withImageResponse = false)
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(adapter)))
            .run(adapter.descriptor.id, "fixture")
        assertEquals(ComicHealthOverall.PARTIAL, report.overall)
        assertEquals(ComicHealthStatus.RESOLVED_ONLY, report.stages.last().status)
    }

    @Test fun imageFailureAndNonImageMimeAreNotHealthy() = runBlocking {
        val failedAdapter = FixtureAdapter(failAt = "image")
        val failed = ComicSourceHealthCheck(ComicSourceEngine(listOf(failedAdapter)))
            .run(failedAdapter.descriptor.id, "fixture")
        assertEquals(ComicHealthOverall.FAIL, failed.overall)
        assertEquals(ComicHealthStatus.FAIL, failed.stages.last().status)

        val htmlAdapter = FixtureAdapter(imageMime = "text/html")
        val html = ComicSourceHealthCheck(ComicSourceEngine(listOf(htmlAdapter)))
            .run(htmlAdapter.descriptor.id, "fixture")
        assertEquals(ComicHealthStatus.FAIL, html.stages.last().status)
    }

    @Test fun svgResponseIsDiagnosedButNeverAcceptedAsComicPage() = runBlocking {
        val source = FixtureAdapter(imageMime = "image/svg+xml", imageBytes = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".toByteArray())
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(source))).run(source.descriptor.id, "fixture")
        assertEquals(ComicHealthOverall.FAIL, report.overall)
        assertEquals(ComicHealthStatus.FAIL, report.stages.last().status)
        assertTrue(report.stages.last().detail.contains("possible placeholder"))
        assertTrue(report.stages.last().detail.contains("image/svg+xml"))
    }

    @Test fun mismatchedImageMimeAndFileSignatureFails() = runBlocking {
        val source = FixtureAdapter(imageMime = "image/webp")
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(source)))
            .run(source.descriptor.id, "fixture")
        assertEquals(ComicHealthOverall.FAIL, report.overall)
        assertEquals(ComicHealthStatus.FAIL, report.stages.last().status)
        assertTrue(report.stages.last().detail.contains("encoded container"))
    }

    @Test fun truncatedPngAndCorruptChunkCrcAreRejected() = runBlocking {
        val truncated = FixtureAdapter(imageBytes = VALID_HEALTH_PNG.copyOf(VALID_HEALTH_PNG.size - 8))
        val truncatedReport = ComicSourceHealthCheck(ComicSourceEngine(listOf(truncated)))
            .run(truncated.descriptor.id, "fixture")
        assertEquals(ComicHealthStatus.FAIL, truncatedReport.stages.last().status)

        val corruptBytes = VALID_HEALTH_PNG.copyOf().also {
            it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
        }
        val corrupt = FixtureAdapter(sourceId = "fixture:corrupt", imageBytes = corruptBytes)
        val corruptReport = ComicSourceHealthCheck(ComicSourceEngine(listOf(corrupt)))
            .run(corrupt.descriptor.id, "fixture")
        assertEquals(ComicHealthStatus.FAIL, corruptReport.stages.last().status)
    }

    @Test fun nonSuccessfulImageHttpResponseIsRejected() = runBlocking {
        val source = FixtureAdapter(responseCode = 403)
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(source)))
            .run(source.descriptor.id, "fixture")
        assertEquals(ComicHealthOverall.FAIL, report.overall)
        assertEquals("Image HTTP status 403", report.stages.last().detail)
    }

    @Test fun declaredContentLengthMismatchIsRejected() = runBlocking {
        val source = FixtureAdapter(contentLengthDelta = 1L)
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(source)))
            .run(source.descriptor.id, "fixture")
        assertEquals(ComicHealthOverall.FAIL, report.overall)
        assertEquals("Image response length does not match Content-Length", report.stages.last().detail)
    }

    @Test fun responseForDifferentImageUrlIsRejected() = runBlocking {
        val source = FixtureAdapter(responseUrl = "https://fixture.example/other.png")
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(source)))
            .run(source.descriptor.id, "fixture")
        assertEquals(ComicHealthStatus.FAIL, report.stages.last().status)
        assertTrue(report.stages.last().detail.contains("URL does not match"))
    }

    @Test fun oversizedImageResponseIsRejected() = runBlocking {
        val source = FixtureAdapter(imageBytes = ByteArray(ComicImageFormat.MAX_ENCODED_BYTES + 1))
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(source)))
            .run(source.descriptor.id, "fixture")
        assertEquals(ComicHealthStatus.FAIL, report.stages.last().status)
        assertTrue(report.stages.last().detail.contains("encoded-byte limit"))
    }

    @Test fun imageMimeWithoutImageSignatureFails() = runBlocking {
        val source = object : ComicSourceAdapter, ComicPageContentProvider {
            private val delegate = FixtureAdapter()
            override val descriptor get() = delegate.descriptor
            override suspend fun search(query: String) = delegate.search(query)
            override suspend fun chapters(work: ComicWork) = delegate.chapters(work)
            override suspend fun pages(chapter: ComicChapter) = delegate.pages(chapter)
            override suspend fun loadPageContent(page: ComicPage): ComicPageContent {
                val response = Response.Builder()
                    .request(Request.Builder().url(page.url).build())
                    .protocol(Protocol.HTTP_1_1).code(200).message("OK")
                    .body("not-an-image".toResponseBody("image/png".toMediaType()))
                    .build()
                return ComicPageContent(page.url, response = response)
            }
        }
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(source)))
            .run(source.descriptor.id, "fixture")
        assertEquals(ComicHealthOverall.FAIL, report.overall)
        assertEquals(ComicHealthStatus.FAIL, report.stages.last().status)
    }

    @Test fun exceptionDetailsRedactUrlsAndCredentialLikeValues() = runBlocking {
        val unsafeMessage =
            "request failed https://private.example/chapter?token=topsecret Authorization: Bearer abc123 " +
                "Cookie: session=secret X-API-Key: api-secret access_token=token-secret password=pw-secret " +
                "session=session-secret standalone Bearer orphan-token Basic dXNlcjpwYXNz"
        val adapter = FixtureAdapter(failAt = "chapters", failMessage = unsafeMessage)
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(adapter)))
            .run(adapter.descriptor.id, "fixture")
        val detail = report.stages.last().detail

        assertTrue(detail.contains("[URL redacted]"))
        assertTrue(detail.contains("Authorization=[redacted]"))
        assertTrue(detail.contains("Cookie=[redacted]"))
        assertTrue(!detail.contains("private.example"))
        assertTrue(!detail.contains("topsecret"))
        assertTrue(!detail.contains("abc123"))
        assertTrue(!detail.contains("session=secret"))
        assertTrue(!detail.contains("api-secret"))
        assertTrue(!detail.contains("token-secret"))
        assertTrue(!detail.contains("pw-secret"))
        assertTrue(!detail.contains("session-secret"))
        assertTrue(!detail.contains("orphan-token"))
        assertTrue(!detail.contains("dXNlcjpwYXNz"))
        assertEquals(listOf("search", "chapters"), report.stages.map { it.name })

        // Search exceptions are converted to a generic failure by ComicSourceEngine.
        // Verify that this path also never exposes the original credential-bearing message.
        val searchFailure = FixtureAdapter(
            failAt = "search",
            sourceId = "fixture:search-failure",
            failMessage = unsafeMessage,
        )
        val searchReport = ComicSourceHealthCheck(ComicSourceEngine(listOf(searchFailure)))
            .run(searchFailure.descriptor.id, "fixture")
        assertEquals("REQUEST_FAILED", searchReport.stages.single().detail)
        assertTrue(!searchReport.stages.single().detail.contains("topsecret"))
    }

    @Test fun stopsAtFirstBrokenReaderStage() = runBlocking {
        val adapter = FixtureAdapter(failAt = "chapters")
        val report = ComicSourceHealthCheck(ComicSourceEngine(listOf(adapter)))
            .run(adapter.descriptor.id, "fixture")
        assertEquals(ComicHealthOverall.FAIL, report.overall)
        assertEquals(listOf("search", "chapters"), report.stages.map { it.name })
    }
}
