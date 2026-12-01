package org.koitharu.kotatsu.legado

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The user supplies all three URLs. No discovered links are fetched automatically. */
internal object WorkshopLiveSamples {
    private const val MAX_BYTES = 256 * 1024
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS).build()

    data class Path(val query: String, val search: String, val toc: String, val chapter: String)
    data class Samples(val path: Path, val searchHtml: String, val tocHtml: String, val chapterHtml: String)

    fun plan(form: WorkshopForm, query: String, toc: String, chapter: String): Path {
        val origin = LegadoUrl.parse(form.url)
        require(origin.isHttps && origin.encodedQuery == null && origin.fragment == null)
        require(SourceWorkshop.canSave(SourceWorkshop.validate(form.copy(
            bookList = ".book", bookName = "a", bookUrl = "a", author = "",
            chapterList = ".chapter", chapterName = "a", chapterUrl = "a", content = "#content"
        ).json())))
        val raw = Json.parseToJsonElement(form.json()) as JsonObject
        val spec = LegadoRequestRule.search(raw, query.trim(), 1)
        require(spec.method == "GET" && spec.headers.isEmpty())
        fun canonical(url: String): String {
            val target = LegadoUrl.parse(url)
            require(LegadoRedirectPolicy.isSameOrigin(origin, target) && target.fragment == null)
            return target.toString()
        }
        val path = Path(query.trim(), canonical(spec.url), canonical(toc), canonical(chapter))
        require(setOf(path.search, path.toc, path.chapter).size == 3)
        return path
    }

    suspend fun fetch(path: Path): Samples {
        val origin = LegadoUrl.parse(path.search)
        val urls = listOf(path.search, path.toc, path.chapter).map(LegadoUrl::parse)
        require(origin.isHttps && urls.all { LegadoRedirectPolicy.isSameOrigin(origin, it) && it.fragment == null })
        require(urls.distinct().size == 3)
        val pages = urls.map { fetchOne(it) }
        return Samples(path, pages[0], pages[1], pages[2])
    }

    private suspend fun fetchOne(url: HttpUrl): String = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url).get()
            .header("Accept", "text/html,application/xhtml+xml")
            .header("User-Agent", "TsubakiReader/SourceWorkshop").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("Sample connection failed"))
            }
            override fun onResponse(call: Call, response: Response) {
                try {
                    val html = response.use {
                        check(it.code == 200 && it.header("Content-Range") == null)
                        val body = it.body
                        val media = requireNotNull(body.contentType())
                        require(media.type == "text" && media.subtype == "html" ||
                            media.type == "application" && media.subtype == "xhtml+xml")
                        require(body.contentLength() <= MAX_BYTES)
                        val out = ByteArrayOutputStream()
                        body.byteStream().use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                require(out.size() <= MAX_BYTES - n)
                                out.write(buffer, 0, n)
                            }
                        }
                        val decoded = out.toByteArray().toString(media.charset(Charsets.UTF_8) ?: Charsets.UTF_8)
                        require(decoded.length in 1..SourceWorkshop.MAX_SAMPLE_CHARS)
                        decoded
                    }
                    if (continuation.isActive) continuation.resume(html)
                } catch (_: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(IOException("Sample response rejected"))
                }
            }
        })
    }

    /** Select candidates only if the real parser reproduces the explicitly supplied URL chain. */
    fun suggest(form: WorkshopForm, samples: Samples, candidates: WorkshopAiProtocol.Candidates): WorkshopAiProtocol.Proposal? {
        var attempts = 0
        for (s in candidates.search.indices) for (t in candidates.toc.indices) for (c in candidates.content.indices) {
            if (++attempts > 24) return null
            val result = runCatching {
                WorkshopAiProtocol.verify("""{"search":$s,"toc":$t,"content":$c}""", candidates,
                    form, samples.searchHtml, samples.tocHtml, samples.chapterHtml, samples.path)
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }
}
