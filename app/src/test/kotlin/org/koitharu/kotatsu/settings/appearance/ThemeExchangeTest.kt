package org.koitharu.kotatsu.settings.appearance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.legado.OnlineReaderWallpaperStore.Scope
import java.io.ByteArrayInputStream

class ThemeExchangeTest {
    private val base = SavedAppearance("测试主题", "RC22_HUE_210", 19, 180, 6, 20, "APP", 8,
        110, 180, 6, 20, "system", 8, 8, 8, 96)
    private val full = base.copy(placements = Scope.entries.associate { scope ->
        scope.name to SavedWallpaperPlacement(150, 10, 90, "MONOCHROME", 35, scope == Scope.SHELF)
    })

    @Test
    fun portableRoundTripAndLegacySnapshot() {
        assertEquals(full, ThemeExchange.read(ByteArrayInputStream(ThemeExchange.encode(full))))
        assertEquals(base, ThemeExchange.decode(ThemeExchange.encode(base)))
        assertTrue(base.validated())
        assertTrue(full.validated())
    }

    @Test
    fun readingLayoutRoundTripAndLegacyMissingField() {
        val updated = full.copy(readingLayout = SavedReadingLayout(3, 2, 600, 4, 1))
        assertEquals(updated, ThemeExchange.decode(ThemeExchange.encode(updated)))
        val legacy = ThemeExchange.encode(base).decodeToString()
            .replace(Regex(",\\s*\"readingLayout\"\\s*:\\s*null"), "")
        assertEquals(base, ThemeExchange.decode(legacy.encodeToByteArray()))
    }

    @Test
    fun rejectsInvalidReadingLayout() {
        val layout = SavedReadingLayout(3, 2, 600, 4, 1)
        assertTrue(layout.validated())
        listOf(layout.copy(onlinePaperTexture = 5), layout.copy(epubPaperTexture = -1),
            layout.copy(onlineParagraphIndent = 3), layout.copy(epubParagraphIndent = -1),
            layout.copy(onlineColumnWidth = 601)).forEach {
            assertFalse(full.copy(readingLayout = it).validated())
            assertTrue(runCatching { ThemeExchange.encode(full.copy(readingLayout = it)) }.isFailure)
        }
    }

    @Test
    fun rejectsUnsupportedVersionAndFormat() {
        val encoded = ThemeExchange.encode(full).decodeToString()
        assertTrue(runCatching {
            ThemeExchange.decode(encoded.replace("\"version\": 1", "\"version\": 2").encodeToByteArray())
        }.isFailure)
        assertTrue(runCatching {
            ThemeExchange.decode(encoded.replace("tsubaki-appearance", "other-format").encodeToByteArray())
        }.isFailure)
    }

    @Test
    fun rejectsBadPlacementValuesAndUnknownScopes() {
        val values = requireNotNull(full.placements)
        val reader = values.getValue(Scope.ONLINE.name)
        assertFalse(full.copy(placements = values - Scope.ONLINE.name).validated())
        assertFalse(full.copy(placements = values + ("UNKNOWN" to reader)).validated())
        assertFalse(full.copy(placements = values + (Scope.ONLINE.name to reader.copy(enhanced = true))).validated())
        assertFalse(full.copy(placements = values + (Scope.ONLINE.name to reader.copy(zoom = 201))).validated())
        assertFalse(full.copy(placements = values + (Scope.ONLINE.name to reader.copy(effect = "UNKNOWN"))).validated())
    }

    @Test
    fun rejectsOversizeMalformedAndInvalidUtf8() {
        assertTrue(runCatching {
            ThemeExchange.read(ByteArrayInputStream(ByteArray(ThemeExchange.MAX_BYTES + 1)))
        }.isFailure)
        assertTrue(runCatching { ThemeExchange.decode("{broken".encodeToByteArray()) }.isFailure)
        assertTrue(runCatching { ThemeExchange.decode(byteArrayOf(0xC3.toByte(), 0x28)) }.isFailure)
    }
}
