package org.koitharu.kotatsu.legado

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import eu.kanade.tachiyomi.network.HttpException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.koitharu.kotatsu.comic.source.ComicPageContent
import org.koitharu.kotatsu.comic.source.ComicImageFormat
import org.koitharu.kotatsu.core.image.BitmapDecoderCompat
import org.koitharu.kotatsu.local.data.input.NovelIllustration
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** No automatic redirects, cookies, scripts, referers, or background prefetch. */
internal object MangaWorkshopOnline {
    private val client = OkHttpClient.Builder()
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS).build()

    data class Chapter(val source: MangaWorkshopSource.Source, val url: String,
        val cdn: HttpUrl?, val pages: List<String>)
    data class ImagePreview(val bitmap: Bitmap, val width: Int, val height: Int, val bytes: Int)

    sealed interface PagePreview {
        val cacheWeight: Long

        data class BitmapPage(val image: ImagePreview) : PagePreview {
            override val cacheWeight: Long get() = image.bitmap.allocationByteCount.toLong()
        }

        data class TiledPage(val asset: ComicPageAsset, val plan: ComicPageTilePlan) : PagePreview {
            override val cacheWeight: Long get() = asset.bytes.size.toLong()
        }
    }

    fun chapterUrl(source: MangaWorkshopSource.Source, raw: String): HttpUrl {
        require(source.base.host != "example.invalid" && !source.base.host.endsWith(".example.invalid"))
        val url = LegadoUrl.parse(raw)
        require(url.isHttps && url.fragment == null && LegadoRedirectPolicy.isSameOrigin(source.base, url))
        return url
    }

    suspend fun chapter(source: MangaWorkshopSource.Source, raw: String, cdn: HttpUrl?): Chapter {
        val url = chapterUrl(source, raw)
        val html = html(url)
        return withContext(Dispatchers.Default) {
            Chapter(source, url.toString(), cdn, MangaWorkshopSource.imagePages(source, html, url.toString(), cdn))
        }
    }

    suspend fun search(
        source: MangaWorkshopSource.Source,
        query: String,
        pageNumber: Int = 1,
    ): List<MangaWorkshopSource.Item> {
        val url = chapterUrl(source, MangaWorkshopSource.searchUrl(source, query, pageNumber))
        val html = html(url)
        return withContext(Dispatchers.Default) { MangaWorkshopSource.searchItems(source, html, url.toString()) }
    }

    suspend fun directory(source: MangaWorkshopSource.Source, bookUrl: String): List<MangaWorkshopSource.Item> {
        val url = chapterUrl(source, bookUrl)
        val html = html(url)
        return withContext(Dispatchers.Default) { MangaWorkshopSource.chapterItems(source, html, url.toString()) }
    }

    internal suspend fun html(url: HttpUrl): String {
        val response = get(url, "text/html,application/xhtml+xml", 256 * 1024)
        return decodeHtml(response)
    }

    private fun decodeHtml(response: Payload): String {
        require(response.mime in setOf("text/html", "application/xhtml+xml"))
        val decoded = response.bytes.toString(response.charset ?: Charsets.UTF_8)
        require(decoded.length in 1..SourceWorkshop.MAX_SAMPLE_CHARS)
        return decoded
    }

    /** Bounded UTF-8 JSON document; the adapter validates origin before calling this transport. */
    internal suspend fun jsonDocument(url: HttpUrl): String {
        val response = get(url, "application/json", MangaJsonResponse.MAX_BYTES)
        return decodeJson(response)
    }

    private fun decodeJson(response: Payload): String {
        require(response.mime == "application/json")
        require(response.charset == null || response.charset == Charsets.UTF_8)
        return Charsets.UTF_8.newDecoder()
            .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
            .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
            .decode(java.nio.ByteBuffer.wrap(response.bytes)).toString()
    }

    /** Search-only, one bounded form field; never used for login, directory or image requests. */
    internal suspend fun postSearchDocument(url: HttpUrl, form: FormBody, html: Boolean): String {
        require(form.size == 1 && form.contentLength() in 1L..4096L)
        require(form.name(0).matches(Regex("[A-Za-z_][A-Za-z0-9_-]{0,63}")))
        require(form.name(0) !in url.queryParameterNames)
        val value = form.value(0)
        require(value.isNotBlank() && value.length <= 256 && value.none { it.isISOControl() })
        return if (html) decodeHtml(get(url, "text/html,application/xhtml+xml", 256 * 1024, form))
        else decodeJson(get(url, "application/json", MangaJsonResponse.MAX_BYTES, form))
    }

    /** One explicitly selected page per request. URLs cannot be substituted by the UI. */
    suspend fun image(chapter: Chapter, index: Int, maxSide: Int = 1024): ImagePreview {
        require(maxSide in setOf(1024, 2048))
        val url = MangaWorkshopSource.imageTarget(chapter.source, LegadoUrl.parse(chapter.url),
            chapter.pages[index], chapter.cdn)
        val payload = get(LegadoUrl.parse(url), "image/jpeg,image/png", NovelIllustration.MAX_BYTES)
        return withContext(Dispatchers.Default) { decodeImage(payload, maxSide) }
    }

    /**
     * Decodes bytes obtained through the source-neutral comic page loader. The source adapter owns
     * URL resolution, request policy and response validation; this layer only validates and decodes
     * the already-returned image body.
     */
    suspend fun image(content: ComicPageContent, maxSide: Int = 1024): ImagePreview {
        require(maxSide in setOf(1024, 2048))
        val asset = readImageAsset(content)
        return withContext(Dispatchers.Default) { decodeImage(asset, maxSide) }
    }

    /** Reads a larger, bounded JPEG/PNG page for tiled comic rendering. */
    internal suspend fun readComicPageAsset(content: ComicPageContent): ComicPageAsset {
        val payload = readOwnedImagePayload(content, ComicPageAsset.MAX_BYTES, ComicImageFormat.ACCEPT)
        return withContext(Dispatchers.Default) {
            ComicPageAsset.fromBytes(payload.mime, payload.bytes)
        }
    }

    /** Reads and validates a source-owned response before it can enter the persistent cache. */
    internal suspend fun readImageAsset(content: ComicPageContent): NovelIllustration {
        val payload = readOwnedImagePayload(content, NovelIllustration.MAX_BYTES, "image/jpeg,image/png")
        return withContext(Dispatchers.Default) {
            val bounds = androidIllustrationBounds(payload.bytes)
            require(bounds.mime == payload.mime)
            NovelIllustration(payload.mime, payload.bytes, bounds.width, bounds.height)
        }
    }

    /** Establish response ownership before the cancellable dispatcher switch. */
    private suspend fun readOwnedImagePayload(content: ComicPageContent, limit: Int, accept: String): Payload {
        val response = requireNotNull(content.response) {
            "This reader requires a source-owned validated image response"
        }
        return response.use {
            withContext(Dispatchers.IO) {
                if (!response.isSuccessful) throw HttpException(response.code)
                require(response.request.url.toString() == content.url)
                val body = requireNotNull(response.body)
                val media = requireNotNull(body.contentType())
                val mime = "${media.type}/${media.subtype}"
                require(mime in accept.split(','))
                val length = body.contentLength()
                require(length in 1..limit.toLong())
                val output = ByteArrayOutputStream(minOf(length.toInt(), 8192))
                val input = body.byteStream()
                val buffer = ByteArray(8192)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    require(output.size().toLong() + count <= length) {
                        "Comic image exceeded its declared length"
                    }
                    output.write(buffer, 0, count)
                }
                require(output.size().toLong() == length) { "Incomplete comic image body" }
                Payload(mime, output.toByteArray(), media.charset())
            }
        }
    }

    /** Decodes bytes loaded from disk after revalidating their signature and raster bounds. */
    internal fun decodeImage(bytes: ByteArray, mime: String, maxSide: Int): ImagePreview {
        require(maxSide in setOf(1024, 2048))
        val bounds = androidIllustrationBounds(bytes)
        require(bounds.mime == mime)
        return decodeImage(NovelIllustration(mime, bytes, bounds.width, bounds.height), maxSide)
    }

    private fun decodeImage(payload: Payload, maxSide: Int): ImagePreview {
        val bounds = androidIllustrationBounds(payload.bytes)
        require(bounds.mime == payload.mime)
        return decodeImage(
            NovelIllustration(payload.mime, payload.bytes, bounds.width, bounds.height),
            maxSide,
        )
    }

    internal fun decodeImage(asset: NovelIllustration, maxSide: Int): ImagePreview {
        require(maxSide in setOf(1024, 2048))
        var sample = 1
        while (maxOf(asset.width, asset.height) / sample > maxSide) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val bitmap = BitmapFactory.decodeByteArray(asset.bytes, 0, asset.bytes.size, options)
            ?: error("Image decode failed")
        if (maxOf(bitmap.width, bitmap.height) > maxSide || bitmap.allocationByteCount > maxSide * maxSide * 4) {
            bitmap.recycle()
            error("Preview decode limit")
        }
        return ImagePreview(bitmap, asset.width, asset.height, asset.bytes.size)
    }

    /** Choose one bounded bitmap for ordinary pages or region-decoded tiles for long strips. */
    internal suspend fun decodePagePreview(
        asset: ComicPageAsset,
        maxSide: Int = 2048,
    ): PagePreview {
        require(maxSide in setOf(1024, 2048))
        if (ComicPageTilePlan.isLongStrip(asset.width, asset.height)) {
            return PagePreview.TiledPage(asset, ComicPageTilePlan.create(asset.width, asset.height))
        }
        val bitmap = withContext(Dispatchers.Default) {
            val sample = ComicPageTilePlan.sampleSizeForFit(asset.width, asset.height, maxSide)
            val options = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            val decoded = BitmapFactory.decodeByteArray(asset.bytes, 0, asset.bytes.size, options)
                ?: throw IOException("Comic page decode failed")
            try {
                require(maxOf(decoded.width, decoded.height) <= maxSide)
                require(decoded.allocationByteCount <= maxSide * maxSide * 4)
                currentCoroutineContext().ensureActive()
                decoded
            } catch (e: Throwable) {
                if (!decoded.isRecycled) decoded.recycle()
                throw e
            }
        }
        return PagePreview.BitmapPage(ImagePreview(bitmap, asset.width, asset.height, asset.bytes.size))
    }

    /** Decode exactly one source-coordinate tile; the returned bitmap is owned by the caller. */
    internal suspend fun decodePageTile(
        asset: ComicPageAsset,
        plan: ComicPageTilePlan,
        tile: ComicPageTile,
    ): Bitmap = withContext(Dispatchers.Default) {
        require(plan.imageWidth == asset.width && plan.imageHeight == asset.height)
        require(tile.index in plan.tiles.indices && plan.tiles[tile.index] == tile)
        val decoder = BitmapDecoderCompat.createRegionDecoder(ByteArrayInputStream(asset.bytes))
            ?: throw IOException("This image format does not support region decoding")
        val decoded = try {
            val rect = Rect(0, tile.top, asset.width, tile.bottom)
            val options = BitmapFactory.Options().apply {
                inSampleSize = plan.sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inScaled = false
            }
            decoder.decodeRegion(rect, options) ?: throw IOException("Comic tile decode failed")
        } finally {
            decoder.recycle()
        }
        try {
            require(decoded.width in 1..ComicPageTilePlan.MAX_TILE_WIDTH)
            require(decoded.height in 1..ComicPageTilePlan.MAX_TILE_HEIGHT)
            require(decoded.allocationByteCount <= 10 * 1024 * 1024)
            currentCoroutineContext().ensureActive()
            decoded
        } catch (e: Throwable) {
            if (!decoded.isRecycled) decoded.recycle()
            throw e
        }
    }

    /**
     * Fetches one validated image page through the workshop's restricted client and returns an
     * in-memory response for the shared comic source pipeline. Redirects remain disabled and the
     * payload is checked before it is handed to the source adapter.
     */
    suspend fun imageResponse(chapter: Chapter, index: Int): Response {
        val target = MangaWorkshopSource.imageTarget(
            chapter.source,
            LegadoUrl.parse(chapter.url),
            chapter.pages[index],
            chapter.cdn,
        )
        return validatedImageResponse(LegadoUrl.parse(target))
    }

    /** Shared source-owned image transport. Callers must validate origin and page membership. */
    internal suspend fun validatedImageResponse(url: HttpUrl): Response {
        val target = url.toString()
        val payload = get(
            url,
            ComicImageFormat.ACCEPT,
            ComicPageAsset.MAX_BYTES,
        )
        require(ComicImageFormat.extension(payload.mime) != null)
        val asset = withContext(Dispatchers.Default) {
            ComicPageAsset.fromBytes(payload.mime, payload.bytes)
        }
        val request = Request.Builder()
            .url(target)
            .get()
            .header("Accept", ComicImageFormat.ACCEPT)
            .header("User-Agent", "TsubakiReader/SourceWorkshop")
            .build()
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(asset.bytes.toResponseBody(payload.mime.toMediaType()))
            .build()
    }

    private data class Payload(val mime: String, val bytes: ByteArray, val charset: java.nio.charset.Charset?)

    private suspend fun get(url: HttpUrl, accept: String, limit: Int, form: FormBody? = null): Payload = suspendCancellableCoroutine { continuation ->
        require(url.isHttps && url.username.isEmpty() && url.password.isEmpty())
        val builder = Request.Builder().url(url).header("Accept", accept)
            .header("User-Agent", "TsubakiReader/SourceWorkshop")
        if (form == null) builder.get() else builder.post(form)
        val call = client.newCall(builder.build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(IOException("Manga connection failed", e))
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val payload = response.use {
                        if (it.code != 200) throw HttpException(it.code)
                        check(it.header("Content-Range") == null)
                        val body = it.body
                        val media = requireNotNull(body.contentType())
                        val mime = "${media.type}/${media.subtype}"
                        require(mime in accept.split(","))
                        require(body.contentLength() <= limit)
                        val out = ByteArrayOutputStream()
                        body.byteStream().use { input ->
                            val buffer = ByteArray(8192)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                require(out.size() <= limit - n)
                                out.write(buffer, 0, n)
                            }
                        }
                        Payload(mime, out.toByteArray(), media.charset())
                    }
                    if (continuation.isActive) continuation.resume(payload)
                } catch (error: Exception) {
                    val failure = when (error) {
                        is HttpException -> error
                        is IOException -> IOException("Manga connection failed", error)
                        else -> IllegalArgumentException("Manga response rejected")
                    }
                    if (continuation.isActive) continuation.resumeWithException(failure)
                }
            }
        })
    }
}
