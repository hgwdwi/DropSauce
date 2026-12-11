package io.github.hgwdwi.tsubakireader.next.source

import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import io.github.hgwdwi.tsubakireader.next.runtime.MihonLoadResult
import java.io.ByteArrayOutputStream
import java.net.URI
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Adapts loaded Mihon/Tachiyomi CatalogueSource instances to the reader's independent manga
 * contract. It never routes an extension source through the Legado or native CSS parsers.
 *
 * Extension objects are process-local and are rebuilt from the app-private APK store on startup.
 * Only stable source metadata is persisted in Room; extension code and source instances are not.
 */
class MihonMangaSourceEngine : MangaSourceEngine {

    override val engineId: String = "manga-mihon-apk-v1"

    private data class SourceHandle(
        val packageName: String,
        val versionCode: Long,
        val versionName: String,
        val apkSha256: String?,
        val source: CatalogueSource
    ) {
        val descriptor: SourceDescriptor
            get() = SourceDescriptor(
                id = sourceKey(packageName, source.id, versionCode),
                name = source.name,
                baseUrl = (source as? HttpSource)?.baseUrl.orEmpty(),
                rawConfiguration = rawConfiguration(
                    packageName = packageName,
                    sourceId = source.id,
                    versionCode = versionCode,
                    versionName = versionName,
                    language = source.lang
                ),
                enabled = false
            )

        companion object {
            private fun sourceKey(packageName: String, sourceId: Long, versionCode: Long): String =
                "mihon:$packageName:$versionCode:$sourceId"

            private fun rawConfiguration(
                packageName: String,
                sourceId: Long,
                versionCode: Long,
                versionName: String,
                language: String
            ): String = Json.encodeToString(
                JsonObject.serializer(),
                buildJsonObject {
                    put("engine", "mihon-apk")
                    put("packageName", packageName)
                    put("sourceId", sourceId)
                    put("versionCode", versionCode)
                    put("versionName", versionName)
                    put("language", language)
                }
            )
        }
    }

    private val handles = ConcurrentHashMap<String, SourceHandle>()
    private val mangas = ConcurrentHashMap<String, SManga>()
    private val chapters = ConcurrentHashMap<String, SChapter>()
    private val pages = ConcurrentHashMap<String, Page>()

    /**
     * Replaces the in-memory source registry with the successfully loaded manga sources.
     * Novel extensions are deliberately excluded from this engine.
     */
    @Synchronized
    fun replaceLoadedExtensions(results: List<MihonLoadResult>): List<SourceDescriptor> {
        val next = LinkedHashMap<String, SourceHandle>()
        results.filterIsInstance<MihonLoadResult.Success>().forEach { extension ->
            extension.catalogueSources
                .filterNot { it.isNovelSource }
                .forEach { source ->
                    val handle = SourceHandle(
                        packageName = extension.pkgName,
                        versionCode = extension.versionCode,
                        versionName = extension.versionName,
                        apkSha256 = extension.apkSha256,
                        source = source
                    )
                    next[handle.descriptor.id] = handle
                }
        }

        handles.clear()
        handles.putAll(next)
        mangas.clear()
        chapters.clear()
        pages.clear()
        return next.values.map { it.descriptor }
            .sortedWith(compareBy({ it.name.lowercase() }, { it.baseUrl }))
    }

    fun sourceDescriptors(): List<SourceDescriptor> =
        handles.values.map { it.descriptor }
            .sortedWith(compareBy({ it.name.lowercase() }, { it.baseUrl }))

