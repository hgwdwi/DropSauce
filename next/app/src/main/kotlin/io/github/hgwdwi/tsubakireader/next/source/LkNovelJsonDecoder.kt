package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

/** Parses only literal JSON payloads; never evaluates Nuxt-generated JavaScript. */
internal object LkNovelJsonDecoder {
    private const val MAX_CHARS = 8 * 1024 * 1024
    private const val MAX_ROWS = 10_000
    private val hosts = setOf("lightnovel.fun", "www.lightnovel.fun")
    private val idPattern = Regex("[1-9][0-9]{0,18}")

    fun applies(base: String): Boolean {
        val url = base.toHttpUrlOrNull() ?: return false
        return url.isHttps && url.host in hosts && url.port == 443 &&
            url.username.isEmpty() && url.password.isEmpty()
    }

    private fun fail(message: String): Nothing = throw LegadoSourceException("LK_JSON", message)

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

    private fun literal(text: String): JsonObject? =
        runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

    fun decodeState(response: String): JsonObject {
        if (response.length > MAX_CHARS) fail("LK 响应超过解析上限")
        val direct = literal(response.trim())
        val root = direct ?: run {
            val prefix = "window.__NUXT__="
            val states = Jsoup.parse(response).select("script:not([src])").mapNotNull { node ->
                val script = node.data().trim()
                if (script.startsWith(prefix)) literal(script.removePrefix(prefix).trim().removeSuffix(";").trim())
                else null
            }
            states.singleOrNull() ?: fail("页面状态不是唯一的纯 JSON；不执行 Nuxt 脚本")
        }
        return when (val data = root["data"]) {
            is JsonArray -> data.firstOrNull() as? JsonObject ?: fail("LK data 为空")
            is JsonObject -> data
            else -> root
        }
    }

    private fun id(row: JsonObject, field: String): String? =
        row.str(field).takeIf(idPattern::matches)

    private fun url(base: String, kind: String, id: String): String {
        require(applies(base))
        return base.toHttpUrlOrNull()!!.newBuilder().encodedPath("/cn/$kind/$id")
            .query(null).fragment(null).build().toString()
    }

    fun searchHits(response: String, sourceId: String, base: String): List<NovelSearchHit> {
        val data = decodeState(response)
        val results = linkedMapOf<String, NovelSearchHit>()
        for (group in listOf("collections", "articles")) {
            val rows = data.arr(group) ?: continue
            if (rows.size > MAX_ROWS) fail("LK 搜索条目超过限制")
            for (row in rows.filterIsInstance<JsonObject>()) {
                val sid = id(row, "sid")
                val aid = id(row, "aid")
                val target = when {
                    sid != null -> url(base, "series", sid)
                    aid != null -> url(base, "detail", aid)
                    else -> continue
                }
                val title = row.str(if (sid != null) "name" else "title")
                if (title.isBlank()) continue
                results.putIfAbsent(target, NovelSearchHit(sourceId, title,
                    row.str("author").ifBlank { null }, target,
                    row.str("cover").ifBlank { null }, null))
            }
        }
        if (results.size > MAX_ROWS) fail("LK 搜索条目超过限制")
        return results.values.toList()
    }

    fun detail(response: String, sourceId: String, detailUrl: String): NovelDetail {
        val state = decodeState(response)
        val series = state.obj("series")
        val article = state.obj("article")
        val row = series ?: article ?: fail("缺少 LK 作品对象")
        val title = row.str(if (series != null) "name" else "title")
        if (title.isBlank()) fail("LK 作品标题为空")
        return NovelDetail(sourceId, title, row.str("author").ifBlank {
            row.obj("author")?.str("nickname").orEmpty().ifBlank { null }
        }, row.str(if (series != null) "intro" else "summary").ifBlank { null },
            row.str("cover").ifBlank { null }, detailUrl)
    }

    fun chapters(response: String, base: String): List<NovelChapter> {
        val state = decodeState(response)
        val rows = state.obj("series")?.arr("articles")?.filterIsInstance<JsonObject>()
            ?: listOfNotNull(state.obj("article"))
        if (rows.size > MAX_ROWS) fail("LK 目录超过限制")
        val found = linkedMapOf<String, NovelChapter>()
        for (row in rows) {
            val aid = id(row, "aid") ?: continue
            val title = row.str("title").takeIf(String::isNotBlank) ?: continue
            val target = url(base, "detail", aid)
            found.putIfAbsent(target, NovelChapter(title, target, found.size))
        }
        if (found.isEmpty()) fail("LK 目录没有有效章节")
        return found.values.toList()
    }

    fun content(response: String, chapter: NovelChapter): NovelContent {
        val state = decodeState(response)
        val article = state.obj("article") ?: fail("缺少 LK 正文对象")
        val expectedId = chapter.url.toHttpUrlOrNull()?.pathSegments?.lastOrNull()
        if (id(article, "aid") != expectedId || expectedId == null) fail("LK 正文章节 ID 不匹配")
        val raw = article.str("content")
        if (raw.isBlank()) fail("LK 正文为空或不可访问")
        val html = Jsoup.parse(raw)
        html.select("script,style,noscript").remove()
        val text = html.wholeText().trim()
        if (text.isBlank() || NovelContentAcceptance.isAccessNotice(text)) fail("LK 正文不可访问")
        return NovelContent(chapter.title, text, null, null)
    }
}
