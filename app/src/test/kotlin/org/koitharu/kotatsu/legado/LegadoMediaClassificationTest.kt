package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

class LegadoMediaClassificationTest {
    private fun classify(type: Int?, group: String = "") = LegadoMediaClassification.classify(
        JsonObject(buildMap {
            if (type != null) put("bookSourceType", JsonPrimitive(type))
            put("bookSourceGroup", JsonPrimitive(group))
        }),
    )

    @Test fun explicitMangaAndOtherTypes() {
        assertEquals(LegadoMediaClassification.Kind.MANGA, classify(2))
        assertEquals(LegadoMediaClassification.Kind.OTHER, classify(1))
        assertEquals(LegadoMediaClassification.Kind.OTHER, classify(3))
    }

    @Test fun textWithExactMangaGroupIsReviewOnly() {
        assertEquals(LegadoMediaClassification.Kind.MANGA_REVIEW, classify(0, "轻小说，漫画"))
        assertEquals(LegadoMediaClassification.Kind.MANGA_REVIEW, classify(null, " ＭＡＮＧＡ "))
    }

    @Test fun ordinaryTextGroupIsNotGuessedFromSubstring() {
        assertEquals(LegadoMediaClassification.Kind.TEXT, classify(0, "漫画改编小说"))
        assertEquals(LegadoMediaClassification.Kind.TEXT, classify(null, "轻小说"))
    }
}
