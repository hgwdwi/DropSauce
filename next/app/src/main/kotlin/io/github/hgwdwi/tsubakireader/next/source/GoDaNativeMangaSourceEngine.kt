package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup

/**
 * Native, non-APK implementation of the public GoDa manga protocol.
 *
 * Routes, DTO shape and chapter-image decoding are adapted from
 * Keiyoushi/extensions-source commit 755aba3059995425eeab7353ea83990c944e5032.
 * See app/src/main/assets/licenses/THIRD_PARTY_NOTICES.txt and the Apache-2.0 license copy.
 * This implementation does not load or execute extension APKs.
 */
class GoDaNativeMangaSourceEngine(
    private val transport: GoDaTransport = OkHttpGoDaTransport()
) : MangaSourceEngine {

    override val engineId: String = "manga-goda-native-v1"

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    private data class Config(
        val baseUrl: String,
        val apiBaseUrl: String,
        val imageCdn: String
    )

    override suspend fun test(source: SourceDescriptor): SourceTestReport {
        val now = System.currentTimeMillis()
        return runCatching {
            val config = config(source)
            val html = getText(config.baseUrl, htmlHeaders(config))
            require(html.isNotBlank()) { "GoDa 首页返回空内容" }
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.MANGA,
                verification = SourceVerification.CONNECTIVITY_PASSED,
                stage = "BASE_URL",
                checkedAtEpochMs = now,
                safeMessage = "GoDa 站点可连接；搜索、章节与图片仍需单独验收"
            )
        }.getOrElse { error ->
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.MANGA,
                verification = SourceVerification.FAILED,
                stage = "BASE_URL",
                checkedAtEpochMs = now,
                safeMessage = error.message ?: "GoDa 连接失败"
            )
        }
    }

    override suspend fun search(
        source: SourceDescriptor,
        request: MangaSearchRequest
    ): List<MangaSearchHit> = searchPage(source, request).hits

    override suspend fun searchPage(
        source: SourceDescriptor,
        request: MangaSearchRequest
    ): MangaSearchPage {
        require(request.page in 1..MAX_SEARCH_PAGES) { "GoDa 搜索页码超出限制" }
        val config = config(source)
        val url = if (request.keyword.isNotBlank()) {
            config.baseUrl.toHttpUrl().newBuilder()
                .addPathSegment("s")
                .addPathSegment(request.keyword.trim())
                .addQueryParameter("page", request.page.toString())
                .build()
                .toString()
        } else {
            val selected = request.filters.singleOrNull { it.index == 0 }
                ?.value?.toIntOrNull() ?: 0
            if (selected <= 0) {
                popularUrl(config, request.page)
            } else {
                val genres = loadGenreOptions(config)
                val href = genres.getOrNull(selected - 1)?.second
                    ?: throw IllegalArgumentException("GoDa 分类选项已变化，请重新加载筛选条件")
                resolveHttps(config.baseUrl, href).trimEnd('/') + "/page/" + request.page
            }
        }
        return parseList(source.id, url, request.page, getText(url, htmlHeaders(config)))
    }

    override suspend fun browsePage(
        source: SourceDescriptor,
        request: MangaBrowseRequest
    ): MangaSearchPage {
        require(request.mode != MangaDiscoveryMode.SEARCH) {
            "GoDa 搜索模式必须使用 searchPage"
        }
        require(request.page in 1..MAX_SEARCH_PAGES) { "GoDa 浏览页码超出限制" }
        val config = config(source)
        val url = when (request.mode) {
            MangaDiscoveryMode.POPULAR -> popularUrl(config, request.page)
            MangaDiscoveryMode.LATEST -> latestUrl(config, request.page)
            MangaDiscoveryMode.SEARCH -> error("unreachable")
        }
        return parseList(source.id, url, request.page, getText(url, htmlHeaders(config)))
    }

    override suspend fun loadFilters(
        source: SourceDescriptor
    ): List<MangaSourceFilterDescriptor> {
        val genres = loadGenreOptions(config(source))
        if (genres.isEmpty()) return emptyList()
        return listOf(
            MangaSourceFilterDescriptor(
                index = 0,
                name = "分类",
                kind = MangaSourceFilterKind.SELECT,
                options = listOf("全部") + genres.map { it.first },
                initialValue = "0"
            )
        )
    }

    override suspend fun loadDetail(
        source: SourceDescriptor,
        detailUrl: String
    ): MangaDetail {
        val config = config(source)
        val absoluteUrl = resolveHttps(config.baseUrl, detailUrl)
        val document = Jsoup.parse(getText(absoluteUrl, htmlHeaders(config)), absoluteUrl)
        val mangaId = document.selectFirst("#mangachapters")?.attr("data-mid")
            ?.takeIf { it.matches(Regex("[0-9]{1,20}")) }
            ?: throw MangaSourceException("DETAIL_PARSE", "GoDa 页面缺少有效漫画 ID")
        val main = document.selectFirst("main")
            ?: throw MangaSourceException("DETAIL_PARSE", "GoDa 页面缺少 main 容器")
        val titleElement = main.selectFirst("h1")
            ?: throw MangaSourceException("DETAIL_PARSE", "GoDa 页面缺少漫画标题")
        val title = titleElement.ownText().ifBlank { titleElement.text() }.trim()
        require(title.isNotBlank()) { "GoDa 漫画标题为空" }

        val statusText = titleElement.children().firstOrNull()?.text()?.trim().orEmpty()
        val status = when (statusText) {
            "連載中", "连载中", "Ongoing" -> "连载中"
            "完結", "完结", "已完结" -> "已完结"
            "停止更新" -> "停止更新"
            "休刊" -> "休刊"
            else -> null
        }

        // Preserve upstream GoDa DOM field ordering while tolerating optional metadata rows.
        val rows = titleElement.parent()?.parent()?.children().orEmpty()
        val author = rows.getOrNull(1)?.children()?.drop(1)
            ?.joinToString { it.text().removeSuffix(" ,") }
            ?.trim()?.takeIf(String::isNotBlank)
        val genres = buildList {
            rows.getOrNull(2)?.children()?.drop(1)
                ?.mapTo(this) { it.text().removeSuffix(" ,").trim() }
            rows.getOrNull(3)?.children()
                ?.mapTo(this) { it.text().removePrefix("#").trim() }
        }.filter(String::isNotBlank).distinct()
        val description = rows.getOrNull(4)?.text()?.trim()?.takeIf(String::isNotBlank)
        val cover = main.selectFirst("img.object-cover")?.let { image ->
            image.absUrl("src").ifBlank { image.attr("src") }
        }?.takeIf(String::isNotBlank)?.let { resolveHttps(absoluteUrl, it) }

        return MangaDetail(
            sourceId = source.id,
            title = title,
            description = description?.let { it + "\n\nID: " + mangaId } ?: "ID: " + mangaId,
            coverUrl = cover,
            chapterIndexUrl = absoluteUrl.substringBefore('#') + "#goda-mid=" + mangaId,
            author = author,
            genres = genres,
            status = status
        )
    }

    override suspend fun loadChapters(
        source: SourceDescriptor,
        detail: MangaDetail
    ): List<MangaChapter> {
        val config = config(source)
        val detailUri = URI(detail.chapterIndexUrl)
        val mangaId = detailUri.rawFragment.orEmpty()
            .takeIf { it.startsWith("goda-mid=") }
            ?.substringAfter("goda-mid=")
            ?.takeIf { it.matches(Regex("[0-9]{1,20}")) }
            ?: throw IllegalArgumentException("GoDa 漫画 ID 已丢失，请重新加载详情")
        val mangaSlug = detailUri.path.orEmpty().substringAfter("/manga/", "").trim('/')
        require(mangaSlug.isNotBlank()) { "GoDa 漫画 slug 无效，请重新搜索" }

        val url = apiUrl(config, "api/manga/get") {
            addQueryParameter("mid", mangaId)
            addQueryParameter("mode", "all")
        }
        val payload = json.decodeFromString<ApiEnvelope<ChapterListDto>>(
            getText(url, apiHeaders(config), MAX_JSON_BYTES)
        ).data
        require(payload.chapters.size <= MAX_CHAPTERS) {
            "GoDa 章节数量超过 " + MAX_CHAPTERS + " 条安全上限"
        }
        require(payload.id.toString() == mangaId) {
            "GoDa 章节 API 返回了不匹配的漫画 ID"
        }
        val resolvedSlug = payload.slug.ifBlank { mangaSlug }
        return payload.chapters.asReversed().mapIndexed { index, chapter ->
            val attributes = chapter.attributes
            val chapterUrl = config.baseUrl.trimEnd('/') + "/manga/" +
                resolvedSlug.trim('/') + "/" + attributes.slug.trim('/') +
                "#" + mangaId + "/" + chapter.id
            MangaChapter(
                title = attributes.title,
                url = chapterUrl,
                order = index,
                chapterNumber = extractChapterNumber(attributes.title),
                uploadedAtEpochMs = parseTimestamp(attributes.updatedAt)
            )
        }
    }

    override suspend fun loadPages(
        source: SourceDescriptor,
        chapter: MangaChapter
    ): List<MangaPageRef> {
        val config = config(source)
        val fragment = URI(chapter.url).rawFragment.orEmpty()
        val parts = fragment.split('/')
        require(parts.size == 2 && parts.all { it.matches(Regex("[0-9]{1,20}")) }) {
            "GoDa 章节 ID 已丢失，请重新加载章节目录"
        }
        val url = apiUrl(config, "api/v2/chapter/getinfo") {
            addQueryParameter("m", parts[0])
            addQueryParameter("c", parts[1])
        }
        val payload = json.decodeFromString<ApiEnvelope<PageListDto>>(
            getText(url, apiHeaders(config), MAX_JSON_BYTES)
        ).data
        val decodedJson = GoDaChapterImageDecoder.decode(payload.info.images.images)
        val images = json.decodeFromString<List<GoDaImageDto>>(decodedJson)
        require(images.isNotEmpty()) { "GoDa 章节没有图片" }
        require(images.size <= MAX_PAGES) {
            "GoDa 章节图片超过 " + MAX_PAGES + " 页安全上限"
        }
        require(images.map { it.order }.distinct().size == images.size) {
            "GoDa 图片列表存在重复页序号"
        }
        return images.sortedBy { it.order }.mapIndexed { index, image ->
            MangaPageRef(
                pageNumber = index,
                imageUrl = resolveImageUrl(config.imageCdn, image.url),
                referer = config.baseUrl.trimEnd('/') + "/"
            )
        }
    }

    override suspend fun fetchImage(
        source: SourceDescriptor,
        page: MangaPageRef
    ): ByteArray {
        val config = config(source)
        val imageUrl = requireHttps(page.imageUrl)
        val bytes = transport.get(
            imageUrl,
            mapOf(
                "Referer" to (page.referer?.takeIf(String::isNotBlank)
                    ?: config.baseUrl.trimEnd('/') + "/"),
                "Accept" to "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8"
            ),
            MAX_IMAGE_BYTES
        )
        require(bytes.isNotEmpty()) { "GoDa 图片响应为空" }
        return bytes
    }

    private suspend fun loadGenreOptions(config: Config): List<Pair<String, String>> {
        val url = popularUrl(config, 1)
        val document = Jsoup.parse(getText(url, htmlHeaders(config)), url)
        val box = document.selectFirst("h2")?.parent()?.parent() ?: return emptyList()
        return box.select("a").mapNotNull { element ->
            val label = element.text().removePrefix("#").trim()
            val href = element.attr("href").trim()
            if (label.isBlank() || href.isBlank()) null else label to href
        }.distinctBy { it.first }
    }

    private fun parseList(
        sourceId: String,
        url: String,
        page: Int,
        html: String
    ): MangaSearchPage {
        val document = Jsoup.parse(html, url)
        val rows = document.select(".container > .cardlist .pb-2 a")
        require(rows.size <= MAX_SEARCH_RESULTS) {
            "GoDa 列表超过 " + MAX_SEARCH_RESULTS + " 条安全上限"
        }
        val hits = rows.mapNotNull { element ->
            val titleElement = element.selectFirst("h3")
            val title = titleElement?.ownText()?.ifBlank { titleElement.text() }?.trim().orEmpty()
            val href = element.attr("href").trim()
            if (title.isBlank() || href.isBlank()) {
                null
            } else {
                val rawImage = element.selectFirst("img")?.let {
                    it.attr("src").ifBlank { it.attr("data-src") }
                }.orEmpty()
                val coverCandidate = runCatching {
                    rawImage.toHttpUrl().queryParameter("url")
                }.getOrNull()?.takeIf(String::isNotBlank) ?: rawImage
                MangaSearchHit(
                    sourceId = sourceId,
                    title = title,
                    author = null,
                    detailUrl = resolveHttps(url, href),
                    coverUrl = coverCandidate.takeIf(String::isNotBlank)
                        ?.let { resolveHttps(url, it) },
                    latestChapter = null
                )
            }
        }.distinctBy { it.detailUrl }
        if (rows.isNotEmpty() && hits.isEmpty()) {
            throw MangaSourceException(
                "SEARCH_PARSE",
                "GoDa 返回了候选节点，但无法提取漫画标题和详情链接"
            )
        }
        val hasNext = document.selectFirst("a[aria-label=下一頁] button") != null ||
            document.selectFirst("a[aria-label=NEXT] button") != null
        return MangaSearchPage(page = page, hits = hits, hasNextPage = hasNext)
    }

    private fun config(source: SourceDescriptor): Config {
        require(supports(source)) { "该来源不是 GoDa 原生适配配置" }
        val root = json.parseToJsonElement(source.rawConfiguration).jsonObject
        val baseUrl = requireHttps(
            root["baseUrl"]?.jsonPrimitive?.contentOrNull
                ?.takeIf(String::isNotBlank) ?: source.baseUrl
        )
        val apiBaseUrl = requireHttps(
            root["apiBaseUrl"]?.jsonPrimitive?.contentOrNull
                ?.takeIf(String::isNotBlank) ?: DEFAULT_API_BASE
        )
        val imageCdn = requireHttps(
            root["imageCdn"]?.jsonPrimitive?.contentOrNull
                ?.takeIf(String::isNotBlank) ?: DEFAULT_IMAGE_CDN
        )
        return Config(baseUrl.trimEnd('/'), apiBaseUrl.trimEnd('/'), imageCdn.trimEnd('/'))
    }

    private fun htmlHeaders(config: Config) = mapOf(
        "Referer" to config.baseUrl.trimEnd('/') + "/",
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    )

    private fun apiHeaders(config: Config) = mapOf(
        "Referer" to config.baseUrl.trimEnd('/') + "/",
        "Origin" to config.baseUrl,
        "Accept" to "application/json, text/plain, */*",
        "X-Requested-With" to "XMLHttpRequest"
    )

    private fun popularUrl(config: Config, page: Int) =
        config.baseUrl.trimEnd('/') + "/hots/page/" + page

    private fun latestUrl(config: Config, page: Int) =
        config.baseUrl.trimEnd('/') + "/newss/page/" + page

    private fun apiUrl(
        config: Config,
        path: String,
        query: okhttp3.HttpUrl.Builder.() -> Unit
    ): String = config.apiBaseUrl.toHttpUrl().newBuilder()
        .addPathSegments(path.trim('/'))
        .apply(query)
        .build()
        .toString()

    private suspend fun getText(
        url: String,
        headers: Map<String, String>,
        maxBytes: Int = MAX_TEXT_BYTES
    ): String = transport.get(requireHttps(url), headers, maxBytes).decodeToString()

    private fun resolveImageUrl(cdn: String, value: String): String {
        val trimmed = value.trim()
        require(trimmed.isNotBlank()) { "GoDa 图片 URL 为空" }
        val candidate = if (trimmed.startsWith("https://", true)) {
            trimmed
        } else {
            cdn.trimEnd('/') + "/" + trimmed.trimStart('/')
        }
        return requireHttps(candidate)
    }

    private fun resolveHttps(reference: String, value: String): String {
        val resolved = URI(reference).resolve(value.trim()).toString()
        return requireHttps(resolved)
    }

    private fun requireHttps(value: String): String {
        val uri = URI(value)
        require(
            uri.scheme.equals("https", true) &&
                !uri.host.isNullOrBlank() &&
                uri.rawUserInfo == null
        ) { "GoDa 仅允许不含用户信息的 HTTPS 地址" }
        return uri.toString()
    }

    private fun extractChapterNumber(title: String): Float? {
        val match = Regex("(?:第\\s*)?([0-9]+(?:\\.[0-9]+)?)\\s*(?:话|話|章)?")
            .find(title) ?: return null
        return match.groupValues[1].toFloatOrNull()?.takeIf { it.isFinite() && it > 0f }
    }

    private fun parseTimestamp(value: String): Long? =
        runCatching { Instant.parse(value).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(value).toInstant().toEpochMilli() }.getOrNull()

    companion object {
        const val ENGINE_ID = "goda-native-v1"
        private const val DEFAULT_API_BASE = "https://api-get-v3.mgsearcher.com"
        private const val DEFAULT_IMAGE_CDN = "https://c-nd2-1.6wm.top"
        private const val MAX_TEXT_BYTES = 4 * 1024 * 1024
        private const val MAX_JSON_BYTES = 8 * 1024 * 1024
        private const val MAX_IMAGE_BYTES = 20 * 1024 * 1024
        private const val MAX_SEARCH_PAGES = 200
        private const val MAX_SEARCH_RESULTS = 100
        private const val MAX_CHAPTERS = 2_000
        private const val MAX_PAGES = 500

        fun supports(source: SourceDescriptor): Boolean = runCatching {
            Json.parseToJsonElement(source.rawConfiguration).jsonObject["engine"]
                ?.jsonPrimitive?.contentOrNull == ENGINE_ID
        }.getOrDefault(false)
    }
}

