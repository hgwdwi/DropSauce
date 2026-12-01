package org.koitharu.kotatsu.lnreader

import org.junit.Assert.*
import org.junit.Test
import org.koitharu.kotatsu.settings.sources.catalog.LnStoreEntry
import org.koitharu.kotatsu.settings.sources.catalog.validateLnStoreEntries
import org.koitharu.kotatsu.settings.sources.catalog.isLnPlugin

class LnPluginIdentityTest {
    @Test fun safeIds() {
        listOf("arnovel", "69shuba", "sample-en", "sample_v2", "sample.zh").forEach {
            assertTrue(it, LnPluginIdentity.valid(it))
        }
        listOf("", ".", "..", "../outside", "a/b", "a\\b", "%2e%2e", "__proto__", "constructor",
            "prototype", "a b", "a".repeat(129)).forEach {
            assertFalse(it, LnPluginIdentity.valid(it))
        }
    }
    @Test fun acceptsOfficialIndexShape() {
        val row = LnStoreEntry("fixture", "Fixture", lang = "中文, 汉语, 漢語", version = "2.4.1",
            url = "https://example.com/plugins/Fixture[madara].js")
        val item = validateLnStoreEntries(listOf(row)).single()
        assertEquals("fixture", item.packageName)
        assertEquals("2.4.1", item.versionName)
        assertTrue(item.isLnPlugin)
    }
    @Test fun rejectsInvalidOrAmbiguousRows() {
        val row = LnStoreEntry("fixture", "Fixture", url = "https://example.com/fixture.js")
        listOf(listOf(row, row), listOf(row.copy(id = "../outside")),
            listOf(row.copy(url = "file:///fixture.js")),
            listOf(row.copy(url = "https://user:password@example.com/fixture.js")),
            listOf(row.copy(url = "https://example.com/fixture.apk"))).forEach { input ->
            assertTrue(runCatching { validateLnStoreEntries(input) }.isFailure)
        }
    }
}
