package org.koitharu.kotatsu.comic.source.adapter.dumanwu

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.koitharu.kotatsu.comic.source.ComicImageFormat
import org.koitharu.kotatsu.comic.source.ComicPublicDns
import org.koitharu.kotatsu.legado.ComicPageAsset
import org.koitharu.kotatsu.legado.LegadoRedirectPolicy
import org.koitharu.kotatsu.legado.LegadoRequestPacingRegistry
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal interface DumanwuTransport {
    suspend fun htmlGet(url: HttpUrl): String
    suspend fun htmlPostForm(url: HttpUrl, fields: Map<String, String>): String
    suspend fun jsonPostForm(url: HttpUrl, fields: Map<String, String>, referer: HttpUrl? = null): String
    suspend fun image(url: HttpUrl, referer: HttpUrl? = null): Response
}

/** No cookie persistence: the imported source explicitly disables its cookie jar. */
internal class DumanwuOnline(
    private val base: HttpUrl,
) : DumanwuTransport {
    private val client = OkHttpClient.Builder()
        .cookieJar(CookieJar.NO_COOKIES)
        .dns(ComicPublicDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    override suspend fun htmlGet(url: HttpUrl): String {
        requireSiteOrigin(url)
        LegadoRequestPacingRegistry.awaitTurn(url)
        val payload = fetch(url, "GET", null, setOf("text/html", "application/xhtml+xml"), MAX_HTML_BYTES)
        return payload.bytes.toString(payload.charset ?: Charsets.UTF_8)
            .also { require(it.isNotBlank() && it.length <= MAX_HTML_BYTES) }
    }

    override suspend fun htmlPostForm(url: HttpUrl, fields: Map<String, String>): String {
        requireSiteOrigin(url)
        LegadoRequestPacingRegistry.awaitTurn(url)
        val payload = fetch(
            url, "POST", formBody(fields), setOf("text/html", "application/xhtml+xml"), MAX_HTML_BYTES,
        )
        return payload.bytes.toString(payload.charset ?: Charsets.UTF_8)
            .also { require(it.isNotBlank() && it.length <= MAX_HTML_BYTES) }
    }

    override suspend fun jsonPostForm(url: HttpUrl, fields: Map<String, String>, referer: HttpUrl?): String {
        requireSiteOrigin(url)
        referer?.let(::requireSiteOrigin)
        LegadoRequestPacingRegistry.awaitTurn(url)
        val payload = fetch(
            url, "POST", formBody(fields), setOf("application/json", "text/plain", "text/html"), MAX_JSON_BYTES,
            referer = referer,
        )
        require(payload.charset == null || payload.charset == Charsets.UTF_8)
        return Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(payload.bytes))
            .toString()
    }

    override suspend fun image(url: HttpUrl, referer: HttpUrl?): Response {
        requireImageOrigin(url)
        referer?.let(::requireSiteOrigin)
        LegadoRequestPacingRegistry.awaitTurn(url)
        val payload = fetch(url, "GET", null, ComicImageFormat.ACCEPT.split(',').toSet(), ComicPageAsset.MAX_BYTES, referer = referer)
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

    private fun formBody(fields: Map<String, String>): FormBody {
        require(fields.isNotEmpty() && fields.size <= 8)
        val builder = FormBody.Builder()
        fields.forEach { (key, value) ->
            require(key.matches(Regex("[A-Za-z0-9_-]{1,64}")))
            require(value.length <= 512 && value.none { it.isISOControl() })
            builder.add(key, value)
        }
        return builder.build()
    }

    private fun requireSiteOrigin(url: HttpUrl) {
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
        require(LegadoRedirectPolicy.isSameOrigin(base, url))
    }

    private fun requireImageOrigin(url: HttpUrl) {
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
        require(LegadoRedirectPolicy.isSameOrigin(base, url) || DumanwuSource.isAllowedHost(url.host))
    }

    private suspend fun fetch(
        url: HttpUrl,
        method: String,
        body: FormBody?,
        acceptedMime: Set<String>,
        maxBytes: Int,
        referer: HttpUrl? = null,
    ): Payload = suspendCancellableCoroutine { continuation ->
        val requestBuilder = Request.Builder()
            .url(url)
            .header("Accept", acceptedMime.joinToString(","))
            .header("User-Agent", USER_AGENT)
            .header("sec-ch-ua", SEC_CH_UA)
            .header("sec-ch-ua-mobile", "?1")
            .header("sec-ch-ua-platform", "\"Android\"")
            .header("cache-control", "max-age=0")
            .header("accept-language", "zh-CN,zh;q=0.9,en-US;q=0.8,en;q=0.7")
        referer?.let { requestBuilder.header("Referer", it.toString()) }
        if (method == "POST") {
            requestBuilder.header("X-Requested-With", "XMLHttpRequest")
            requestBuilder.post(requireNotNull(body))
        } else {
            requestBuilder.get()
        }
        val call = client.newCall(requestBuilder.build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, error: IOException) {
                if (continuation.isActive) {
                    continuation.resumeWithException(IOException("读漫屋请求失败", error))
                }
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val payload = response.use { result ->
                        if (result.code != 200) throw IOException("Unexpected 读漫屋 HTTP status")
                        require(result.header("Content-Range") == null)
                        val responseBody = requireNotNull(result.body)
                        val media = requireNotNull(responseBody.contentType())
                        val mime = "${media.type}/${media.subtype}"
                        require(mime in acceptedMime) { "Unexpected 读漫屋 response type" }
                        val declared = responseBody.contentLength()
                        require(declared != 0L && declared <= maxBytes.toLong()) {
                            "读漫屋 response exceeds size limit"
                        }
                        val output = ByteArrayOutputStream(
                            if (declared > 0L) minOf(declared.toInt(), 8192) else 8192,
                        )
                        val buffer = ByteArray(8192)
                        responseBody.byteStream().use { input ->
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(output.size() <= maxBytes - count) {
                                    "读漫屋 response exceeds size limit"
                                }
                                output.write(buffer, 0, count)
                            }
                        }
                        if (declared >= 0L) require(output.size().toLong() == declared) {
                            "Incomplete 读漫屋 response"
                        }
                        require(output.size() > 0)
                        Payload(mime, output.toByteArray(), media.charset())
                    }
                    if (continuation.isActive) continuation.resume(payload)
                } catch (error: Exception) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(
                            if (error is IOException) error else IOException("读漫屋 response rejected", error),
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
        const val MAX_JSON_BYTES = 512 * 1024
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36 Edg/133.0.0.0"
        const val SEC_CH_UA = "\"Not A(Brand\";v=\"99\", \"Android WebView\";v=\"121\", \"Chromium\";v=\"121\""
    }
}
