package org.koitharu.kotatsu.settings.appearance

import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedAppearanceTest {
    private val sample = SavedAppearance("My theme", "RC21_WASHI", 19, 180, 6, 20, "APP", 8,
        110, 180, 6, 20, "system", 8, 8, 8, 96)
    private fun encode(items: List<SavedAppearance>) =
        Json.encodeToString(ListSerializer(SavedAppearance.serializer()), items)

    @Test
    fun roundTrip() {
        assertTrue(sample.validated())
        assertEquals(listOf(sample), SavedAppearanceStore.decode(encode(listOf(sample))))
        assertTrue(SavedAppearanceStore.decode("").isEmpty())
    }

    @Test
    fun rejectsInvalidValues() {
        assertFalse(sample.copy(name = " ").validated())
        assertFalse(sample.copy(scheme = "UNKNOWN").validated())
        assertFalse(sample.copy(epubTheme = "UNKNOWN").validated())
        assertFalse(sample.copy(onlineWallpaper = 16).validated())
        assertFalse(sample.copy(cardOpacity = 84).validated())
        assertFalse(sample.copy(onlineFontSize = 37).validated())
    }

    @Test
    fun rejectsDuplicateAndOversizeCollections() {
        assertTrue(runCatching { SavedAppearanceStore.decode(encode(listOf(sample, sample))) }.isFailure)
        assertTrue(runCatching {
            SavedAppearanceStore.decode(encode(List(21) { sample.copy(name = "Theme $it") }))
        }.isFailure)
        assertTrue(runCatching { SavedAppearanceStore.decode("[" + " ".repeat(65536) + "]") }.isFailure)
        assertTrue(runCatching { SavedAppearanceStore.decode("{broken") }.isFailure)
    }
}
