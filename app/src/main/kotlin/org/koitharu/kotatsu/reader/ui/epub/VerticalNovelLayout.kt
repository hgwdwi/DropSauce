package org.koitharu.kotatsu.reader.ui.epub

import java.text.BreakIterator
import java.util.Locale

/**
 * Experimental fixed-cell Japanese vertical layout, independent of Android.
 * Columns advance top-to-bottom, then right-to-left. Every token retains its
 * UTF-16 source offsets so a later reader adapter can map existing locators.
 */
internal object VerticalNovelLayout {
    enum class Orientation { UPRIGHT, ROTATED, TATE_CHU_YOKO, VERTICAL_PUNCTUATION, BREAK }

    data class Token(val start: Int, val end: Int, val source: String, val display: String, val orientation: Orientation, val reading: String = "")
    data class Column(val tokens: List<Token>, val start: Int, val end: Int)
    data class Page(val columns: List<Column>, val start: Int, val end: Int, val imageKey: Int? = null)

    private const val MAX_CHARS = 200_000
    private val noStart = "、。，．・：；？！ー〜～…‥）］｝〉》」』】〕〗〙〛’”ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ"
    private val noEnd = "（［｛〈《「『【〔〖〘〚‘“"
    private val vertical = mapOf(
        '、' to '︑', '。' to '︒', '，' to '︐', '：' to '︓', '；' to '︔',
        '！' to '︕', '？' to '︖', '…' to '︙', '（' to '︵', '）' to '︶',
        '［' to '﹇', '］' to '﹈', '｛' to '︷', '｝' to '︸',
        '〈' to '︿', '〉' to '﹀', '《' to '︽', '》' to '︾',
        '「' to '﹁', '」' to '﹂', '『' to '﹃', '』' to '﹄',
        '【' to '︻', '】' to '︼', '〔' to '︹', '〕' to '︺',
    )

    fun tokenize(text: String): List<Token> {
        require(text.length <= MAX_CHARS) { "Vertical layout section too large" }
        if (text.isEmpty()) return emptyList()
        val iterator = BreakIterator.getCharacterInstance(Locale.JAPANESE).apply { setText(text) }
        val raw = ArrayList<Token>()
        var start = iterator.first()
        while (true) {
            val end = iterator.next()
            if (end == BreakIterator.DONE) break
            val source = text.substring(start, end)
            val punctuation = source.singleOrNull()?.let(vertical::get)
            val first = source.codePointAt(0)
            val orientation = when {
                source == "\r\n" || source == "\r" || source == "\n" -> Orientation.BREAK
                punctuation != null -> Orientation.VERTICAL_PUNCTUATION
                first in 0x21..0x7e || source == "ー" || source == "―" || source == "—" -> Orientation.ROTATED
                else -> Orientation.UPRIGHT
            }
            raw.add(Token(start, end, source, punctuation?.toString() ?: source, orientation))
            start = end
        }
        // Combine an isolated two-digit run into a single horizontal cell.
        val result = ArrayList<Token>()
        var i = 0
        fun digit(index: Int) = raw.getOrNull(index)?.source?.let { it.length == 1 && it[0] in '0'..'9' } == true
        while (i < raw.size) {
            if (digit(i) && digit(i + 1) && !digit(i - 1) && !digit(i + 2)) {
                val a = raw[i]
                val b = raw[i + 1]
                val value = a.source + b.source
                result.add(Token(a.start, b.end, value, value, Orientation.TATE_CHU_YOKO))
                i += 2
            } else {
                result.add(raw[i++])
            }
        }
        return result
    }

    /**
     * Conservative kinsoku: move a break earlier if a closing mark would
     * begin the next column or an opening mark would end this one. If a
     * run cannot fit under these constraints, use a bounded hard break.
     * Newlines are retained as non-drawing tokens for offset continuity.
     */
    fun paginate(text: String, rows: Int, columnsPerPage: Int): List<Page> {
        return paginateTokens(tokenize(text), rows, columnsPerPage)
    }

    internal fun paginateTokens(tokens: List<Token>, rows: Int, columnsPerPage: Int): List<Page> {
        require(rows in 2..256 && columnsPerPage in 1..128)
        if (tokens.isEmpty()) return emptyList()
        val columns = ArrayList<Column>()
        var start = 0
        while (start < tokens.size) {
            var end = start
            var used = 0
            while (end < tokens.size && used < rows) {
                val token = tokens[end++]
                if (token.orientation == Orientation.BREAK) break
                used++
            }
            if (end < tokens.size && tokens[end - 1].orientation != Orientation.BREAK) {
                if (tokens[end].orientation == Orientation.BREAK) {
                    end++
                } else {
                    val hardEnd = end
                    while (end > start + 1 && (
                        breakText(tokens[end - 1]).lastOrNull()?.let { it in noEnd } == true ||
                        breakText(tokens[end]).firstOrNull()?.let { it in noStart } == true
                    )) end--
                    // Do not create a one-cell opening/closing-only column if it can be avoided.
                    if (end == start + 1 && (
                        breakText(tokens[end - 1]).lastOrNull()?.let { it in noEnd } == true ||
                        breakText(tokens[end]).firstOrNull()?.let { it in noStart } == true
                    )) end = hardEnd
                }
            }
            val slice = tokens.subList(start, end).toList()
            columns.add(Column(slice, slice.first().start, slice.last().end))
            start = end
        }
        return columns.chunked(columnsPerPage).map { chunk -> Page(chunk, chunk.first().start, chunk.last().end) }
    }

    private fun breakText(token: Token): String =
        if (token.orientation == Orientation.VERTICAL_PUNCTUATION) token.source else token.display

    fun pageForOffset(pages: List<Page>, offset: Int): Int? {
        if (pages.isEmpty() || offset < pages.first().start || offset > pages.last().end) return null
        if (offset == pages.last().end) return pages.lastIndex
        val found = pages.binarySearchBy(offset) { it.start }
        return if (found >= 0) found else (-found - 2).coerceAtLeast(0)
    }
}