interface GoDaTransport {
    suspend fun get(url: String, headers: Map<String, String>, maxBytes: Int): ByteArray
}

class OkHttpGoDaTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(false)
        .build()
) : GoDaTransport {
    override suspend fun get(
        url: String,
        headers: Map<String, String>,
        maxBytes: Int
    ): ByteArray = withContext(Dispatchers.IO) {
        require(maxBytes in 1..(32 * 1024 * 1024)) { "GoDa 响应大小限制无效" }
        val request = Request.Builder()
            .url(url)
            .apply {
                headers.forEach { (name, value) ->
                    if (name.isNotBlank() && value.isNotBlank()) header(name, value)
                }
                if (headers.keys.none { it.equals("User-Agent", true) }) {
                    header(
                        "User-Agent",
                        "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                    )
                }
            }
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            require(response.request.url.isHttps) { "GoDa 重定向禁止降级到 HTTP" }
            if (!response.isSuccessful) {
                throw MangaSourceException(
                    "HTTP",
                    "HTTP " + response.code + "：" + response.request.url.host
                )
            }
            val body = response.body
            require(body.contentLength() <= maxBytes) { "GoDa 响应超过大小限制" }
            val output = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= maxBytes) { "GoDa 响应超过大小限制" }
                    output.write(buffer, 0, count)
                }
            }
            output.toByteArray()
        }
    }
}

