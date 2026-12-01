package org.koitharu.kotatsu.legado

/** Lossless UTF-16 anchors; prefer paragraph and safe typographic boundaries within the chunk budget. */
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
                // The renderer lays chunks out independently. Avoid introducing a forced
                // line break immediately before closing punctuation or inside common Unicode sequences.
                val lower = maxOf(start + 1, end - minOf(32, maxChars / 2))
                val preferred = (end downTo lower).firstOrNull { isPreferredBoundary(text, it) }
                if (preferred != null) end = preferred
                // A pathological cluster may exceed the whole budget; keep the hard size bound
                // and always preserve complete UTF-16 surrogate pairs.
                if (text[end - 1].isHighSurrogate() && text[end].isLowSurrogate()) end--
            }
            result.add(Chunk(start, text.substring(start, end)))
            start = end
        }
        return result
    }

    private const val OPENING = "（［｛〔〈《「『【〖〘〚‘“("
    private const val CLOSING = "、。，．！？：；）］｝〕〉》」』】〗〙〛’”!?.,;:…‥"
    private fun isPreferredBoundary(text: String, index: Int): Boolean {
        if (text[index - 1].isHighSurrogate() && text[index].isLowSurrogate()) return false
        val before = text.codePointBefore(index)
        val after = text.codePointAt(index)
        if (before == 13 && after == 10 || before == 0x200D || after == 0x200D) return false
        if (before.toChar() in OPENING || after.toChar() in CLOSING) return false
        val category = Character.getType(after)
        return category != Character.NON_SPACING_MARK.toInt() &&
            category != Character.COMBINING_SPACING_MARK.toInt() &&
            category != Character.ENCLOSING_MARK.toInt() &&
            after !in 0x1F3FB..0x1F3FF && after !in 0xE0100..0xE01EF
    }

    fun indexForOffset(chunks: List<Chunk>, offset: Int): Int {
        if (chunks.isEmpty()) return 0
        val index = chunks.binarySearchBy(offset.coerceAtLeast(0)) { it.start }
        return if (index >= 0) index else (-index - 2).coerceIn(0, chunks.lastIndex)
    }
}
