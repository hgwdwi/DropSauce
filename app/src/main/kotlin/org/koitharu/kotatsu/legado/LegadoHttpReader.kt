package org.koitharu.kotatsu.legado

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import okhttp3.CookieJar
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.koitharu.kotatsu.local.data.input.IllustratedNovelEpubWriter
import org.koitharu.kotatsu.local.data.input.NovelIllustration
import org.koitharu.kotatsu.parsers.util.await
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Explicit user-triggered requests for a supported Legado source.
 * Per-source HTTP client with isolated cookies and same-origin-only redirects.
 */
internal class LegadoHttpReader(
    private val source: LegadoSourcePreflight.Inspection,
    cookieDirectory: File? = null,
    private val inspectImage: (ByteArray) -> IllustrationBounds = ::androidIllustrationBounds,
    private val allowRuleAjax: Boolean = true,
) {

    private val origin = LegadoUrl.parse(source.url)
    private val publicLoginPolicy = LegadoPublicLoginPolicy.parse(source.url, source.original["loginUrl"])
    init {
        require(source.supportedSubset && source.enabled) { "Source is disabled or unsupported" }
        LegadoRequestPacingRegistry.register(origin, LegadoRequestRate.parse(source.original["concurrentRate"]))
    }
    private val sourceCookieJar = LegadoCookiePolicy.createJar(source.original, cookieDirectory, source.url)
    private val client = OkHttpClient.Builder()
        .cookieJar(LegadoCookiePolicy.clientJar(sourceCookieJar))
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()
    private val reader = LegadoCssReader(source) { url, timeoutMs ->
        check(allowRuleAjax) { "Rule AJAX is not supported in batch search" }
        runBlocking(Dispatchers.IO) { fetchAjax(url, timeoutMs) }
    }

    fun clearCookies() { sourceCookieJar?.clear() }

    suspend fun search(query: String, page: Int = 1, maxResults: Int = 10000): List<LegadoCssReader.Book> = withContext(Dispatchers.IO) {
        val spec = reader.searchRequest(query, page)
        reader.searchResults(fetchSpec(spec), spec.url, maxResults)
    }

    /** Compare fully resolved URL and body (including POST pagination), without a request. */
    fun hasDistinctNextSearchRequest(query: String, page: Int): Boolean =
        page < LegadoSearchPages.MAX_PAGES && runCatching {
            reader.searchRequest(query, page) != reader.searchRequest(query, page + 1)
        }.getOrDefault(false)

    data class BookDirectory(val book: LegadoCssReader.Book, val chapters: List<LegadoCssReader.Chapter>)

    suspend fun directory(book: LegadoCssReader.Book): BookDirectory = withContext(Dispatchers.IO) {
        val detailHtml = fetch(book.url)
        val details = reader.details(book, detailHtml, book.url)
        val tocHtml = if (details.tocUrl == book.url) detailHtml else fetch(details.tocUrl)
        val volumeContext = LegadoCssReader.VolumeContext()
        val pages = LegadoPagination.collect(details.tocUrl, tocHtml, 20, ::fetch,
            { html, url -> reader.chapters(html, url, details.book.variables, volumeContext) },
            { html, url -> reader.nextDirectoryUrls(html, url, details.book.variables) })
        val chapters = pages.flatten().distinctBy { it.url }
        require(chapters.size <= 10000) { "Directory exceeds chapter limit" }
        BookDirectory(details.book, if (reader.reverseDirectory()) chapters.reversed() else chapters)
    }

    suspend fun chapters(book: LegadoCssReader.Book): List<LegadoCssReader.Chapter> = directory(book).chapters

    suspend fun content(chapter: LegadoCssReader.Chapter, preserveIllustrations: Boolean = false): String = withContext(Dispatchers.IO) {
        var firstPageTitle: String? = null
        val pages = LegadoPagination.collect(chapter.url, limit = 10, fetch = ::fetch,
            extract = { html, url ->
                if (url == chapter.url) firstPageTitle = reader.chapterTitle(html, url)
                val fragment = reader.chapterHtml(html, url, chapter.variables, preserveIllustrations)
                LegadoChapterTitle.stripLeadingDuplicate(fragment, firstPageTitle)
            },
            next = { html, url -> reader.nextContentUrls(html, url, chapter.variables) })
        val html = pages.joinToString("\n")
        require(html.length <= 4 * 1024 * 1024) { "Combined chapter exceeds size limit" }
        val cleaned = reader.cleanCombinedContent(html, preserveIllustrations)
        if (firstPageTitle == null) return@withContext cleaned
        require(LegadoChapterTitle.hasReadableBody(cleaned, preserveIllustrations)) { "Chapter has no readable body" }
        val decorated = LegadoChapterTitle.decorate(cleaned, firstPageTitle, chapter.title)
        require(decorated.length <= 4 * 1024 * 1024) { "Combined chapter exceeds size limit" }
        decorated
    }

    /**
     * Synchronous Legado java.ajax bridge. Rule evaluation runs on Dispatchers.IO;
     * this bounded blocking adapter keeps the existing parser API deterministic.
     */
    private suspend fun fetchAjax(url: String, timeoutMs: Int?): String = withContext(Dispatchers.IO) {
        require(url.length in 1..MAX_AJAX_URL_CHARS) { "Invalid AJAX URL length" }
        val timeout = timeoutMs ?: DEFAULT_AJAX_TIMEOUT_MS
        require(timeout in MIN_AJAX_TIMEOUT_MS..MAX_AJAX_TIMEOUT_MS) { "AJAX timeout out of range" }
        var current = LegadoUrl.resolve(origin, url) ?: throw IOException("Invalid AJAX URL")
        require(LegadoRedirectPolicy.isSameOrigin(origin, current)) { "Cross-origin AJAX request is not supported" }
        val ajaxClient = client.newBuilder().callTimeout(timeout.toLong(), TimeUnit.MILLISECONDS).build()
        var redirects = 0
        while (true) {
            val builder = Request.Builder()
                .url(current)
                .header("Accept", "*/*")
                .header("User-Agent", "TsubakiReader/0.4")
            LegadoRequestRule.sourceHeaders(source.original).forEach { (key, value) -> builder.header(key, value) }
            publicLoginPolicy?.checkRequest(current)
            LegadoRequestPacingRegistry.awaitTurn(current)
            val response = ajaxClient.newCall(builder.get().build()).await()
            if (response.code in REDIRECT_CODES) {
                val target = response.use {
                    LegadoRedirectPolicy.resolve(
                        origin, it.request.url, it.code, it.header("Location"), "GET", null,
                    )
                }
                require(++redirects <= MAX_REDIRECTS) { "Too many AJAX redirects" }
                current = target.url
                continue
            }
            return@withContext response.use { finalResponse ->
                publicLoginPolicy?.checkStatus(finalResponse.code)
                if (!finalResponse.isSuccessful) throw LegadoSourceFailure.http(finalResponse.code)
                val body = finalResponse.body ?: throw IOException("Empty AJAX response")
                val media = body.contentType()
                if (media != null && !isTextual(media)) throw IOException("Unsupported AJAX response type")
                if (body.contentLength() > MAX_BYTES) throw IOException("AJAX response exceeds size limit")
                val bytes = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                body.byteStream().use { stream ->
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) break
                        if (bytes.size() > MAX_BYTES - n) throw IOException("AJAX response exceeds size limit")
                        bytes.write(buffer, 0, n)
                    }
                }
                bytes.toByteArray().toString(media?.charset() ?: Charsets.UTF_8)
            }
        }
        throw IOException("AJAX redirect loop")
    }

    /**
     * Fetch each unique same-origin illustration, using the existing isolated
     * source session. The caller explicitly opts in; no requests on import.
     * Fail atomically if any requested asset cannot be validated.
     */
    suspend fun downloadIllustrations(chapters: List<IllustratedNovelEpubWriter.Chapter>):
        Map<String, NovelIllustration> = withContext(Dispatchers.IO) {
        val urls = IllustratedNovelEpubWriter.imageUrls(chapters)
        val assets = LinkedHashMap<String, NovelIllustration>()
        var remaining = IllustratedNovelEpubWriter.MAX_TOTAL_IMAGE_BYTES
        for (url in urls) {
            val image = fetchIllustration(url, minOf(remaining, NovelIllustration.MAX_BYTES))
            remaining -= image.bytes.size
            assets[url] = image
        }
        assets
    }

    /** Single on-demand illustration, with the same session and validation as EPUB import. */
    suspend fun illustration(url: String): NovelIllustration = withContext(Dispatchers.IO) {
        fetchIllustration(url, NovelIllustration.MAX_BYTES)
    }

    private suspend fun fetchIllustration(url: String, budget: Int): NovelIllustration {
        require(budget > 0) { "Illustration budget exceeded" }
        var current = LegadoUrl.parse(url)
        require(LegadoRedirectPolicy.isSameOrigin(origin, current)) { "Cross-origin illustration is not supported" }
        var redirects = 0
        while (true) {
            val builder = Request.Builder().url(current).get()
                .header("User-Agent", "TsubakiReader/0.4")
            LegadoRequestRule.sourceHeaders(source.original).forEach { (key, value) ->
                if (key != "content-type" && key != "accept") builder.header(key, value)
            }
            builder.header("Accept", "image/png,image/jpeg")
            publicLoginPolicy?.checkRequest(current)
            LegadoRequestPacingRegistry.awaitTurn(current)
            val response = client.newCall(builder.build()).await()
            if (response.code in REDIRECT_CODES) {
                current = response.use {
                    LegadoRedirectPolicy.resolve(origin, it.request.url, it.code, it.header("Location"), "GET", null).url
                }
                require(++redirects <= MAX_REDIRECTS) { "Too many illustration redirects" }
                continue
            }
            return response.use {
                publicLoginPolicy?.checkStatus(it.code)
                if (!it.isSuccessful) throw LegadoSourceFailure.http(it.code, "Illustration HTTP ")
                val body = it.body ?: throw IOException("Empty illustration")
                val mime = body.contentType()?.let { type -> "${type.type}/${type.subtype}" }
                    ?: throw IOException("Missing illustration content type")
                require(mime in setOf("image/jpeg", "image/png")) { "Unsupported illustration type" }
                require(body.contentLength() <= budget) { "Illustration exceeds byte limit" }
                val out = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                body.byteStream().use { stream ->
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) break
                        require(out.size() <= budget - n) { "Illustration exceeds byte limit" }
                        out.write(buffer, 0, n)
                    }
                }
                val bytes = out.toByteArray()
                val bounds = inspectImage(bytes)
                require(bounds.mime == mime) { "Illustration decoder MIME mismatch" }
                NovelIllustration(mime, bytes, bounds.width, bounds.height)
            }
        }
    }

    private fun isTextual(media: okhttp3.MediaType): Boolean =
        media.type == "text" || (media.type == "application" &&
            (media.subtype in setOf("json", "xml", "xhtml+xml", "javascript", "ecmascript", "x-www-form-urlencoded") ||
                media.subtype.endsWith("+json") || media.subtype.endsWith("+xml")))

    private suspend fun fetch(url: String): String = fetchSpec(LegadoRequestRule.Spec(url, headers = LegadoRequestRule.sourceHeaders(source.original)))

    private suspend fun fetchSpec(spec: LegadoRequestRule.Spec): String = withContext(Dispatchers.IO) {
        var current = LegadoUrl.parse(spec.url)
        require(LegadoRedirectPolicy.isSameOrigin(origin, current)) { "Cross-origin book request is not supported" }
        var method = spec.method
        var requestBody = spec.body
        var redirects = 0
        while (true) {
            val builder = Request.Builder()
                .url(current)
                .header("Accept", "text/html,application/xhtml+xml,application/json")
                .header("User-Agent", "TsubakiReader/0.4")
            spec.headers.forEach { (key, value) -> builder.header(key, value) }
            if (method == "POST") {
                val type = (spec.headers["content-type"] ?: "application/x-www-form-urlencoded").toMediaType()
                builder.post(requireNotNull(requestBody).toRequestBody(type))
            } else builder.get()
            publicLoginPolicy?.checkRequest(current)
            LegadoRequestPacingRegistry.awaitTurn(current)
            val response = client.newCall(builder.build()).await()
            if (response.code in setOf(301, 302, 303, 307, 308)) {
                val target = response.use {
                    LegadoRedirectPolicy.resolve(
                        origin, it.request.url, it.code, it.header("Location"), method, requestBody,
                    )
                }
                require(++redirects <= MAX_REDIRECTS) { "Too many redirects" }
                current = target.url
                method = target.method
                requestBody = target.body
                continue
            }
            return@withContext response.use { finalResponse ->
                publicLoginPolicy?.checkStatus(finalResponse.code)
                if (!finalResponse.isSuccessful) throw LegadoSourceFailure.http(finalResponse.code)
                val body = finalResponse.body ?: throw IOException("Empty response")
                val media = body.contentType()
                if (media != null && media.type != "text" &&
                    !(media.type == "application" && (media.subtype == "xhtml+xml" ||
                        media.subtype == "json" || media.subtype.endsWith("+json")))) {
                    throw IOException("Unsupported response type")
                }
                if (body.contentLength() > MAX_BYTES) throw IOException("HTML exceeds size limit")
                val bytes = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                body.byteStream().use { stream ->
                    while (true) {
                        val n = stream.read(buffer)
                        if (n < 0) break
                        if (bytes.size() > MAX_BYTES - n) throw IOException("HTML exceeds size limit")
                        bytes.write(buffer, 0, n)
                    }
                }
                val charset = spec.charset?.name() ?: media?.charset()?.name()
                val raw = bytes.toByteArray()
                val decoded = raw.toString(spec.charset ?: media?.charset() ?: Charsets.UTF_8)
                val leading = decoded.trimStart().removePrefix("\uFEFF")
                if (leading.startsWith("{") || leading.startsWith("[")) decoded
                else Jsoup.parse(ByteArrayInputStream(raw), charset, current.toString()).outerHtml()
            }
        }
        throw IOException("Redirect loop")
    }

    companion object {
        private const val MAX_BYTES = 4 * 1024 * 1024
        private const val MAX_REDIRECTS = 5
        private const val MAX_AJAX_URL_CHARS = 4096
        private const val DEFAULT_AJAX_TIMEOUT_MS = 15000
        private const val MIN_AJAX_TIMEOUT_MS = 250
        private const val MAX_AJAX_TIMEOUT_MS = 30000
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}

/** Decoder metadata seam for JVM network regression tests; Android remains the production decoder. */
internal data class IllustrationBounds(val mime: String?, val width: Int, val height: Int)

internal fun androidIllustrationBounds(bytes: ByteArray): IllustrationBounds {
    val options = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    return IllustrationBounds(options.outMimeType, options.outWidth, options.outHeight)
}
