package io.github.hgwdwi.tsubakireader.next.source

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.nodes.Element

/**
 * Reads literal pagination metadata from public HTML without evaluating page scripts.
 * This profile never implements login, search guards, cookie generation or access bypass.
 */
internal object BilinovelPublicPagination {
    private val hosts = setOf("bilinovel.com", "www.bilinovel.com", "bilinovel.net", "www.bilinovel.net")
    private val chapterPath = Regex("""^([0-9]+)(?:_([1-9][0-9]*))?\.html$""")
    private val idField = Regex("""\bchapterid\s*:\s*['"]([0-9]+)['"]""")
    private val nextField = Regex("""\burl_next\s*:\s*['"]([^'"\\\r\n]{0,2048})['"]""")
    private const val MAX_SCRIPT_CHARS = 262_144

    fun applies(baseUrl: String, declaredNextRule: String): Boolean {
        val base = baseUrl.toHttpUrlOrNull() ?: return false
        return base.isHttps && base.host in hosts && base.port == 443 &&
            (declaredNextRule.startsWith("@js:", true) || declaredNextRule.startsWith("<js>", true))
    }

    private fun invalid(): Nothing = throw LegadoSourceException(
        "CONTENT_PAGINATION", "哔哩轻小说公开分页字段无法安全确认；请检查书源规则"
    )

    private fun sameOrigin(a: HttpUrl, b: HttpUrl): Boolean =
        a.scheme == b.scheme && a.host == b.host && a.port == b.port

    fun nextPage(root: Element, pageUrl: String, baseUrl: String): String? {
        val current = pageUrl.toHttpUrlOrNull() ?: invalid()
        val base = baseUrl.toHttpUrlOrNull() ?: invalid()
        if (!current.isHttps || current.host !in hosts || current.port != 443 ||
            !sameOrigin(current, base) || current.username.isNotEmpty() || current.password.isNotEmpty()) invalid()
        val currentName = current.pathSegments.lastOrNull() ?: invalid()
        val currentMatch = chapterPath.matchEntire(currentName) ?: invalid()
        val currentId = currentMatch.groupValues[1]
        val currentPage = currentMatch.groupValues[2].ifBlank { "1" }.toIntOrNull() ?: invalid()
        val candidates = root.select("script:not([src])").asSequence()
            .map { it.data() }.filter { it.length <= MAX_SCRIPT_CHARS }
            .filter { idField.containsMatchIn(it) && nextField.containsMatchIn(it) }
            .map { script ->
                val ids = idField.findAll(script).map { it.groupValues[1] }.distinct().toList()
                val next = nextField.findAll(script).map { it.groupValues[1] }.distinct().toList()
                if (ids.size != 1 || next.size != 1) invalid()
                ids.single() to next.single()
            }.distinct().take(2).toList()
        if (candidates.size != 1) invalid()
        val (id, literal) = candidates.single()
        if (id != currentId) invalid()
        if (literal.isBlank()) return null
        val next = current.resolve(literal) ?: invalid()
        if (!sameOrigin(current, next) || next.username.isNotEmpty() || next.password.isNotEmpty()) invalid()
        val nextMatch = chapterPath.matchEntire(next.pathSegments.lastOrNull().orEmpty()) ?: invalid()
        if (nextMatch.groupValues[1] != currentId) return null // next chapter, never merge
        val nextPage = nextMatch.groupValues[2].ifBlank { "1" }.toIntOrNull() ?: invalid()
        if (current.pathSegments.dropLast(1) != next.pathSegments.dropLast(1) ||
            nextPage != currentPage + 1 || next.query != current.query || next.fragment != null) invalid()
        return next.toString()
    }
}
