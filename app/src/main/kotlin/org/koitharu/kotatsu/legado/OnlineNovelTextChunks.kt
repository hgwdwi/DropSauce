package org.koitharu.kotatsu.legado

/** Lossless UTF-16 anchors for a lazily rendered chapter. Never split surrogate pairs. */
internal object OnlineNovelTextChunks {
    data class Chunk(val start: Int, val text: String)

    fun split(text: String, maxChars: Int = 256): List<Chunk> {
        require(maxChars >= 2)
        val result = ArrayList<Chunk>()
        var start = 0
        while (start < text.length) {
            var end = start + minOf(maxChars, text.length - start)
            if (end < text.length) {
                // Search only the current window, including chapters with no line breaks.
                for (i in end - 1 downTo start + maxChars / 2) {
                    if (text[i] == '\n') {
                        end = i + 1
                        break
                    }
                }
                if (text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
            }
            result.add(Chunk(start, text.substring(start, end)))
            start = end
        }
        return result
    }

    fun indexForOffset(chunks: List<Chunk>, offset: Int): Int {
        if (chunks.isEmpty()) return 0
        val index = chunks.binarySearchBy(offset.coerceAtLeast(0)) { it.start }
        return if (index >= 0) index else (-index - 2).coerceIn(0, chunks.lastIndex)
    }
}
