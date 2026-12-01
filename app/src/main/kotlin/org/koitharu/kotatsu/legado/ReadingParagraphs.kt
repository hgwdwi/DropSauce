package org.koitharu.kotatsu.legado

/** Visual indentation only; never change the underlying UTF-16 text or stored offsets. */
internal object ReadingParagraphs {
    fun normalizeIndent(value: Int): Int = value.coerceIn(0, 2)

    fun indentRanges(text: CharSequence, startsParagraph: Boolean = true): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        var start = 0
        var actualStart = startsParagraph
        while (start < text.length) {
            val newline = text.indexOf('\n', start)
            val end = if (newline < 0) text.length else newline + 1
            // Preserve existing manual indentation, blank lines and continuation fragments.
            if (actualStart && !text[start].isWhitespace()) ranges.add(start until end)
            start = end
            actualStart = true
        }
        return ranges
    }

    fun startsParagraph(blocks: List<OnlineNovelMixedContent.Block>, index: Int): Boolean {
        val previous = blocks.getOrNull(index - 1)
        return previous !is OnlineNovelMixedContent.Block.Text || previous.text.endsWith('\n')
    }

    val columnWidths: List<Int> = listOf(0, 480, 600, 720)

    fun normalizeWidth(value: Int): Int = value.takeIf { it in columnWidths } ?: 0
}
