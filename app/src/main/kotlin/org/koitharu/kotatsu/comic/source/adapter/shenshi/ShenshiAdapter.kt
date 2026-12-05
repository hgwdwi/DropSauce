package org.koitharu.kotatsu.comic.source.adapter.shenshi

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.koitharu.kotatsu.comic.source.ComicAdapterSearchPage
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicImageFormat
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicPageContent
import org.koitharu.kotatsu.comic.source.ComicPageContentProvider
import org.koitharu.kotatsu.comic.source.ComicSourceAdapter
import org.koitharu.kotatsu.comic.source.ComicSourceCapability
import org.koitharu.kotatsu.comic.source.ComicSourceDescriptor
import org.koitharu.kotatsu.comic.source.ComicSourceKind
import org.koitharu.kotatsu.comic.source.ComicSourceTrust
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.legado.ComicPageAsset
import org.koitharu.kotatsu.legado.LegadoRequestPacingRegistry
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val SHENSHI_SOURCE_ID = "legado:shenshi"

internal interface ShenshiTransport {
    suspend fun htmlGet(url: HttpUrl): String
    suspend fun image(url: HttpUrl, referer: HttpUrl): Response
}

/** Native adapter for the imported source's non-authenticated search and album image path. */
internal class ShenshiAdapter(
    private val base: HttpUrl,
    enabled: Boolean,
    private val ensureSourceEnabled: suspend () -> Unit,
    private val allowed: () -> Boolean,
    private val transport: ShenshiTransport = ShenshiOnline(base),
) : ComicSourceAdapter, ComicPageContentProvider {

    private val knownPages = LinkedHashSet<ComicPage>()

    init {
        // Imported rule: 6 requests per 1200 ms. Use the same conservative pacing.
        LegadoRequestPacingRegistry.register(base, 200L)
    }

    override val descriptor = ComicSourceDescriptor(
        id = SHENSHI_SOURCE_ID,
        name = "绅士漫画",
        kind = ComicSourceKind.LEGADO_RULE,
        enabled = enabled,
        trust = ComicSourceTrust.UNVERIFIED,
        capabilities = setOf(
            ComicSourceCapability.SEARCH,
            ComicSourceCapability.CHAPTERS,
            ComicSourceCapability.PAGES,
            ComicSourceCapability.FILTERS,
            ComicSourceCapability.PAGINATION,
        ),
        language = "zh",
        homepage = base.toString(),
    )

    private suspend fun ensureAvailable() {
        currentCoroutineContext().ensureActive()
        check(descriptor.enabled && allowed()) { "绅士漫画来源当前不可用" }
        ensureSourceEnabled()
        currentCoroutineContext().ensureActive()
        check(allowed()) { "漫画来源权限已变化" }
    }

    override suspend fun search(query: String): List<ComicWork> = searchPage(query, null).works

    override suspend fun searchPage(
        query: String,
        continuationToken: String?,
    ): ComicAdapterSearchPage {
        require(query.isNotBlank() && query.length <= 256 && query.none { it.isISOControl() })
        val page = continuationToken?.toIntOrNull() ?: 1
        require(page in 1..1000 && (continuationToken == null || page.toString() == continuationToken)) {
            "Invalid 绅士漫画 page token"
        }
        ensureAvailable()
        val request = ShenshiSource.searchRequest(base, query, page)
        val html = transport.htmlGet(request.url)
        ensureAvailable()
        val works = ShenshiSource.searchItems(html, request.url, base, request.mode).map {
            ComicWork(SHENSHI_SOURCE_ID, it.title, it.url)
        }
        val nextPage = ShenshiSource.nextPage(html, request.url, base, page)
        return ComicAdapterSearchPage(
            works = works.take(MAX_RESULTS_PER_PAGE),
            nextToken = nextPage?.toString(),
            totalCount = null,
        )
    }

    override suspend fun chapters(work: ComicWork): List<ComicChapter> {
        require(work.sourceId == SHENSHI_SOURCE_ID)
        val workUrl = org.koitharu.kotatsu.legado.LegadoUrl.parse(work.url)
        ShenshiSource.requireSiteOrigin(workUrl, base)
        ensureAvailable()
        return listOf(
            ComicChapter(
                sourceId = SHENSHI_SOURCE_ID,
                workUrl = work.url,
                title = ShenshiSource.singleChapterTitle(),
                url = work.url,
                ordinal = 0,
            ),
        )
    }

    override suspend fun pages(chapter: ComicChapter): List<ComicPage> {
        require(chapter.sourceId == SHENSHI_SOURCE_ID)
        val chapterUrl = org.koitharu.kotatsu.legado.LegadoUrl.parse(chapter.url)
        ShenshiSource.requireSiteOrigin(chapterUrl, base)
        ensureAvailable()
        val html = transport.htmlGet(chapterUrl)
        ensureAvailable()
        val urls = ShenshiSource.pageUrls(html, chapterUrl, base)
        urls.forEach { imageUrl ->
            LegadoRequestPacingRegistry.register(
                org.koitharu.kotatsu.legado.LegadoUrl.parse(imageUrl),
                REQUEST_INTERVAL_MS,
            )
        }
        val pages = urls.mapIndexed { index, url ->
            ComicPage(SHENSHI_SOURCE_ID, chapter.url, url, index)
        }
        synchronized(knownPages) {
            knownPages.addAll(pages)
            while (knownPages.size > MAX_PAGE_REFERENCES) {
                val iterator = knownPages.iterator()
                iterator.next()
                iterator.remove()
            }
        }
        return pages
    }

    override suspend fun loadPageContent(page: ComicPage): ComicPageContent {
        require(page.sourceId == SHENSHI_SOURCE_ID)
        require(synchronized(knownPages) { page in knownPages }) {
            "漫画图片不属于当前绅士漫画来源会话"
        }
        val url = org.koitharu.kotatsu.legado.LegadoUrl.parse(page.url)
        require(ShenshiSource.isAllowedImageUrl(url, base))
        ensureAvailable()
        val response = transport.image(url, base)
        try {
            require(response.request.url == url)
            ensureAvailable()
            return ComicPageContent(url = page.url, response = response)
        } catch (error: Throwable) {
            runCatching { response.close() }
            throw error
        }
    }

    private companion object {
        const val MAX_PAGE_REFERENCES = 512
        const val REQUEST_INTERVAL_MS = 200L
        const val MAX_RESULTS_PER_PAGE = 20
    }
}