    /** Stable source rows; all newly discovered extension sources remain disabled. */
    fun sourceRecords(): List<SourceRecordEntity> {
        val now = System.currentTimeMillis()
        return handles.values
            .sortedWith(compareBy({ it.source.name.lowercase() }, { it.packageName }, { it.source.id }))
            .mapIndexed { index, handle ->
                val descriptor = handle.descriptor
                val stableKey = sha256(descriptor.id.encodeToByteArray())
                val packHash = sha256(
                    (handle.packageName + ":" + handle.versionCode + ":" + handle.versionName + ":" + handle.apkSha256.orEmpty())
                        .encodeToByteArray()
                )
                SourceRecordEntity(
                    id = descriptor.id,
                    sourceKey = stableKey,
                    name = descriptor.name,
                    sourceUrl = descriptor.baseUrl,
                    declaredType = 1,
                    originalEnabled = false,
                    enabled = false,
                    classification = "MANGA_MIHO_APK",
                    ruleCompatibility = "MIHON_EXTENSION_API",
                    verificationState = SourceVerification.IMPORTED_UNVERIFIED.name,
                    rawJson = descriptor.rawConfiguration,
                    sourcePackHash = packHash,
                    sourceIndex = index,
                    importedAtEpochMs = now
                )
            }
    }

