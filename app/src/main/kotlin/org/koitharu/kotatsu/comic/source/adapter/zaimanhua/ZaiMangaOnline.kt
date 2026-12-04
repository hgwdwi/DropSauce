package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.koitharu.kotatsu.comic.source.ComicImageFormat
import org.koitharu.kotatsu.legado.ComicPageAsset
import org.koitharu.kotatsu.legado.LegadoCookieJar
import org.koitharu.kotatsu.legado.LegadoRedirectPolicy
import org.koitharu.kotatsu.legado.LegadoRequestPacingRegistry
import org.koitharu.kotatsu.legado.ZaiMangaSource
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Transport boundary makes the source adapter testable without live site requests. */
internal interface ZaiMangaTransport {
    suspend fun html(url: HttpUrl): String
    suspend fun json(url: HttpUrl): String
    suspend fun image(url: HttpUrl): Response
    fun clearCookies()
}

/**
 * Dedicated transport for the imported 再漫画 source. Cookies are isolated by source URL;
 * redirects, cross-origin API requests and unconfigured image hosts are rejected.
 */
internal class ZaiMangaOnline(
    private val cookieJar: CookieJar,
    private val cdn: HttpUrl? = null,
) : ZaiMangaTransport {
    private val client = OkHttpClient.Builder()
        .cookieJar(cookieJar)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    override suspend fun html(url: HttpUrl): String {
        requireSourceOrigin(url)
        LegadoRequestPacingRegistry.awaitTurn(url)
        val payload = fetch(url, setOf("text/html", "application/xhtml+xml"), MAX_HTML_BYTES)
        return payload.bytes.toString(payload.charset ?: Charsets.UTF_8)
            .also { require(it.isNotBlank() && it.length <= MAX_HTML_BYTES) }
    }

    override suspend fun json(url: HttpUrl): String {
        requireSourceOrigin(url)
        LegadoRequestPacingRegistry.awaitTurn(url)
        val payload = fetch(url, setOf("application/json"), MAX_JSON_BYTES)
        require(payload.charset == null || payload.charset == Charsets.UTF_8)
        return Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(payload.bytes))
            .toString()
    }

    override suspend fun image(url: HttpUrl): Response {
        requireImageOrigin(url)
        LegadoRequestPacingRegistry.awaitTurn(url)
        val payload = fetch(url, ComicImageFormat.ACCEPT.split(',').toSet(), ComicPageAsset.MAX_BYTES)
        val asset = ComicPageAsset.fromBytes(payload.mime, payload.bytes)
        val request = Request.Builder()
            .url(url)
            .get()
            .header("Accept", ComicImageFormat.ACCEPT)
            .header("User-Agent", USER_AGENT)
            .build()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(asset.bytes.toResponseBody(payload.mime.toMediaType()))
            .build()
    }

    override fun clearCookies() {
        (cookieJar as? LegadoCookieJar)?.clear()
    }

    private fun requireSourceOrigin(url: HttpUrl) {
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
        require(LegadoRedirectPolicy.isSameOrigin(ZaiMangaSource.base, url))
    }

    private fun requireImageOrigin(url: HttpUrl) {
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
        require(LegadoRedirectPolicy.isSameOrigin(ZaiMangaSource.base, url) ||
            (cdn != null && LegadoRedirectPolicy.isSameOrigin(cdn, url)))
    }

    private suspend fun fetch(url: HttpUrl, acceptedMime: Set<String>, maxBytes: Int): Payload =
        suspendCancellableCoroutine { continuation ->
            val request = Request.Builder()
                .url(url)
                .get()
                .header("Accept", acceptedMime.joinToString(","))
                .header("User-Agent", USER_AGENT)
                .build()
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(IOException("再漫画请求失败", error))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val payload = response.use { result ->
                            if (result.code != 200) throw IOException("Unexpected source HTTP status")
                            require(result.header("Content-Range") == null)
                            val body = requireNotNull(result.body)
                            val media = requireNotNull(body.contentType())
                            val mime = "${media.type}/${media.subtype}"
                            require(mime in acceptedMime) { "Unexpected source response type" }
                            val declared = body.contentLength()
                            require(declared != 0L && declared <= maxBytes.toLong()) { "Source response exceeds size limit" }
                            val initialCapacity = if (declared > 0L) minOf(declared.toInt(), 8192) else 8192
                            val output = ByteArrayOutputStream(initialCapacity)
                            val buffer = ByteArray(8192)
                            body.byteStream().use { input ->
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    require(output.size() <= maxBytes - count) { "Source response exceeds size limit" }
                                    output.write(buffer, 0, count)
                                }
                            }
                            if (declared >= 0L) require(output.size().toLong() == declared) { "Incomplete source response body" }
                            require(output.size() > 0) { "Empty source response body" }
                            Payload(mime, output.toByteArray(), media.charset())
                        }
                        if (continuation.isActive) continuation.resume(payload)
                    } catch (error: Exception) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                if (error is IOException) error else IOException("Source response rejected", error),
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
        const val MAX_HTML_BYTES = 512 * 1024
        const val MAX_JSON_BYTES = 512 * 1024
        const val USER_AGENT = "TsubakiReader/0.4"
    }
}