/** Reject loopback, private, link-local, multicast, documentation and reserved DNS targets. */
private object ShenshiPublicDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val addresses = Dns.SYSTEM.lookup(hostname)
        require(addresses.isNotEmpty() && addresses.all(::isPublicAddress)) {
            "Only public internet addresses are supported"
        }
        return addresses
    }

    private fun isPublicAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress ||
            address.isLinkLocalAddress || address.isSiteLocalAddress || address.isMulticastAddress) {
            return false
        }
        val bytes = address.address
        if (bytes.size == 4) {
            val a = bytes[0].toInt() and 0xff
            val b = bytes[1].toInt() and 0xff
            val c = bytes[2].toInt() and 0xff
            if (a == 0 || a == 10 || a == 127 || a >= 224) return false
            if (a == 100 && b in 64..127) return false
            if (a == 169 && b == 254) return false
            if (a == 172 && b in 16..31) return false
            if (a == 192 && (b == 0 || b == 168)) return false
            if (a == 198 && b in 18..19) return false
            if (a == 198 && b == 51 && c == 100) return false
            if (a == 203 && b == 0 && c == 113) return false
            return true
        }
        if (bytes.size == 16) {
            val first = bytes[0].toInt() and 0xff
            if ((first and 0xe0) != 0x20) return false
            if (first == 0x20 && bytes[1] == 0x01.toByte() &&
                bytes[2] == 0x0d.toByte() && bytes[3] == 0xb8.toByte()) return false
            return true
        }
        return false
    }
}

