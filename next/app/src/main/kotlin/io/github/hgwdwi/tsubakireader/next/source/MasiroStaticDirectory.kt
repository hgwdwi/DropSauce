package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.serialization.json.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element

/** Read literal catalogue metadata, never execute imported scripts or payment actions. */
internal object MasiroStaticDirectory {
    private const val MAX_JSON = 4 * 1024 * 1024
    private const val MAX_ROWS = 20_000
    private val ids = Regex("[1-9][0-9]{0,18}")
    fun applies(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        return parsed.isHttps && parsed.host == "masiro.me" && parsed.port == 443 &&
            parsed.username.isEmpty() && parsed.password.isEmpty()
    }
    private fun fail(message: String): Nothing = throw LegadoSourceException("MASIRO_ACCESS", message)
    private fun JsonObject.string(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
    private fun JsonObject.id(key: String) = string(key).takeIf(ids::matches)
    private fun rows(root: Element, id: String): List<JsonObject> {
        val node = root.select("#" + id).singleOrNull() ?: fail("缺少唯一目录数据：" + id)
        val literal = (if (node.tagName() == "script") node.data() else node.text()).trim()
        if (literal.length > MAX_JSON) fail("目录数据超过上限")
        val array = runCatching { Json.parseToJsonElement(literal) as? JsonArray }.getOrNull()
            ?: fail("目录不是纯 JSON 数组")
        if (array.size > MAX_ROWS || array.any { it !is JsonObject }) fail("目录格式或数量无效")
        return array.filterIsInstance<JsonObject>()
    }
    fun rejectAccess(root: Element) {
        val notice = root.select(".pay, .content").any { element ->
            val text = element.text().trim()
            text in setOf("立即打钱", "小孩子不能看", "等级不足", "请先登录", "請先登入")
        }
        if (notice || root.select("form[action*='/admin/pay'], input.cost[value]").any {
                it.tagName() == "form" || (it.attr("value").toIntOrNull() ?: 1) > 0
            }) fail("章节需要登录、等级权限或支付；不会自动解锁")
    }
    fun chapters(root: Element, base: String): List<NovelChapter> {
        require(applies(base))
        rejectAccess(root)
        val volumes = rows(root, "f-chapters-json")
        val chapters = rows(root, "chapters-json")
        val volumeIds = volumes.map { it.id("id") ?: fail("卷 ID 无效") }
        if (volumeIds.distinct().size != volumeIds.size) fail("卷 ID 重复")
        val chapterIds = chapters.map { it.id("id") ?: fail("章节 ID 无效") }
        if (chapterIds.distinct().size != chapterIds.size) fail("章节 ID 重复")
        val groups = chapters.groupBy { it.id("parent_id") ?: fail("章节所属卷无效") }
        if (groups.keys.any { it !in volumeIds }) fail("存在无法关联的章节")
        val result = mutableListOf<NovelChapter>()
        for (volumeId in volumeIds) for (row in groups[volumeId].orEmpty()) {
            val cost = row.string("cost").toLongOrNull() ?: fail("章节价格字段无法确认")
            if (cost < 0) fail("章节价格字段无效")
            val title = row.string("title").takeIf(String::isNotBlank) ?: fail("章节标题为空")
            val cid = row.id("id")!!
            val url = base.toHttpUrlOrNull()!!.newBuilder().encodedPath("/admin/novelReading")
                .query(null).addQueryParameter("cid", cid).fragment(null).build().toString()
            result.add(NovelChapter(title, url, result.size, locked = cost > 0))
        }
        if (result.isEmpty()) fail("未找到章节")
        return result
    }
}
