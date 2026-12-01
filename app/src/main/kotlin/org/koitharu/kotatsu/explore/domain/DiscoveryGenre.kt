package org.koitharu.kotatsu.explore.domain

import java.text.Normalizer
import java.util.Locale

internal enum class DiscoveryGenre(val aliases: Set<String>) {
    ROMANCE(setOf("romance", "恋爱", "恋愛", "爱情", "愛情")),
    SCHOOL(setOf("school", "school life", "校园", "校園", "学園", "学校生活")),
    FANTASY(setOf("fantasy", "奇幻", "幻想", "ファンタジー")),
    ADVENTURE(setOf("adventure", "冒险", "冒險", "冒険")),
    SLICE_OF_LIFE(setOf("slice of life", "日常", "日常生活")),
    MYSTERY(setOf("mystery", "悬疑", "懸疑", "推理", "ミステリー")),
    SCIENCE_FICTION(setOf("science fiction", "sci-fi", "sf", "科幻", "科学幻想")),
    COMEDY(setOf("comedy", "喜剧", "喜劇", "搞笑", "コメディ")),
    ACTION(setOf("action", "动作", "動作", "アクション")),
    HORROR(setOf("horror", "恐怖", "ホラー"));

    fun matches(raw: String): Boolean = normalize(raw) in aliases

    companion object {
        private val whitespace = Regex("[\\p{Z}\\s]+")
        fun normalize(raw: String): String = Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .trim().replace(whitespace, " ").lowercase(Locale.ROOT)

        fun classify(tags: Iterable<String>): Set<DiscoveryGenre> =
            entries.filterTo(linkedSetOf()) { genre -> tags.any(genre::matches) }
    }
}
