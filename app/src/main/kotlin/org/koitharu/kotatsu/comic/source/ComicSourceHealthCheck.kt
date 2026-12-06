package org.koitharu.kotatsu.comic.source

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Response
import java.io.ByteArrayOutputStream

internal enum class ComicHealthStatus { PASS, EMPTY, FAIL, RESOLVED_ONLY }
internal enum class ComicHealthOverall { PASS, PARTIAL, FAIL }

internal data class ComicHealthStage(
    val name: String,
    val status: ComicHealthStatus,
    val detail: String,
    val itemCount: Int = 0,
)

internal data class ComicSourceHealthReport(
    val sourceId: String,
    val sourceName: String,
    val overall: ComicHealthOverall,
    val stages: List<ComicHealthStage>,
) {
    val passedStages: Int get() = stages.count { it.status == ComicHealthStatus.PASS }
    val failedStages: Int get() = stages.count { it.status == ComicHealthStatus.FAIL }
}

/**
 * Runs a bounded, read-only smoke test through the same engine methods used by the reader.
 * The query is supplied by the caller and should identify a known, publicly readable work.
 * A source is never marked fully healthy when image bytes have not actually been fetched.
 */
internal class ComicSourceHealthCheck(private val engine: ComicSourceEngine) {

    /**
     * Checks a user-selected, bounded set of sources sequentially. This avoids creating a burst
     * of requests against community sites while still giving one consolidated acceptance report.
     */
    suspend fun runSelected(
        sourceIds: List<String>,
        query: String,
        maxSources: Int = MAX_SELECTED_SOURCES,
    ): List<ComicSourceHealthReport> {
        require(maxSources in 1..MAX_SELECTED_SOURCES)
        require(sourceIds.size in 1..maxSources) { "Select between 1 and $maxSources comic sources" }
        require(sourceIds.distinct().size == sourceIds.size) { "Duplicate comic source selection" }
        val knownIds = engine.sources().mapTo(HashSet()) { it.id }
        require(sourceIds.all { it in knownIds }) { "Unknown comic source" }
        return buildList(sourceIds.size) {
            for (sourceId in sourceIds) add(run(sourceId, query))
        }
    }

    suspend fun run(sourceId: String, query: String): ComicSourceHealthReport {
        require(query.isNotBlank() && query.length <= MAX_QUERY_LENGTH && query.none(Char::isISOControl)) {
            "Invalid comic health-check query"
        }
        val descriptor = engine.sources().singleOrNull { it.id == sourceId }
            ?: error("Unknown comic source")
        val stages = ArrayList<ComicHealthStage>(4)

        if (!descriptor.enabled) {
            return ComicSourceHealthReport(
                sourceId, descriptor.name, ComicHealthOverall.FAIL,
                listOf(ComicHealthStage("source", ComicHealthStatus.FAIL, "Source is disabled")),
            )
        }

        val search = try {
            engine.searchPage(sourceId, query)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            stages += ComicHealthStage("search", ComicHealthStatus.FAIL, safeMessage(e))
            return report(descriptor, stages)
        }
        if (search.failure != null) {
            stages += ComicHealthStage("search", ComicHealthStatus.FAIL, search.failure.name)
            return report(descriptor, stages)
        }
        if (search.works.isEmpty()) {
            stages += ComicHealthStage("search", ComicHealthStatus.EMPTY, "No matching works")
            return report(descriptor, stages)
        }
        val work = search.works.first()
        stages += ComicHealthStage("search", ComicHealthStatus.PASS, "Search result parsed", search.works.size)

        val chapters = try {
            engine.chapters(work)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            stages += ComicHealthStage("chapters", ComicHealthStatus.FAIL, safeMessage(e))
            return report(descriptor, stages)
        }
        if (chapters.isEmpty()) {
            stages += ComicHealthStage("chapters", ComicHealthStatus.EMPTY, "No chapters")
            return report(descriptor, stages)
        }
        val chapter = chapters.first()
        stages += ComicHealthStage("chapters", ComicHealthStatus.PASS, "Chapter list parsed", chapters.size)

        val pages = try {
            engine.pages(chapter)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            stages += ComicHealthStage("pages", ComicHealthStatus.FAIL, safeMessage(e))
            return report(descriptor, stages)
        }
        if (pages.isEmpty()) {
            stages += ComicHealthStage("pages", ComicHealthStatus.EMPTY, "No pages")
            return report(descriptor, stages)
        }
        val firstPage = pages.first()
        stages += ComicHealthStage("pages", ComicHealthStatus.PASS, "Page list parsed", pages.size)

        val image = try {
            engine.loadPageContent(firstPage)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            stages += ComicHealthStage("image", ComicHealthStatus.FAIL, safeMessage(e))
            return report(descriptor, stages)
        }

        if (image == null || image.response == null) {
            stages += ComicHealthStage(
                "image", ComicHealthStatus.RESOLVED_ONLY,
                "Image URL resolved; shared reader downloader must verify image bytes",
            )
        } else {
            val response = image.response
            try {
                val failure = try {
                    verifyImageResponse(image.url, response)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    safeMessage(e)
                }
                if (failure == null) {
                    stages += ComicHealthStage("image", ComicHealthStatus.PASS, "Full image response and encoded container verified")
                } else {
                    stages += ComicHealthStage("image", ComicHealthStatus.FAIL, failure)
                }
            } finally {
                response.close()
            }
        }
        return report(descriptor, stages)
    }

