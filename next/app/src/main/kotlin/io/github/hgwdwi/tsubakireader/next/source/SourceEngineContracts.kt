package io.github.hgwdwi.tsubakireader.next.source

/**
 * The two online source families deliberately have separate contracts.
 * A Legado book source must never be dispatched to a manga engine, or vice versa.
 */
enum class SourceFamily {
    NOVEL,
    MANGA
}

enum class SourceVerification {
    NOT_TESTED,
    CONNECTIVITY_PASSED,
    IMPORTED_UNVERIFIED,
    NEEDS_CONFIGURATION,
    SEARCH_PASSED,
    CONTENT_PASSED,
    IMAGE_PIPELINE_PASSED,
    FAILED
}

data class SourceDescriptor(
    val id: String,
    val name: String,
    val baseUrl: String,
    val rawConfiguration: String,
    val enabled: Boolean
)

data class SourceTestReport(
    val sourceId: String,
    val family: SourceFamily,
    val verification: SourceVerification,
    val stage: String,
    val checkedAtEpochMs: Long,
    val safeMessage: String
)

data class NovelSearchRequest(
    val keyword: String,
    val page: Int = 1
)

data class NovelSearchHit(
    val sourceId: String,
    val title: String,
    val author: String?,
    val detailUrl: String,
    val coverUrl: String?,
    val latestChapter: String?
)

data class NovelDetail(
    val sourceId: String,
    val title: String,
    val author: String?,
    val description: String?,
    val coverUrl: String?,
    val chapterIndexUrl: String
)

data class NovelChapter(
    val title: String,
    val url: String,
    val order: Int
)

enum class NovelTranslationEngine(val label: String, val responseField: String) {
    SAKURA("Sakura", "sakuraParagraphs"),
    GPT("GPT", "gptParagraphs"),
    BAIDU("百度", "baiduParagraphs"),
    YOUDAO("有道", "youdaoParagraphs")
}

enum class NovelContentMode(val label: String) {
    CHINESE("仅中文"),
    JAPANESE("仅日文原文"),
    BILINGUAL("中日对照")
}

data class NovelReadingOptions(
    val translationEngine: NovelTranslationEngine = NovelTranslationEngine.SAKURA,
    val contentMode: NovelContentMode = NovelContentMode.CHINESE
)

data class NovelContent(
    val title: String,
    val text: String,
    /** Next page within the same chapter, not the next chapter in the table of contents. */
    val nextPageUrl: String?,
    val previousPageUrl: String?,
    val pagesLoaded: Int = 1,
    val isTruncated: Boolean = false,
    val translationEngineLabel: String? = null,
    val contentModeLabel: String? = null,
    val translationNotice: String? = null
)

interface NovelSourceEngine {
    val engineId: String

    suspend fun test(source: SourceDescriptor): SourceTestReport
    suspend fun search(source: SourceDescriptor, request: NovelSearchRequest): List<NovelSearchHit>
    suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): NovelDetail
    suspend fun loadChapters(source: SourceDescriptor, detail: NovelDetail): List<NovelChapter>
    suspend fun loadContent(source: SourceDescriptor, chapter: NovelChapter): NovelContent

    /** Optional per-chapter presentation preferences; legacy sources may ignore them. */
    suspend fun loadContent(
        source: SourceDescriptor,
        chapter: NovelChapter,
        options: NovelReadingOptions
    ): NovelContent = loadContent(source, chapter)
}

enum class MangaDiscoveryMode {
    SEARCH,
    POPULAR,
    LATEST
}

enum class MangaSourceFilterKind {
    HEADER,
    SEPARATOR,
    SELECT,
    MULTI_SELECT,
    TEXT,
    CHECKBOX,
    TRISTATE,
    SORT,
    UNSUPPORTED
}

data class MangaSourceFilterDescriptor(
    val index: Int,
    val name: String,
    val kind: MangaSourceFilterKind,
    val options: List<String> = emptyList(),
    val initialValue: String = ""
)

data class MangaSourceFilterValue(
    val index: Int,
    val value: String
)