/**
 * Port of the GoDa chapter image decoder from the upstream Apache-2.0 extension source.
 * The obfuscated payload is decoded as UTF-8 JSON only; it is never evaluated as code.
 */
object GoDaChapterImageDecoder {
    private const val STANDARD = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    private const val CUSTOM = "_-9876543210abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val PREFIX = "J7r"
    private const val MARKER_ONE = "kD"
    private const val MARKER_TWO = "W4s"
    private const val SUFFIX = "nQ"
    private const val GROUP_SIZE = 7

    private val decodeTable = IntArray(128) { -1 }.apply {
        for (index in CUSTOM.indices) this[CUSTOM[index].code] = STANDARD[index].code
    }

    fun decode(input: String): String {
        require(input.startsWith(PREFIX) && input.endsWith(SUFFIX)) {
            "未知的 GoDa 章节数据格式"
        }
        val body = input.substring(PREFIX.length, input.length - SUFFIX.length)
        val payloadLength = body.length - MARKER_ONE.length - MARKER_TWO.length
        require(payloadLength > 0) { "GoDa 章节数据为空" }

        val partThreeLength = payloadLength / 3
        val partOneLength = (payloadLength - partThreeLength) / 2
        val partTwoLength = payloadLength - partThreeLength - partOneLength
        val partOne = body.substring(0, partOneLength)
        val markerOne = body.substring(partOneLength, partOneLength + MARKER_ONE.length)
        val partTwoStart = partOneLength + MARKER_ONE.length
        val partTwo = body.substring(partTwoStart, partTwoStart + partTwoLength)
        val markerTwoStart = partTwoStart + partTwoLength
        val markerTwo = body.substring(markerTwoStart, markerTwoStart + MARKER_TWO.length)
        val partThree = body.substring(markerTwoStart + MARKER_TWO.length)

        require(
            markerOne == MARKER_ONE &&
                markerTwo == MARKER_TWO &&
                partThree.length == partThreeLength
        ) { "GoDa 章节数据分段无效" }

        val reordered = partThree + partOne + partTwo
        val standard = mapAlphabet(unzigzag(reordered))
        val padded = standard + "=".repeat((4 - standard.length % 4) % 4)
        return String(Base64.getUrlDecoder().decode(padded), StandardCharsets.UTF_8)
    }