    /**
     * Consumes the complete bounded body, matching the reader's supported JPEG/PNG/static-WebP
     * formats. Unknown content lengths are allowed, but the streaming limit still applies.
     * Returns null only when every transport and encoded-container check succeeds.
     */
    private suspend fun verifyImageResponse(expectedUrl: String, response: Response): String? {
        if (response.request.url.toString() != expectedUrl) {
            return "Image response URL does not match the requested page"
        }
        if (!response.isSuccessful) return "Image HTTP status " + response.code
        val body = response.body ?: return "Image response body is missing"
        val mime = body.contentType()?.let { it.type + "/" + it.subtype }?.lowercase().orEmpty()
        if (mime == "image/svg+xml") return "SVG response (image/svg+xml): possible placeholder or non-raster page; inspect source image URL"
        if (mime !in SUPPORTED_IMAGE_MIMES) return "Unsupported image MIME: " + mime.ifBlank { "missing" }

        val declaredLength = body.contentLength()
        if (declaredLength == 0L || declaredLength > ComicImageFormat.MAX_ENCODED_BYTES) {
            return "Image response exceeds or violates the encoded-byte limit"
        }

        val bytes = withTimeoutOrNull(IMAGE_READ_TIMEOUT_MS) {
            withContext(Dispatchers.IO) {
                val initialCapacity = if (declaredLength in 1L..8192L) declaredLength.toInt() else 8192
                val output = ByteArrayOutputStream(initialCapacity)
                body.byteStream().use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size().toLong() + count <= ComicImageFormat.MAX_ENCODED_BYTES) {
                            "Image response exceeds the encoded-byte limit"
                        }
                        output.write(buffer, 0, count)
                    }
                }
                output.toByteArray()
            }
        } ?: return "Image body read timed out"

        if (bytes.isEmpty()) return "Image response body is empty"
        if (declaredLength >= 0 && bytes.size.toLong() != declaredLength) {
            return "Image response length does not match Content-Length"
        }
        if (!ComicImageFormat.isValidEncodedFormat(mime, bytes)) {
            return "Image MIME or encoded container is invalid: " + mime
        }
        return null
    }

    private fun report(
        descriptor: ComicSourceDescriptor,
        stages: List<ComicHealthStage>,
    ): ComicSourceHealthReport {
        val overall = when {
            stages.any { it.status == ComicHealthStatus.FAIL } -> ComicHealthOverall.FAIL
            stages.any { it.status == ComicHealthStatus.EMPTY } ->
                if (stages.any { it.status == ComicHealthStatus.PASS }) ComicHealthOverall.PARTIAL else ComicHealthOverall.FAIL
            stages.any { it.status == ComicHealthStatus.RESOLVED_ONLY } -> ComicHealthOverall.PARTIAL
            stages.all { it.status == ComicHealthStatus.PASS } -> ComicHealthOverall.PASS
            else -> ComicHealthOverall.FAIL
        }
        return ComicSourceHealthReport(descriptor.id, descriptor.name, overall, stages.toList())
    }

    private companion object {
        const val MAX_SELECTED_SOURCES = 5
        const val MAX_QUERY_LENGTH = 256
        const val IMAGE_READ_TIMEOUT_MS = 30_000L
        val SUPPORTED_IMAGE_MIMES = setOf("image/jpeg", "image/png", "image/webp")
    }

    private fun safeMessage(error: Exception): String {
        val raw = error.message?.take(1024) ?: error.javaClass.simpleName
        val withoutUrls = raw.replace(
            Regex("""(?i)\bhttps?://[^\s"'<>]+"""),
            "[URL redacted]",
        )
        val withoutSecrets = withoutUrls.replace(
            Regex(
                """(?i)\b(authorization|proxy-authorization|cookie|set-cookie|x-api-key|api[_-]?key|access[_-]?token|refresh[_-]?token|token|session|password|passwd|secret)\b\s*[:=]\s*(?:bearer\s+)?[^\s,;]+""",
            ),
        ) { match -> match.groupValues[1] + "=[redacted]" }
        val withoutAuthSchemes = withoutSecrets.replace(
            Regex("""(?i)\b(bearer|basic)\s+[A-Za-z0-9._~+/=-]+"""),
        ) { match -> match.groupValues[1] + " [redacted]" }
        return withoutAuthSchemes.replace(Regex("[\\r\\n\\t]+"), " ").take(240)
    }
}
