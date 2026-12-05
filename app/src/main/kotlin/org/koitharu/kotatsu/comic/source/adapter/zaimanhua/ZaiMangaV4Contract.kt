package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * Versioned, offline V4 API contract for 再漫画.
 *
 * This class only builds fixed API URLs and parses response payloads. It deliberately does not
 * perform HTTP requests, sign in, or contain credentials. Authentication belongs to the
 * source-scoped transport and must use a token supplied by the user through a legitimate flow.
 */
internal object ZaiMangaV4Contract {
    private const val MAX_BODY_CHARS = 2 * 1024 * 1024
    private const val MAX_ITEMS = 200
    private const val MAX_CHAPTERS = 20_000
    private val idPattern = Regex("[A-Za-z0-9_-]{1,128}")

    val apiBase: HttpUrl = "https://v4api.zaimanhua.com/app/v1/".toHttpUrl()
    val pcApiBase: HttpUrl = "https://manhua.zaimanhua.com/api/v1/comic2/".toHttpUrl()

    data class SearchItem(
        val id: String,
        val title: String,
        val authors: String?,
        val cover: String?,
        val description: String?,
        val tags: List<String>,
    )

    data class Chapter(
        val id: String,
        val title: String,
        val volume: String,
        val ordinal: Int,
    )

    data class Work(
        val id: String,
        val title: String,
        val cover: String?,
        val description: String?,
        val authors: List<String>,
        val status: List<String>,
        val tags: List<String>,
        val chapters: List<Chapter>,
        val isHideChapter: Boolean,
        val canRead: Boolean?,
    )

    fun searchUrl(keyword: String, page: Int): HttpUrl {
        require(keyword.isNotBlank() && keyword.length <= 128 && keyword.none(Char::isISOControl))
        require(page in 1..10_000)
        return apiBase.newBuilder()
            .addPathSegments("search/index")
            .addQueryParameter("keyword", keyword)
            .addQueryParameter("source", "0")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("size", "20")
            .build()
    }

    fun detailUrl(comicId: String): HttpUrl {
        require(idPattern.matches(comicId))
        return apiBase.newBuilder()
            .addPathSegments("comic/detail")
            .addPathSegment(comicId)
            .addQueryParameter("_v", "2.2.5")
            .build()
    }

    fun chapterUrl(comicId: String, chapterId: String): HttpUrl {
        require(idPattern.matches(comicId) && idPattern.matches(chapterId))
        return apiBase.newBuilder()
            .addPathSegments("comic/chapter")
            .addPathSegment(comicId)
            .addPathSegment(chapterId)
            .addQueryParameter("_v", "2.2.5")
            .build()
    }

    fun pcDetailUrl(comicId: String): HttpUrl {
        require(idPattern.matches(comicId))
        return pcApiBase.newBuilder()
            .addPathSegments("comic/detail")
            .addQueryParameter("id", comicId)
            .build()
    }

    fun parseSearch(raw: String, allowedImageHosts: Set<String>): List<SearchItem> {
        val data = dataObject(raw)["data"] as? JsonObject ?: error("Missing V4 search data")
        val list = data["list"] as? JsonArray ?: error("Missing V4 search data.list")
        require(list.size <= MAX_ITEMS)
        return list.map { element ->
            val item = element as? JsonObject ?: error("Invalid V4 search item")
            val comicId = firstOptionalScalar(item, "comic_id")?.takeIf { it != "0" }
            val legacyId = firstOptionalScalar(item, "id")?.takeIf { it != "0" }
            val id = comicId ?: legacyId ?: error("Missing V4 comic ID")
            require(idPattern.matches(id))
            SearchItem(
                id = id,
                title = firstScalar(item, "title", "name").clean(300),
                authors = optionalScalar(item["authors"], 500),
                cover = optionalImage(item["cover"], allowedImageHosts),
                description = firstOptionalScalar(item, "description", "last_update_chapter_name", "last_name"),
                tags = (tags(item["status"], 32) + tags(item["types"], 64)).distinct(),
            )
        }.also { results ->
            require(results.map { it.id }.distinct().size == results.size) { "Duplicate V4 comic IDs" }
        }
    }

    fun parseWork(raw: String, comicId: String, allowedImageHosts: Set<String>): Work {
        require(idPattern.matches(comicId))
        val envelope = dataObject(raw)["data"] as? JsonObject ?: error("Missing V4 detail data")
        val data = unwrapData(envelope)
        val returnedId = firstOptionalScalar(data, "comic_id", "id") ?: comicId
        require(returnedId == comicId) { "V4 detail response ID mismatch" }
        val isHideChapter = firstOptionalScalar(data, "isHideChapter", "is_hide_chapter") == "1"
        val canRead = firstOptionalScalar(data, "canRead", "can_read")?.toBooleanStrictOrNull()
        val groups = data["chapters"] as? JsonArray ?: JsonArray(emptyList())
        val chapters = parseChapterGroups(groups)
        require(chapters.isNotEmpty() || (isHideChapter && canRead == true)) {
            "V4 chapter list is empty and no readable hidden-chapter fallback is available"
        }
        return Work(
            id = comicId,
            title = firstScalar(data, "title", "name").clean(300),
            cover = optionalImage(data["cover"], allowedImageHosts),
            description = optionalScalar(data["description"], 12_000),
            authors = tags(data["authors"], 64),
            status = tags(data["status"], 32),
            tags = tags(data["types"], 64),
            chapters = chapters,
            isHideChapter = isHideChapter,
            canRead = canRead,
        )
    }

