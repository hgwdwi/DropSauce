package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.text.Normalizer
import java.util.Locale

/** Metadata classification only. Never translates or executes an imported manga rule. */
internal object LegadoMediaClassification {
    enum class Kind { TEXT, MANGA, MANGA_REVIEW, OTHER }

    fun classify(item: JsonObject): Kind {
        val declared = (item["bookSourceType"] as? JsonPrimitive)?.contentOrNull.orEmpty().trim()
        if (declared == "2") return Kind.MANGA
        if (declared.isNotEmpty() && declared != "0") return Kind.OTHER
        // Some exports label a manga source as text. Only exact group tokens
        // are used for conservative review, not name substring or URL guesses.
        val group = (item["bookSourceGroup"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val tokens = Normalizer.normalize(group, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT).split(',', ';', '、', '，', '；').map { it.trim() }
        return if (tokens.any { it in setOf("漫画", "漫畫", "マンガ", "manga", "comics") })
            Kind.MANGA_REVIEW else Kind.TEXT
    }

    fun isMangaCandidate(item: JsonObject): Boolean =
        classify(item) in setOf(Kind.MANGA, Kind.MANGA_REVIEW)
}
