package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.koitharu.kotatsu.legado.LegadoRequestPacingRegistry
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * V4 API transport boundary. The token provider must return only a token obtained through the
 * user's legitimate account flow; this class never logs, persists, or manufactures credentials.
 */
internal fun interface ZaiMangaV4Transport {
    suspend fun json(url: HttpUrl): String
}

/** Dedicated, redirect-free transport for the V4 API host. */
internal class ZaiMangaV4Online(
    private val tokenProvider: () -> String? = { null },
) : ZaiMangaV4Transport {

    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(18, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    override suspend fun json(url: HttpUrl): String {
        requireV4ApiUrl(url)
        LegadoRequestPacingRegistry.awaitTurn(url)
        val request = buildZaiMangaV4Request(url, tokenProvider())
        return execute(request)
    }

    private suspend fun execute(request: Request): String =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) {
                        continuation.resumeWithException(IOException("再漫画 V4 网络请求失败", error))
                    }
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val bodyText = response.use { result ->
                            when (result.code) {
                                200 -> Unit
                                401, 403 -> throw IOException("再漫画 V4 认证失败，请检查账户授权")
                                429 -> throw IOException("再漫画 V4 请求过于频繁，请稍后重试")
                                else -> throw IOException("再漫画 V4 HTTP 请求失败：${result.code}")
                            }
                            require(result.header("Content-Range") == null)
                            val body = requireNotNull(result.body)
                            val media = requireNotNull(body.contentType())
                            require(media.type == "application" && media.subtype in setOf("json", "problem+json"))
                            require(media.charset() == null || media.charset() == Charsets.UTF_8)
                            val declared = body.contentLength()
                            require(declared != 0L && declared <= MAX_JSON_BYTES.toLong()) {
                                "再漫画 V4 响应超过大小限制"
                            }
                            val bytes = body.byteStream().use { input ->
                                val output = java.io.ByteArrayOutputStream(
                                    if (declared > 0L) minOf(declared.toInt(), 8192) else 8192,
                                )
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    require(output.size() <= MAX_JSON_BYTES - count) {
                                        "再漫画 V4 响应超过大小限制"
                                    }
                                    output.write(buffer, 0, count)
                                }
                                output.toByteArray()
                            }
                            if (declared >= 0L) require(bytes.size.toLong() == declared) {
                                "再漫画 V4 响应不完整"
                            }
                            require(bytes.isNotEmpty())
                            Charsets.UTF_8.newDecoder()
                                .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                                .decode(java.nio.ByteBuffer.wrap(bytes))
                                .toString()
                        }
                        if (continuation.isActive) continuation.resume(bodyText)
                    } catch (error: Exception) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                if (error is IOException) error else IOException("再漫画 V4 响应被拒绝", error),
                            )
                        }
                    }
                }
            })
        }

    private companion object {
        const val MAX_JSON_BYTES = 2 * 1024 * 1024
    }
}

/** Pure request builder, exposed internally so auth/header policy can be regression-tested. */
internal fun buildZaiMangaV4Request(url: HttpUrl, suppliedToken: String?): Request {
    requireV4ApiUrl(url)
    val versionedUrl = url.newBuilder()
        .addQueryParameterIfAbsent("_v", "2.3.4")
        .build()
    val request = Request.Builder()
        .url(versionedUrl)
        .get()
        .header("Accept", "application/json")
        .header("Platform", "h5")
        .header("User-Agent", "Dart/3.4 (dart:io)")
    val token = suppliedToken?.trim()?.takeIf { it.isNotEmpty() }
    if (token != null) {
        require(isValidZaiMangaV4Token(token)) {
            "账户 Token 格式无效"
        }
        request.header("Authorization", "Bearer $token")
    }
    return request.build()
}

private fun HttpUrl.Builder.addQueryParameterIfAbsent(name: String, value: String): HttpUrl.Builder =
    apply { if (build().queryParameter(name) == null) addQueryParameter(name, value) }

private fun requireV4ApiUrl(url: HttpUrl) {
    require(url.isHttps && url.host == ZaiMangaV4Contract.apiBase.host &&
        url.port == ZaiMangaV4Contract.apiBase.port && url.username.isEmpty() &&
        url.password.isEmpty() && url.fragment == null &&
        url.encodedPath.startsWith("/app/v1/")) {
        "拒绝非再漫画 V4 API 地址"
    }
}