    override suspend fun test(source: SourceDescriptor): SourceTestReport {
        val now = System.currentTimeMillis()
        return runCatching {
            val results = search(source, MangaSearchRequest(keyword = "tsubaki", page = 1))
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.MANGA,
                verification = SourceVerification.SEARCH_PASSED,
                stage = "MIHON_SEARCH",
                checkedAtEpochMs = now,
                safeMessage = "Mihon 搜索接口可用，返回 ${results.size} 条结果；章节和图片尚未验证"
            )
        }.getOrElse { error ->
            SourceTestReport(
                sourceId = source.id,
                family = SourceFamily.MANGA,
                verification = SourceVerification.FAILED,
                stage = "MIHON_SEARCH",
                checkedAtEpochMs = now,
                safeMessage = error.message ?: "Mihon 扩展搜索失败"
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
    ): MangaSearchPage = withContext(Dispatchers.IO) {
        require(request.keyword.isNotBlank()) { "搜索关键词不能为空" }
        require(request.page in 1..MAX_SEARCH_PAGES) { "搜索页码超出限制" }
        val handle = requireHandle(source)
        val filters = applyFilterValues(handle.source.getFilterList(), request.filters)
        val result = handle.source.getSearchManga(request.page, request.keyword, filters)
        require(result.mangas.size <= MAX_SEARCH_RESULTS) {
            "Mihon 搜索结果超过 ${MAX_SEARCH_RESULTS} 条限制"
        }
        MangaSearchPage(
            page = request.page,
            hits = toHits(source.id, result.mangas),
            hasNextPage = result.hasNextPage
        )
    }

    override suspend fun browsePage(
        source: SourceDescriptor,
        request: MangaBrowseRequest
    ): MangaSearchPage = withContext(Dispatchers.IO) {
        require(request.mode != MangaDiscoveryMode.SEARCH) { "搜索模式必须使用 searchPage" }
        require(request.page in 1..MAX_SEARCH_PAGES) { "浏览页码超出限制" }
        val handle = requireHandle(source)
        val result = when (request.mode) {
            MangaDiscoveryMode.POPULAR -> handle.source.getPopularManga(request.page)
            MangaDiscoveryMode.LATEST -> handle.source.getLatestUpdates(request.page)
            MangaDiscoveryMode.SEARCH -> error("unreachable")
        }
        require(result.mangas.size <= MAX_SEARCH_RESULTS) {
            "Mihon 浏览结果超过 ${MAX_SEARCH_RESULTS} 条限制"
        }
        MangaSearchPage(
            page = request.page,
            hits = toHits(source.id, result.mangas),
            hasNextPage = result.hasNextPage
        )
    }

    override suspend fun loadFilters(
        source: SourceDescriptor
    ): List<MangaSourceFilterDescriptor> = withContext(Dispatchers.IO) {
        describeFilters(requireHandle(source).source.getFilterList())
    }

    private fun toHits(sourceId: String, items: List<SManga>): List<MangaSearchHit> =
        items.map { manga ->
            mangas[mangaKey(sourceId, manga.url)] = manga
            MangaSearchHit(
                sourceId = sourceId,
                title = manga.title,
                author = manga.author ?: manga.artist,
                detailUrl = manga.url,
                coverUrl = manga.thumbnail_url,
                latestChapter = null
            )
        }

    private fun describeFilters(filters: FilterList): List<MangaSourceFilterDescriptor> =
        filters.mapIndexed { index, filter ->
            val kind: MangaSourceFilterKind
            val options: List<String>
            val initialValue: String
            when (filter) {
                is Filter.Header -> {
                    kind = MangaSourceFilterKind.HEADER
                    options = emptyList()
                    initialValue = ""
                }
                is Filter.Separator -> {
                    kind = MangaSourceFilterKind.SEPARATOR
                    options = emptyList()
                    initialValue = ""
                }
                is Filter.Select<*> -> {
                    kind = MangaSourceFilterKind.SELECT
                    options = filter.values.map { it.toString() }
                    initialValue = filter.state.toString()
                }
                is Filter.Text -> {
                    kind = MangaSourceFilterKind.TEXT
                    options = emptyList()
                    initialValue = filter.state
                }
                is Filter.CheckBox -> {
                    kind = MangaSourceFilterKind.CHECKBOX
                    options = emptyList()
                    initialValue = filter.state.toString()
                }
                is Filter.TriState -> {
                    kind = MangaSourceFilterKind.TRISTATE
                    options = listOf("不限", "包含", "排除")
                    initialValue = filter.state.toString()
                }
                is Filter.Sort -> {
                    kind = MangaSourceFilterKind.SORT
                    options = filter.values.toList()
                    initialValue = filter.state?.let { "${it.index}|${it.ascending}" }.orEmpty()
                }
                else -> {
                    kind = MangaSourceFilterKind.UNSUPPORTED
                    options = emptyList()
                    initialValue = ""
                }
            }
            MangaSourceFilterDescriptor(index, filter.name, kind, options, initialValue)
        }

    private fun applyFilterValues(
        filters: FilterList,
        selected: List<MangaSourceFilterValue>
    ): FilterList {
        require(selected.map { it.index }.distinct().size == selected.size) {
            "Mihon 筛选条件包含重复索引"
        }
        selected.forEach { require(it.index in filters.indices) { "筛选条件索引已失效，请重新打开筛选面板" } }
        filters.forEachIndexed { index, filter ->
            val raw = selected.firstOrNull { it.index == index }?.value ?: return@forEachIndexed
            when (filter) {
                is Filter.Select<*> -> {
                    val value = raw.toIntOrNull()
                        ?: throw IllegalArgumentException("筛选项 ${filter.name} 的选项索引无效")
                    require(value in filter.values.indices) { "筛选项 ${filter.name} 的选项超出范围" }
                    setFilterState(filter, value)
                }
                is Filter.Text -> setFilterState(filter, raw)
                is Filter.CheckBox -> {
                    val value = raw.toBooleanStrictOrNull()
                        ?: throw IllegalArgumentException("筛选项 ${filter.name} 的布尔值无效")
                    setFilterState(filter, value)
                }
                is Filter.TriState -> {
                    val value = raw.toIntOrNull()
                        ?: throw IllegalArgumentException("筛选项 ${filter.name} 的状态无效")
                    require(value in 0..2) { "筛选项 ${filter.name} 的状态超出范围" }
                    setFilterState(filter, value)
                }
                is Filter.Sort -> {
                    val parts = raw.split('|', limit = 2)
                    val sortIndex = parts.firstOrNull()?.toIntOrNull() ?: -1
                    val selection = if (sortIndex < 0) null else {
                        require(sortIndex in filter.values.indices) { "排序项 ${filter.name} 的选项超出范围" }
                        val ascending = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: true
                        Filter.Sort.Selection(sortIndex, ascending)
                    }
                    setFilterState(filter, selection)
                }
                is Filter.Header, is Filter.Separator -> Unit
                else -> if (raw.isNotBlank()) {
                    throw UnsupportedOperationException("筛选项 ${filter.name} 的类型暂不支持")
                }
            }
        }
        return filters
    }

    @Suppress("UNCHECKED_CAST")
    private fun setFilterState(filter: Filter<*>, value: Any?) {
        (filter as Filter<Any?>).state = value
    }

    override suspend fun loadDetail(
        source: SourceDescriptor,
        detailUrl: String
    ): MangaDetail = withContext(Dispatchers.IO) {
        val handle = requireHandle(source)
        val manga = mangas[mangaKey(source.id, detailUrl)]
            ?: SManga.create().apply { url = detailUrl }
        val updated = handle.source.getMangaUpdate(
            manga,
            emptyList(),
            true,
            false
        ).manga
        mangas[mangaKey(source.id, detailUrl)] = updated
        mangas[mangaKey(source.id, updated.url)] = updated
        MangaDetail(
            sourceId = source.id,
            title = updated.title,
            description = updated.description,
            coverUrl = updated.thumbnail_url,
            chapterIndexUrl = updated.url,
            author = updated.author?.takeIf(String::isNotBlank),
            artist = updated.artist?.takeIf(String::isNotBlank),
            genres = updated.getGenres().orEmpty().map(String::trim).filter(String::isNotBlank).distinct(),
            status = when (updated.status) {
                SManga.ONGOING -> "连载中"
                SManga.COMPLETED -> "已完结"
                SManga.LICENSED -> "已授权"
                SManga.PUBLISHING_FINISHED -> "出版完结"
                SManga.CANCELLED -> "已取消"
                SManga.ON_HIATUS -> "暂停更新"
                else -> null
            },
            alternativeTitles = updated.altTitles.map(String::trim).filter(String::isNotBlank).distinct()
        )
    }

    override suspend fun loadChapters(
        source: SourceDescriptor,
        detail: MangaDetail
    ): List<MangaChapter> = withContext(Dispatchers.IO) {
        val handle = requireHandle(source)
        val manga = mangas[mangaKey(source.id, detail.chapterIndexUrl)]
            ?: SManga.create().apply {
                url = detail.chapterIndexUrl
                title = detail.title
            }
        val loaded = handle.source.getMangaUpdate(
            manga,
            emptyList(),
            false,
            true
        )
        mangas[mangaKey(source.id, loaded.manga.url)] = loaded.manga
        require(loaded.chapters.size <= MAX_CHAPTERS) {
            "Mihon 章节数量超过 ${MAX_CHAPTERS} 条限制"
        }
        loaded.chapters.mapIndexed { index, chapter ->
            chapters[chapterKey(source.id, chapter.url)] = chapter
            MangaChapter(
                title = chapter.name,
                url = chapter.url,
                order = index,
                chapterNumber = chapter.chapter_number.takeIf { it.isFinite() && it > 0f },
                uploadedAtEpochMs = chapter.date_upload.takeIf { it > 0L },
                scanlator = chapter.scanlator?.takeIf(String::isNotBlank),
                locked = chapter.locked
            )
        }
    }

    override suspend fun loadPages(
        source: SourceDescriptor,
        chapter: MangaChapter
    ): List<MangaPageRef> = withContext(Dispatchers.IO) {
        val handle = requireHandle(source)
        val chapterObject = chapters[chapterKey(source.id, chapter.url)]
            ?: SChapter.create().apply {
                url = chapter.url
                name = chapter.title
            }
        val loadedPages = handle.source.getPageList(chapterObject)
        require(loadedPages.isNotEmpty()) { "当前章节没有可读取的页面" }
        require(loadedPages.size <= MAX_PAGES) {
            "章节页数超过 ${MAX_PAGES} 页限制"
        }
        val httpSource = handle.source as? HttpSource
        val result = ArrayList<MangaPageRef>(loadedPages.size)
        for ((index, page) in loadedPages.withIndex()) {
            val imageUrl = page.imageUrl?.takeIf(String::isNotBlank)
                ?: (if (httpSource != null) {
                    httpSource.getImageUrl(page)
                } else {
                    page.url.takeIf(::isAbsoluteHttpUrl)
                })
                ?: throw IllegalStateException(
                    "该 Mihon 来源未提供可识别的图片 URL，且不是兼容的 HttpSource"
                )
            require(isAbsoluteHttpUrl(imageUrl)) {
                "Mihon 图片地址不是有效的 HTTP(S) URL"
            }
            page.imageUrl = imageUrl
            pages[pageKey(source.id, index, imageUrl)] = page
            val referer = httpSource?.getImageHeaders(page)?.get("Referer")
            result += MangaPageRef(
                pageNumber = index,
                imageUrl = imageUrl,
                referer = referer
            )
        }
        result
    }

    override suspend fun fetchImage(
        source: SourceDescriptor,
        page: MangaPageRef
    ): ByteArray = withContext(Dispatchers.IO) {
        val handle = requireHandle(source)
        val httpSource = handle.source as? HttpSource
            ?: throw UnsupportedOperationException(
                "该扩展不是 HttpSource，当前版本无法安全复用其图片请求与 Cookie 配置"
            )
        val pageObject = pages[pageKey(source.id, page.pageNumber, page.imageUrl)]
            ?: throw IllegalStateException("页面请求上下文已失效，请重新打开章节后重试")
        if (pageObject.imageUrl.isNullOrBlank()) pageObject.imageUrl = page.imageUrl

        httpSource.getImage(pageObject).use { response ->
            require(response.isSuccessful) { "Mihon 图片 HTTP ${response.code}" }
            val body = response.body
            require(body.contentLength() <= MAX_IMAGE_BYTES) {
                "Mihon 图片超过 20 MiB 限制"
            }
            val output = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    require(total <= MAX_IMAGE_BYTES) {
                        "Mihon 图片超过 20 MiB 限制"
                    }
                    output.write(buffer, 0, count)
                }
            }
            val bytes = output.toByteArray()
            require(bytes.isNotEmpty()) { "Mihon 图片响应为空" }
            require(isRecognizedRasterImage(bytes)) {
                "Mihon 图片响应不是受支持的栅格图片；可能返回了 HTML、SVG 占位页或错误页"
            }
            bytes
        }
    }

    private fun requireHandle(descriptor: SourceDescriptor): SourceHandle =
        handles[descriptor.id]
            ?: throw IllegalStateException(
                "Mihon 来源尚未加载或扩展已卸载，请重新加载扩展目录"
            )

    private fun mangaKey(sourceId: String, url: String) = "$sourceId|m|$url"
    private fun chapterKey(sourceId: String, url: String) = "$sourceId|c|$url"
    private fun pageKey(sourceId: String, page: Int, url: String) = "$sourceId|p|$page|$url"

    private fun isAbsoluteHttpUrl(value: String): Boolean = runCatching {
        val uri = URI(value)
        (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)) &&
            !uri.host.isNullOrBlank() && uri.userInfo == null
    }.getOrDefault(false)

    private fun isRecognizedRasterImage(bytes: ByteArray): Boolean {
        fun u(index: Int) = bytes[index].toInt() and 0xff
        if (bytes.size >= 3 && u(0) == 0xff && u(1) == 0xd8 && u(2) == 0xff) return true
        if (bytes.size >= 8 &&
            u(0) == 0x89 && u(1) == 0x50 && u(2) == 0x4e && u(3) == 0x47 &&
            u(4) == 0x0d && u(5) == 0x0a && u(6) == 0x1a && u(7) == 0x0a
        ) return true
        if (bytes.size >= 6) {
            val header = bytes.copyOfRange(0, 6).decodeToString()
            if (header == "GIF87a" || header == "GIF89a") return true
        }
        if (bytes.size >= 12) {
            val riff = bytes.copyOfRange(0, 4).decodeToString()
            val webp = bytes.copyOfRange(8, 12).decodeToString()
            if (riff == "RIFF" && webp == "WEBP") return true
        }
        return false
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { byte ->
                (byte.toInt() and 0xff).toString(16).padStart(2, '0')
            }

    private companion object {
        const val MAX_SEARCH_PAGES = 200
        const val MAX_SEARCH_RESULTS = 100
        const val MAX_CHAPTERS = 2_000
        const val MAX_PAGES = 500
        const val MAX_IMAGE_BYTES = 20L * 1024L * 1024L
    }
}