/** Stateless, redirect-closed transport. No imported headers, cookies, or JavaScript are persisted. */
internal class ShenshiOnline(
    private val base: HttpUrl,
) : ShenshiTransport {

    private val client = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .dns(ShenshiPublicDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    override suspend fun htmlGet(url: HttpUrl): String {
        ShenshiSource.requireSiteOrigin(url, base)
        LegadoRequestPacingRegistry.awaitTurn(url)
        val payload = fetch(
            url,
            setOf("text/html", "application/xhtml+xml"),
            MAX_HTML_BYTES,
            referer = base,
        )
        val text = payload.bytes.toString(payload.charset ?: Charsets.UTF_8)
        require(text.isNotBlank() && text.length <= MAX_HTML_BYTES)
        return text
    }

    override suspend fun image(url: HttpUrl, referer: HttpUrl): Response {
        require(ShenshiSource.isAllowedImageUrl(url, base))
        ShenshiSource.requireSiteOrigin(referer, base)
        LegadoRequestPacingRegistry.awaitTurn(url)
        val payload = fetch(
            url,
            ComicImageFormat.ACCEPT.split(',').toSet(),
            ComicPageAsset.MAX_BYTES,
            referer = referer,
        )
        val asset = ComicPageAsset.fromBytes(payload.mime, payload.bytes)
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", ComicImageFormat.ACCEPT)
            .header("User-Agent", USER_AGENT)
            .header("Referer", referer.toString())
            .build()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(asset.bytes.toResponseBody(payload.mime.toMediaType()))
            .build()
    }

    private suspend fun fetch(
        url: HttpUrl,
        acceptedMime: Set<String>,
        maxBytes: Int,
        referer: HttpUrl,
    ): Payload = suspendCancellableCoroutine { continuation ->
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", acceptedMime.joinToString(","))
            .header("User-Agent", USER_AGENT)
            .header("sec-ch-ua", SEC_CH_UA)
            .header("sec-ch-ua-mobile", "?1")
            .header("sec-ch-ua-platform", "\"Android\"")
            .header("cache-control", "max-age=0")
            .header("accept-language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Referer", referer.toString())
            .build()
        val call = client.newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(IOException("绅士漫画请求失败", e))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val payload = response.use { result ->
                        if (result.code != 200) throw IOException("Unexpected 绅士漫画 HTTP status")
                        require(result.header("Content-Range") == null)
                        val body = requireNotNull(result.body)
                        val media = requireNotNull(body.contentType())
                        val mime = "${media.type}/${media.subtype}"
                        require(mime in acceptedMime) { "Unexpected 绅士漫画 response type" }
                        val declared = body.contentLength()
                        require(declared != 0L && declared <= maxBytes.toLong()) {
                            "绅士漫画 response exceeds size limit"
                        }
                        val output = ByteArrayOutputStream(
                            if (declared > 0L) minOf(declared.toInt(), 8192) else 8192,
                        )
                        val buffer = ByteArray(8192)
                        body.byteStream().use { input ->
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(output.size() <= maxBytes - count) {
                                    "绅士漫画 response exceeds size limit"
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                        if (declared >= 0L) require(output.size().toLong() == declared) {
                            "Incomplete 绅士漫画 response"
                        }
                        require(output.size() > 0)
                        Payload(mime, output.toByteArray(), media.charset())
                    }
                    if (continuation.isActive) continuation.resume(payload)
                } catch (error: Exception) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            if (error is IOException) error else IOException("绅士漫画 response rejected", error),
                        )
                    }
                }
            }
        })
    }

    private data class Payload(
        val mime: String,
        val bytes: ByteArray,
        val charset: java.nio.charset.Charset?,
    )

    private companion object {
        const val MAX_HTML_BYTES = 1024 * 1024
        const val USER_AGENT =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/132.0.0.0 Safari/537.36 Edg/132.0.2957.129"
        const val SEC_CH_UA =
            "'Microsoft Edge';v='131', 'Chromium';v='131', 'Not_A Brand';v='24'"
    }
}