    fun parsePcChapters(raw: String, comicId: String): List<Chapter> {
        require(idPattern.matches(comicId))
        val envelope = dataObject(raw)["data"] as? JsonObject ?: error("Missing PC detail data")
        val data = unwrapData(envelope)
        val returnedId = firstOptionalScalar(data, "id", "comic_id") ?: comicId
        require(returnedId == comicId) { "PC detail response ID mismatch" }
        val groups = data["chapterList"] as? JsonArray ?: data["chapters"] as? JsonArray
            ?: error("Missing PC chapterList")
        val chapters = parseChapterGroups(groups)
        require(chapters.isNotEmpty() && chapters.size <= MAX_CHAPTERS) { "PC chapter list is empty" }
        return chapters
    }

    private fun parseChapterGroups(groups: JsonArray): List<Chapter> {
        require(groups.size <= MAX_CHAPTERS)
        val chapters = ArrayList<Chapter>()
        for (groupElement in groups) {
            val group = groupElement as? JsonObject ?: error("Invalid V4 chapter group")
            val volume = optionalScalar(group["title"], 300) ?: "默认"
            val items = group["data"] as? JsonArray ?: JsonArray(emptyList())
            require(items.size <= MAX_CHAPTERS - chapters.size)
            for (chapterElement in items) {
                val item = chapterElement as? JsonObject ?: error("Invalid V4 chapter")
                val id = firstScalar(item, "chapter_id", "id")
                require(idPattern.matches(id))
                val title = firstScalar(item, "chapter_title", "title").clean(300)
                chapters += Chapter(id, title, volume, chapters.size)
            }
        }
        return chapters
    }

    private fun unwrapData(envelope: JsonObject): JsonObject =
        envelope["data"] as? JsonObject
            ?: envelope["comicInfo"] as? JsonObject
            ?: envelope

    fun parsePages(
        raw: String,
        comicId: String,
        chapterId: String,
        allowedImageHosts: Set<String>,
    ): List<String> {
        require(idPattern.matches(comicId) && idPattern.matches(chapterId))
        val data = dataObject(raw)["data"] as? JsonObject ?: error("Missing V4 chapter data.data")
        val nested = data["data"] as? JsonObject ?: data
        val canRead = firstOptionalScalar(nested, "canRead", "can_read")?.toBooleanStrictOrNull()
        require(canRead == true) { "再漫画章节无读取权限或缺少权限标记" }
        val pageElement = nested["page_url_hd"]?.takeUnless { it.toString() == "null" }
            ?: nested["page_url"] ?: error("Missing V4 page_url_hd/page_url")
        val array = when (pageElement) {
            is JsonArray -> pageElement
            is JsonPrimitive -> {
                require(pageElement.isString)
                Json.parseToJsonElement(pageElement.content) as? JsonArray
                    ?: error("V4 page URL string is not a JSON array")
            }
            else -> error("Invalid V4 page URL list")
        }
        require(array.isNotEmpty() && array.size <= 2_000)
        return array.map { element ->
            val primitive = element as? JsonPrimitive ?: error("Invalid V4 image URL")
            require(primitive.isString)
            val url = primitive.content.toHttpUrl()
            require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
            require(url.host in allowedImageHosts || isSafeZaiMangaV4ImageUrl(url)) {
                "Unapproved or unsafe V4 image host: ${url.host}"
            }
            url.toString()
        }.also { urls ->
            require(urls.distinct().size == urls.size) { "Duplicate V4 image URLs" }
        }
    }

    private fun dataObject(raw: String): JsonObject {
        require(raw.length in 1..MAX_BODY_CHARS)
        val root = Json.parseToJsonElement(raw) as? JsonObject ?: error("V4 response root is not an object")
        val errno = scalarOrNull(root["errno"])
        require(errno == null || errno == "0") { "V4 API returned errno=$errno" }
        return root
    }

    private fun firstScalar(obj: JsonObject, vararg keys: String): String =
        firstOptionalScalar(obj, *keys) ?: error("Missing V4 field: ${keys.joinToString("/")}")

    private fun firstOptionalScalar(obj: JsonObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> optionalScalar(obj[key], 12_000) }

    private fun optionalScalar(value: JsonElement?, max: Int): String? {
        val primitive = value as? JsonPrimitive ?: return null
        if (primitive.toString() == "null") return null
        return primitive.content.takeIf { it.isNotBlank() }?.clean(max)
    }

    private fun scalarOrNull(value: JsonElement?): String? =
        (value as? JsonPrimitive)?.content

    private fun tags(value: JsonElement?, maxItems: Int): List<String> {
        if (value == null || value.toString() == "null") return emptyList()
        val values = when (value) {
            is JsonArray -> value.mapNotNull { element ->
                when (element) {
                    is JsonPrimitive -> scalarOrNull(element)
                    is JsonObject -> optionalScalar(element["tag_name"], 300)
                    else -> null
                }
            }
            is JsonPrimitive -> value.content.split('/')
            else -> error("Invalid V4 tag field")
        }
        require(values.size <= maxItems)
        return values.map { it.clean(300) }.distinct()
    }

    private fun optionalImage(value: JsonElement?, allowedImageHosts: Set<String>): String? {
        val raw = optionalScalar(value, 4096) ?: return null
        // Covers are optional metadata: ignore unverified hosts rather than failing search.
        return runCatching {
            val url = raw.toHttpUrl()
            require(url.isHttps && url.username.isEmpty() && url.password.isEmpty() && url.fragment == null)
            require(url.host in allowedImageHosts || isSafeZaiMangaV4ImageUrl(url))
            url.toString()
        }.getOrNull()
    }

    private fun String.clean(max: Int): String {
        val result = trim()
        require(result.isNotBlank() && result.length <= max && result.none(Char::isISOControl))
        return result
    }
}
