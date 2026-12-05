package org.koitharu.kotatsu.comic.source

import kotlinx.coroutines.CancellationException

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
                val body = response.body
                val mime = body?.contentType()?.let { "${it.type}/${it.subtype}" }.orEmpty()
                val detectedMime = body?.let { detectedImageMime(response.peekBody(32).bytes()) }
                val signatureValid = detectedMime != null && mimeMatchesSignature(mime, detectedMime)
                if (!response.isSuccessful || body == null || !mime.startsWith("image/") || !signatureValid) {
                    stages += ComicHealthStage(
                        "image", ComicHealthStatus.FAIL,
                        "HTTP ${response.code}; content-type=${mime.ifBlank { "missing" }}; detected-type=${detectedMime ?: "unknown"}",
                    )
                } else {
                    stages += ComicHealthStage("image", ComicHealthStatus.PASS, "Image response and matching file signature verified: $mime")
                }
            } finally {
                response.close()
            }
        }
        return report(descriptor, stages)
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

    private fun detectedImageMime(bytes: ByteArray): String? {
        fun starts(vararg values: Int): Boolean =
            bytes.size >= values.size && values.indices.all { (bytes[it].toInt() and 0xff) == values[it] }
        return when {
            starts(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) -> "image/png"
            starts(0xff, 0xd8, 0xff) -> "image/jpeg"
            starts(0x47, 0x49, 0x46, 0x38, 0x37, 0x61) ||
                starts(0x47, 0x49, 0x46, 0x38, 0x39, 0x61) -> "image/gif"
            bytes.size >= 12 &&
                bytes.copyOfRange(0, 4).contentEquals(byteArrayOf(0x52, 0x49, 0x46, 0x46)) &&
                bytes.copyOfRange(8, 12).contentEquals(byteArrayOf(0x57, 0x45, 0x42, 0x50)) -> "image/webp"
            else -> null
        }
    }

    private fun mimeMatchesSignature(declared: String, detected: String): Boolean {
        val normalized = declared.lowercase()
        return normalized == detected || (normalized == "image/pjpeg" && detected == "image/jpeg")
    }

    private companion object {
        const val MAX_SELECTED_SOURCES = 5
        const val MAX_QUERY_LENGTH = 256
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
