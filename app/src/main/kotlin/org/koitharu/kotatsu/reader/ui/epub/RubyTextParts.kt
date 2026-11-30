package org.koitharu.kotatsu.reader.ui.epub

/** Accept only a simple base + one ruby annotation; preserve complex markup as text. */
internal object RubyTextParts {
    data class Range(val start: Int, val end: Int)
    data class Parts(val base: String, val reading: String)

    fun extract(text: String, reading: Range, parens: List<Range>): Parts? {
        if (text.length !in 2..128 || '\n' in text || '\r' in text || '\uFFFC' in text) return null
        val ranges = (parens + reading).sortedBy { it.start }
        var cursor = 0
        for (range in ranges) {
            if (range.start < cursor || range.end <= range.start || range.end > text.length) return null
            cursor = range.end
        }
        // A single reading applies to the preceding base, never to text after it.
        val suffix = text.substring(reading.end).toCharArray()
        for (range in parens.filter { it.start >= reading.end }) {
            for (index in range.start until range.end) suffix[index - reading.end] = ' '
        }
        if (suffix.any { !it.isWhitespace() }) return null
        val base = buildString {
            var start = 0
            for (range in ranges) {
                append(text.substring(start, range.start))
                start = range.end
            }
            append(text.substring(start))
        }.trim()
        val rt = text.substring(reading.start, reading.end).trim()
        if (base.length !in 1..24 || rt.length !in 1..48) return null
        return Parts(base, rt)
    }
}
