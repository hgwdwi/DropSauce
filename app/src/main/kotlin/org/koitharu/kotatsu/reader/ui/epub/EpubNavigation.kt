package org.koitharu.kotatsu.reader.ui.epub

import java.text.Normalizer
import java.util.Locale

internal object EpubNavigation {
    data class Chapter(val id: Long, val title: String)
    data class Hit(val index: Int, val chapter: Chapter)

    private fun normalize(value: String): String =
        Normalizer.normalize(value.trim(), Normalizer.Form.NFKC).lowercase(Locale.ROOT)

    fun filter(chapters: List<Chapter>, query: String): List<Hit> {
        val q = normalize(query.take(128))
        val number = q.toIntOrNull()
        return chapters.mapIndexedNotNull { index, chapter ->
            if (q.isEmpty() || if (number != null) number == index + 1 else normalize(chapter.title).contains(q)) {
                Hit(index, chapter)
            } else null
        }
    }

    /** UTF-16 locator at a character boundary, not an exact visual page or grapheme. */
    fun offset(text: CharSequence, permille: Int): Int {
        if (text.isEmpty()) return 0
        val at = (text.lastIndex.toLong() * permille.coerceIn(0, 1000) / 1000).toInt()
        return if (at > 0 && text[at].isLowSurrogate() && text[at - 1].isHighSurrogate()) at - 1 else at
    }
}