data class MangaSearchRequest(
    val keyword: String,
    val page: Int = 1,
    val filters: List<MangaSourceFilterValue> = emptyList()
)

data class MangaBrowseRequest(
    val mode: MangaDiscoveryMode,
    val page: Int = 1
)

data class MangaSearchHit(
    val sourceId: String,
    val title: String,
    val author: String?,
    val detailUrl: String,
    val coverUrl: String?,
    val latestChapter: String?
)

/**
 * One result page from a manga source. A null hasNextPage means that the source does not expose
 * a reliable end-of-results flag; the UI may probe the next bounded page until it is empty.
 */
data class MangaSearchPage(
    val page: Int,
    val hits: List<MangaSearchHit>,
    val hasNextPage: Boolean? = null
)

data class MangaDetail(
    val sourceId: String,
    val title: String,
    val description: String?,
    val coverUrl: String?,
    val chapterIndexUrl: String,
    val author: String? = null,
    val artist: String? = null,
    val genres: List<String> = emptyList(),
    val status: String? = null,
    val alternativeTitles: List<String> = emptyList()
)

data class MangaChapter(
    val title: String,
    val url: String,
    val order: Int,
    val chapterNumber: Float? = null,
    val uploadedAtEpochMs: Long? = null,
    val scanlator: String? = null,
    val locked: Boolean = false
)

data class MangaPageRef(
    val pageNumber: Int,
    val imageUrl: String,
    val referer: String? = null
)

interface MangaSourceEngine {
    val engineId: String

    suspend fun test(source: SourceDescriptor): SourceTestReport
    suspend fun search(source: SourceDescriptor, request: MangaSearchRequest): List<MangaSearchHit>

    /** Page-aware search; unknown continuation is represented by null, not guessed as false. */
    suspend fun searchPage(source: SourceDescriptor, request: MangaSearchRequest): MangaSearchPage =
        MangaSearchPage(page = request.page, hits = search(source, request))

    /** Popular/latest feeds are optional per source; unsupported feeds must be reported explicitly. */
    suspend fun browsePage(source: SourceDescriptor, request: MangaBrowseRequest): MangaSearchPage =
        throw UnsupportedOperationException("该漫画来源未配置热门或最新更新列表")

    /** Dynamic catalogue filters are source-defined. An empty list means no filter UI is exposed. */
    suspend fun loadFilters(source: SourceDescriptor): List<MangaSourceFilterDescriptor> = emptyList()

    suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail
    suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail): List<MangaChapter>
    suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter): List<MangaPageRef>

    /** Fetches one image using source headers and page referer; implementations must bound the response size. */
    suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray =
        throw UnsupportedOperationException("该漫画引擎不支持图片下载")
}

/**
 * A registry that keeps novel and manga engine namespaces separate.
 * Duplicate IDs are rejected within each family instead of silently replacing an engine.
 */
class SourceEngineRegistry {
    private val novelEngines = linkedMapOf<String, NovelSourceEngine>()
    private val mangaEngines = linkedMapOf<String, MangaSourceEngine>()

    fun registerNovel(engine: NovelSourceEngine) {
        require(engine.engineId.isNotBlank()) { "Novel engine ID must not be blank" }
        require(novelEngines.putIfAbsent(engine.engineId, engine) == null) {
            "Novel engine already registered: ${engine.engineId}"
        }
    }

    fun registerManga(engine: MangaSourceEngine) {
        require(engine.engineId.isNotBlank()) { "Manga engine ID must not be blank" }
        require(mangaEngines.putIfAbsent(engine.engineId, engine) == null) {
            "Manga engine already registered: ${engine.engineId}"
        }
    }

    fun novel(engineId: String): NovelSourceEngine? = novelEngines[engineId]
    fun manga(engineId: String): MangaSourceEngine? = mangaEngines[engineId]

    fun novelEngineIds(): Set<String> = novelEngines.keys.toSet()
    fun mangaEngineIds(): Set<String> = mangaEngines.keys.toSet()
}