    private fun unzigzag(value: String): String = buildString(value.length) {
        var offset = 0
        var block = 0
        while (offset < value.length) {
            val end = minOf(offset + GROUP_SIZE, value.length)
            val chunk = value.substring(offset, end)
            append(if (block % 2 == 1) chunk.reversed() else chunk)
            offset = end
            block++
        }
    }

    private fun mapAlphabet(value: String): String = buildString(value.length) {
        value.forEach { character ->
            val mapped = if (character.code < decodeTable.size) decodeTable[character.code] else -1
            require(mapped >= 0) { "GoDa 章节数据包含无效字符" }
            append(mapped.toChar())
        }
    }
}

@Serializable
private data class ApiEnvelope<T>(val data: T)

@Serializable
private data class ChapterListDto(
    val id: Long,
    val slug: String,
    val chapters: List<GoDaChapterDto> = emptyList()
)

@Serializable
private data class GoDaChapterDto(
    val id: Long,
    val attributes: GoDaChapterAttributesDto
)

@Serializable
private data class GoDaChapterAttributesDto(
    val title: String,
    val slug: String,
    val updatedAt: String = ""
)

@Serializable
private data class PageListDto(val info: PageListInfoDto)

@Serializable
private data class PageListInfoDto(val images: PageListImagesDto)

@Serializable
private data class PageListImagesDto(val images: String)

@Serializable
private data class GoDaImageDto(val url: String, val order: Int)

object GoDaNativeSourcePreset {
    const val PREFERENCE_KEY = "builtin_goda_native_source_seeded_v1"

    const val RAW_JSON = """{
  "schema": "tsubaki-manga-source",
  "schemaVersion": "1",
  "name": "GoDa漫画（原生）",
  "baseUrl": "https://baozimh.org",
  "engine": "goda-native-v1",
  "apiBaseUrl": "https://api-get-v3.mgsearcher.com",
  "imageCdn": "https://c-nd2-1.6wm.top"
}"""

    fun record(): SourceRecordEntity {
        val bytes = MangaCatalogManagement.singleNativeSource(RAW_JSON)
        val record = MangaSourcePackImporter.parse(bytes).first.single()
        return record.copy(ruleCompatibility = "GODA_NATIVE_V1")
    }
}
