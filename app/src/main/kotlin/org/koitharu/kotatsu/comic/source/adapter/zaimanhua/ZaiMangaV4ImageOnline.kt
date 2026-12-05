package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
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
import org.koitharu.kotatsu.legado.LegadoRequestPacingRegistry
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal fun interface ZaiMangaV4ImageTransport {
    suspend fun image(url: HttpUrl): Response
}

/**
 * Fetches only API-returned page URLs. Redirects are disabled and the final response is validated
 * and materialized before it reaches the shared reader pipeline.
 */
internal class ZaiMangaV4ImageOnline(
    private val tokenProvider: () -> String? = { null },
) : ZaiMangaV4ImageTransport {

    private val client = OkHttpClient.Builder()
        .dns(ComicPublicDns)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .build()

    override suspend fun image(url: HttpUrl): Response {
        require(isSafeZaiMangaV4ImageUrl(url)) { "拒绝不安全的再漫画图片地址" }
        LegadoRequestPacingRegistry.awaitTurn(url)
        val request = buildZaiMangaV4ImageRequest(url, tokenProvider())
        return suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(IOException("再漫画 V4 图片请求失败", error))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val materialized = response.use { result ->
                            require(result.code == 200) { "再漫画 V4 图片 HTTP 状态异常：${result.code}" }
                            require(result.request.url == url) { "再漫画 V4 图片请求地址发生变化" }
                            require(result.header("Content-Range") == null)
                            val body = requireNotNull(result.body)
                            val media = requireNotNull(body.contentType())
                            val mime = "${media.type}/${media.subtype}"
                            require(mime in ComicImageFormat.ACCEPT.split(',').map(String::trim)) {
                                "再漫画 V4 返回了非图片内容"
                            }
                            val declared = body.contentLength()
                            require(declared != 0L && declared <= ComicPageAsset.MAX_BYTES.toLong()) {
                                "再漫画 V4 图片超过大小限制"
                            }
                            val output = ByteArrayOutputStream(
                                if (declared > 0L) minOf(declared.toInt(), 8192) else 8192,
                            )
                            val buffer = ByteArray(8192)
                            body.byteStream().use { input ->
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    require(output.size() <= ComicPageAsset.MAX_BYTES - count) {
                                        "再漫画 V4 图片超过大小限制"
                                    }
                                    output.write(buffer, 0, count)
                                }
                            }
                            if (declared >= 0L) require(output.size().toLong() == declared) {
                                "再漫画 V4 图片数据不完整"
                            }
                            val asset = ComicPageAsset.fromBytes(mime, output.toByteArray())
                            Response.Builder()
                                .request(request)
                                .protocol(Protocol.HTTP_1_1)
                                .code(200)
                                .message("OK")
                                .body(asset.bytes.toResponseBody(mime.toMediaType()))
                                .build()
                        }
                        if (continuation.isActive) continuation.resume(materialized)
                        else materialized.close()
                    } catch (error: Exception) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                if (error is IOException) error else IOException("再漫画 V4 图片响应被拒绝", error),
                            )
                        }
                    }
                }
            })
        }
    }

}

internal fun buildZaiMangaV4ImageRequest(url: HttpUrl, suppliedToken: String?): Request {
    require(isSafeZaiMangaV4ImageUrl(url))
    val builder = Request.Builder()
        .url(url)
        .get()
        .header("Accept", ComicImageFormat.ACCEPT)
        .header("Referer", "https://www.zaimanhua.com/")
        .header("User-Agent", "Mozilla/5.0 (Linux; Android) Mobile")
    // Never disclose the API bearer token to a third-party CDN. It is sent only when
    // the page image itself is served by the fixed V4 API origin.
    if (url.host == ZaiMangaV4Contract.apiBase.host) {
        suppliedToken?.trim()?.takeIf(String::isNotEmpty)?.let { token ->
            require(isValidZaiMangaV4Token(token))
            builder.header("Authorization", "Bearer $token")
        }
    }
    return builder.build()
}

internal fun isSafeZaiMangaV4ImageUrl(url: HttpUrl): Boolean {
    val host = url.host.lowercase()
    return url.isHttps &&
        url.port == 443 &&
        url.username.isEmpty() &&
        url.password.isEmpty() &&
        url.fragment == null &&
        host.contains('.') &&
        !host.endsWith(".local") &&
        !host.endsWith(".localhost") &&
        !host.endsWith(".internal") &&
        !host.matches(Regex("[0-9.]+")) &&
        !host.contains(':')
}
