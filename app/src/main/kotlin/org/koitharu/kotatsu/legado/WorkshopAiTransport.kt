package org.koitharu.kotatsu.legado

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.Proxy
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Explicit requests only. Never use reader cookies, redirects, automatic retries or model-supplied URLs. */
internal object WorkshopAiTransport {
    private const val MAX_BYTES = 256 * 1024
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(60, TimeUnit.SECONDS).build()
    private val localClient = client.newBuilder().proxy(Proxy.NO_PROXY).build()

    class Config private constructor(val base: HttpUrl, val model: String, private val key: String) {
        fun request(path: String): Request.Builder {
            require(path == "models" || path == "chat/completions")
            val target = base.newBuilder().addPathSegments(path).build()
            return Request.Builder().url(target).header("Accept", "application/json").apply {
                if (key.isNotEmpty()) header("Authorization", "Bearer $key")
            }
        }

        companion object {
            fun create(raw: String, model: String, key: String, allowLocalHttp: Boolean): Config {
                val base = LegadoUrl.parse(raw)
                require(base.encodedQuery == null && base.fragment == null)
                require(model.isNotBlank() && model.length <= 200 && model.none { it.isISOControl() })
                require(key.length <= 2048 && key.all { it.code in 33..126 })
                if (!base.isHttps) {
                    require(allowLocalHttp && key.isEmpty() && isLocalLiteral(base.host)) {
                        "Plain HTTP is limited to explicitly approved local IPs without credentials"
                    }
                }
                val normalized = base.newBuilder().apply {
                    if (base.encodedPath.endsWith("/")) removePathSegment(base.pathSize - 1)
                }.build()
                return Config(normalized, model, key)
            }
        }
    }

    internal fun isLocalLiteral(host: String): Boolean {
        if (host == "::1") return true
        val parts = host.split(".")
        if (parts.size != 4 || parts.any { it.isEmpty() || it.length > 3 || it.any { c -> c !in '0'..'9' } }) return false
        val ip = parts.map { it.toInt() }
        if (ip.any { it !in 0..255 }) return false
        return ip[0] == 127 || ip[0] == 10 || (ip[0] == 172 && ip[1] in 16..31) ||
            (ip[0] == 192 && ip[1] == 168) || (ip[0] == 100 && ip[1] in 64..127)
    }

    suspend fun test(config: Config): Boolean {
        val json = execute(config, config.request("models").get().build())
        val data = json["data"] as? JsonArray ?: error("Invalid model list")
        return data.any { (it as? JsonObject)?.get("id") == JsonPrimitive(config.model) }
    }

    internal fun payload(model: String, candidates: WorkshopAiProtocol.Candidates): String =
        payload(model, WorkshopAiProtocol.SYSTEM_PROMPT, WorkshopAiProtocol.request(candidates))

    internal fun payload(model: String, prompt: String, candidateData: String): String = buildJsonObject {
        put("model", model)
        put("stream", false)
        put("max_tokens", 256)
        put("messages", buildJsonArray {
            add(buildJsonObject { put("role", "system"); put("content", prompt) })
            add(buildJsonObject { put("role", "user"); put("content", candidateData) })
        })
    }.toString()

    suspend fun generate(config: Config, candidates: WorkshopAiProtocol.Candidates): String {
        val body = payload(config.model, candidates).toRequestBody("application/json; charset=utf-8".toMediaType())
        return extract(execute(config, config.request("chat/completions").post(body).build()))
    }

    suspend fun generateManga(config: Config, candidates: MangaWorkshopAi.Candidates): String {
        val body = payload(config.model, MangaWorkshopAi.PROMPT, MangaWorkshopAi.request(candidates))
            .toRequestBody("application/json; charset=utf-8".toMediaType())
        return extract(execute(config, config.request("chat/completions").post(body).build()))
    }

    internal fun extract(json: JsonObject): String {
        val choices = json["choices"] as? JsonArray ?: error("Missing choices")
        val choice = choices.singleOrNull() as? JsonObject ?: error("Expected one choice")
        val reason = choice["finish_reason"] as? JsonPrimitive
        require(reason == JsonPrimitive("stop")) { "Incomplete model output" }
        val message = choice["message"] as? JsonObject ?: error("Missing message")
        val text = message["content"] as? JsonPrimitive ?: error("Missing content")
        require(text.isString && text.content.length in 1..WorkshopAiProtocol.MAX_RESPONSE)
        return text.content
    }

    private suspend fun execute(config: Config, request: Request): JsonObject = suspendCancellableCoroutine { continuation ->
        val call = (if (config.base.isHttps) client else localClient).newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("AI connection failed"))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val parsed = response.use {
                        check(it.code == 200) { "AI HTTP ${it.code}" }
                        val body = it.body
                        require(body.contentLength() <= MAX_BYTES)
                        val bytes = ByteArrayOutputStream()
                        body.byteStream().use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                require(bytes.size() <= MAX_BYTES - count)
                                bytes.write(buffer, 0, count)
                            }
                        }
                        parse(bytes.toString(Charsets.UTF_8.name()))
                    }
                    if (continuation.isActive) continuation.resume(parsed)
                } catch (_: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(IOException("AI response failed validation"))
                }
            }
        })
    }

    internal fun parse(raw: String): JsonObject {
        require(raw.length <= MAX_BYTES)
        var depth = 0
        var quoted = false
        var escaped = false
        for (c in raw) {
            if (quoted) {
                if (escaped) escaped = false
                else if (c == '\\') escaped = true
                else if (c == '"') quoted = false
            } else when (c) {
                '"' -> quoted = true
                '{', '[' -> { depth++; require(depth <= 24) }
                '}', ']' -> { depth--; require(depth >= 0) }
            }
        }
        require(depth == 0 && !quoted)
        return Json.parseToJsonElement(raw) as? JsonObject ?: error("Expected JSON object")
    }
}
