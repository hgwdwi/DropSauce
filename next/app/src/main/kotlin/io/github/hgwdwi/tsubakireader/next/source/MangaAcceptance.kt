package io.github.hgwdwi.tsubakireader.next.source

import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class MangaPageEvidence(val index: Int, val bytes: Int, val width: Int, val height: Int, val sha256: String)

@Serializable
data class MangaAcceptanceReport(
    val sourceId: String,
    val revision: String,
    val engineId: String,
    val checkedAtEpochMs: Long,
    val title: String,
    val chapter: String,
    val passedStages: List<String>,
    val failedStage: String?,
    val failureCode: String?,
    val searchCount: Int,
    val chapterCount: Int,
    val pageCount: Int,
    val pages: List<MangaPageEvidence>
) {
    val passed: Boolean get() = failedStage == null && passedStages == MangaAcceptance.STAGES && pages.size == 3
    fun encode() = Json.encodeToString(this)
    companion object {
        fun decode(raw: String): MangaAcceptanceReport? =
            runCatching { Json.decodeFromString(serializer(), raw) }.getOrNull()
    }
}

/** Exact, user-selected content; no automatic fallback to another manga or chapter. */
class MangaAcceptance(
    private val imageProbe: (ByteArray) -> Pair<Int, Int> = { bytes ->
        val bitmap = MangaImageDecoder.decode(bytes)
        try { bitmap.width to bitmap.height } finally { bitmap.recycle() }
    }
) {
    suspend fun run(
        engine: MangaSourceEngine, source: SourceDescriptor, revision: String,
        keyword: String, title: String, chapterTitle: String,
        onStage: (String) -> Unit = {},
        onFailure: (String, Exception) -> Unit = { _, _ -> }
    ): MangaAcceptanceReport {
        require(listOf(keyword, title, chapterTitle).all { it.isNotBlank() && it.length <= 256 })
        val completed = mutableListOf<String>()
        val images = mutableListOf<MangaPageEvidence>()
        var stage = "SEARCH"
        var found = 0
        var chapters = 0
        var pages = 0
        fun begin(value: String) { stage = value; onStage(value) }
        fun done() { completed += stage }
        fun checkStep(condition: Boolean, code: String) {
            if (!condition) throw AcceptanceFailure(code)
        }
        fun report(code: String?) = MangaAcceptanceReport(
            source.id, revision, engine.engineId, System.currentTimeMillis(), title, chapterTitle,
            completed.toList(), if (code == null) null else stage, code, found, chapters, pages, images.toList()
        )
        try {
            begin("SEARCH")
            val hits = engine.search(source, MangaSearchRequest(keyword.trim()))
            found = hits.size
            val exact = hits.filter { it.sourceId == source.id && it.title.trim().equals(title.trim(), true) }
            checkStep(exact.isNotEmpty(), "TITLE_NOT_FOUND")
            checkStep(exact.size == 1, "AMBIGUOUS_TITLE")
            done()
            begin("DETAIL")
            val detail = engine.loadDetail(source, exact.single().detailUrl)
            checkStep(detail.sourceId == source.id && detail.title.isNotBlank() &&
                detail.chapterIndexUrl.isNotBlank(), "INVALID_DETAIL")
            done()
            begin("CHAPTER")
            val toc = engine.loadChapters(source, detail)
            chapters = toc.size
            val matches = toc.filter { it.title.trim() == chapterTitle.trim() }
            checkStep(matches.isNotEmpty(), "CHAPTER_NOT_FOUND")
            checkStep(matches.size == 1, "AMBIGUOUS_CHAPTER")
            done()
            begin("PAGES")
            val refs = engine.loadPages(source, matches.single()).sortedBy { it.pageNumber }
            pages = refs.size
            checkStep(refs.size >= 3, "LESS_THAN_THREE_PAGES")
            val first = refs.take(3)
            checkStep(first.zipWithNext().all { (a, b) -> b.pageNumber == a.pageNumber + 1 }, "NONCONSECUTIVE_PAGES")
            checkStep(first.all { it.imageUrl.isNotBlank() } && first.map { it.imageUrl }.distinct().size == 3, "DUPLICATE_PAGE_URL")
            done()
            begin("IMAGES")
            val digests = mutableSetOf<String>()
            for (ref in first) {
                val bytes = engine.fetchImage(source, ref)
                checkStep(bytes.isNotEmpty() && bytes.size <= 20 * 1024 * 1024, "IMAGE_SIZE")
                val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
                checkStep(digests.add(hash), "DUPLICATE_IMAGE_BYTES")
                val (w, h) = imageProbe(bytes)
                checkStep(w >= 200 && h >= 200, "IMPLAUSIBLE_IMAGE_DIMENSIONS")
                images += MangaPageEvidence(ref.pageNumber, bytes.size, w, h, hash)
            }
            done()
            return report(null)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Diagnostics are opt-in and test-only; the persisted report remains privacy-safe.
            runCatching { onFailure(stage, e) }
            // Do not persist URLs, cookies, headers, server bodies or exception text.
            val code = when (e) {
                is AcceptanceFailure -> e.code
                is java.net.SocketTimeoutException -> "TIMEOUT"
                is java.net.UnknownHostException -> "DNS"
                is javax.net.ssl.SSLException -> "TLS"
                is java.io.IOException -> "IO_OR_HTTP"
                is IllegalArgumentException -> "INVALID_DATA_OR_CONFIGURATION"
                is UnsupportedOperationException -> "UNSUPPORTED"
                else -> "ENGINE_ERROR"
            }
            return report(code)
        }
    }
    private class AcceptanceFailure(val code: String) : Exception(code)
    companion object {
        val STAGES = listOf("SEARCH", "DETAIL", "CHAPTER", "PAGES", "IMAGES")
    }
}
