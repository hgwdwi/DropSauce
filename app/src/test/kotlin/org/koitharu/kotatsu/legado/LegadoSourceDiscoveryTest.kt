package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test

class LegadoSourceDiscoveryTest {
    private fun source(id: Int, name: String = "Source $id", enabled: Boolean = true,
                       supported: Boolean = true, group: String = "") =
        LegadoSourcePreflight.Inspection(name, "https://example.com/$id", enabled,
            if (supported) emptyList() else listOf("Unsupported"),
            buildJsonObject { put("bookSourceGroup", group); put("id", id) })

    @Test fun metadataSearchNormalizesAndMatchesGroupOrUrl() {
        val a = source(1, "ＡＢＣ", group = "轻小说")
        val b = source(2, "Other")
        assertEquals(listOf(a), LegadoSourceDiscovery.select(listOf(a, b), " abc "))
        assertEquals(listOf(a), LegadoSourceDiscovery.select(listOf(a, b), "轻小说"))
        assertEquals(listOf(b), LegadoSourceDiscovery.select(listOf(a, b), "example.com/2"))
    }

    @Test fun statusFiltersDistinguishReadyDisabledAndUnsupported() {
        val a = source(1)
        val b = source(2, enabled = false)
        val c = source(3, supported = false)
        val all = listOf(a, b, c)
        assertEquals(listOf(a), LegadoSourceDiscovery.select(all, "", LegadoSourceDiscovery.Status.READY))
        assertEquals(listOf(b), LegadoSourceDiscovery.select(all, "", LegadoSourceDiscovery.Status.DISABLED))
        assertEquals(listOf(c), LegadoSourceDiscovery.select(all, "", LegadoSourceDiscovery.Status.UNSUPPORTED))
    }

    @Test fun selectVisiblePreservesExistingSelectionAndCapsAtTen() {
        val visible = listOf(source(0, enabled = false)) + (1..20).map { source(it) }
        val existing = setOf(source(99).url, source(1).url)
        val selected = LegadoSourceDiscovery.addVisible(existing, visible)
        assertEquals(LegadoBatchSearch.MAX_SOURCES, selected.size)
        assertTrue(selected.containsAll(existing))
        assertFalse(source(0).url in selected)
        assertEquals(existing + (2..9).map { source(it).url }, selected)
    }

    @Test fun fingerprintSnapshotRejectsMissingDisabledAndChangedConfiguration() {
        val a = source(1, group = "Before")
        val selected = setOf(a.url)
        val expected = LegadoSourceDiscovery.fingerprints(listOf(a), selected)
        assertNotEquals(expected, LegadoSourceDiscovery.fingerprints(listOf(source(1, group = "After")), selected))
        assertTrue(runCatching { LegadoSourceDiscovery.fingerprints(emptyList(), selected) }.isFailure)
        assertTrue(runCatching { LegadoSourceDiscovery.fingerprints(listOf(a.copy(enabled = false)), selected) }.isFailure)
    }
}
