package org.koitharu.kotatsu.legado

import org.jsoup.Jsoup
import org.jsoup.nodes.TextNode

/** Inert ordered blocks. Image anchors share the surrounding plain-text UTF-16 coordinate space. */
internal object OnlineNovelMixedContent {
    sealed interface Block {
        val start: Int
        data class Text(override val start: Int, val text: String) : Block
        data class Image(override val start: Int, val url: String) : Block
    }

    data class Content(val text: String, val blocks: List<Block>, val textOnlyFallback: Boolean = false)

    fun plain(text: String, fallback: Boolean = false): Content = Content(
        text, OnlineNovelTextChunks.split(text).map { Block.Text(it.start, it.text) }, fallback,
    )

    fun parse(html: String, chapterUrl: String, sourceUrl: String): Content {
        val sanitized = LegadoIllustrationHtml.sanitize(html, chapterUrl, sourceUrl)
        val body = Jsoup.parseBodyFragment(sanitized).body()
        val images = body.select("img[src]")
        val urls = images.map { it.attr("src") }
        // Choose a marker absent from all source text; use one marker per image in DOM order.
        val original = LegadoTextExtractor.extract(body)
        val marker = "\uE000" + java.util.UUID.randomUUID().toString() + "\uE001"
        require(!original.contains(marker)) { "Illustration marker collision" }
        images.forEach { it.replaceWith(TextNode(marker)) }
        val extracted = LegadoTextExtractor.extract(body)
        val parts = extracted.split(marker)
        require(parts.size == urls.size + 1)
        val text = StringBuilder()
        val blocks = ArrayList<Block>()
        parts.forEachIndexed { index, part ->
            val start = text.length
            OnlineNovelTextChunks.split(part).forEach { blocks.add(Block.Text(start + it.start, it.text)) }
            text.append(part)
            if (index < urls.size) blocks.add(Block.Image(text.length, urls[index]))
        }
        require(text.length <= 2_000_000 && (text.isNotBlank() || urls.isNotEmpty())) { "Empty or oversized chapter" }
        return Content(text.toString(), blocks)
    }

    /** Choose the first block at an exact anchor, or the last block before it. */
    fun indexForOffset(blocks: List<Block>, offset: Int): Int {
        if (blocks.isEmpty()) return 0
        var low = 0
        var high = blocks.size
        val target = offset.coerceAtLeast(0)
        while (low < high) {
            val mid = (low + high) ushr 1
            if (blocks[mid].start < target) low = mid + 1 else high = mid
        }
        if (low < blocks.size && blocks[low].start == target) return low
        return (low - 1).coerceIn(0, blocks.lastIndex)
    }
}
