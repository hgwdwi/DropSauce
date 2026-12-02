package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LegadoSourceStoreTest {

    @get:Rule val folder = TemporaryFolder()

    private fun source(name: String = "Fixture", url: String = "https://example.com"): LegadoSourcePreflight.Inspection =
        LegadoSourcePreflight.inspect("""
            {
              "bookSourceName":"$name",
              "bookSourceUrl":"$url",
              "searchUrl":"/search?q={{key}}",
              "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
              "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
              "ruleContent":{"content":"@css:#content@html"}
            }
        """.trimIndent()).single()

    private fun unsupported(
        name: String = "Deferred",
        url: String = "https://example.com",
    ): LegadoSourcePreflight.Inspection {
        val json = source(name, url).original.toString().replace(
            "\"bookSourceName\"",
            "\"jsLib\":\"function helper() {}\",\"bookSourceName\"",
        )
        return LegadoSourcePreflight.inspect(json).single()
    }

    @Test fun persistsAndReloadsReviewedSources() {
        val store = LegadoSourceStore(folder.root)
        assertTrue(store.list().isEmpty())
        store.save(source())
        store.save(source("Second", "https://second.example"))
        assertEquals(listOf("Fixture", "Second"), LegadoSourceStore(folder.root).list().map { it.name })
    }

    @Test fun updatesSourceWithoutDuplicatesAndRemoves() {
        val store = LegadoSourceStore(folder.root)
        store.save(source())
        store.save(source("Renamed"))
        assertEquals("Renamed", store.list().single().name)
        assertTrue(store.remove("https://example.com"))
        assertFalse(store.remove("https://example.com"))
        assertTrue(LegadoSourceStore(folder.root).list().isEmpty())
    }

    @Test fun confirmedRemovalRejectsUpdatedConfigurationAcrossInstances() {
        val first = LegadoSourceStore(folder.root)
        val second = LegadoSourceStore(folder.root)
        first.save(source())
        val snapshot = first.list().single()
        second.save(source("Changed"))
        assertFalse(first.removeIfUnchanged(snapshot))
        assertEquals("Changed", first.list().single().name)
        assertTrue(second.removeIfUnchanged(first.list().single()))
        assertFalse(first.removeIfUnchanged(snapshot))
        assertTrue(first.list().isEmpty())
    }

    @Test fun rejectsUnsupportedSourceWithoutDestroyingRegistry() {
        val store = LegadoSourceStore(folder.root)
        store.save(source())
        try {
            store.save(source("Invalid", "file:///sdcard"))
            fail("Unsupported source accepted")
        } catch (_: IllegalArgumentException) {
            assertEquals("Fixture", store.list().single().name)
        }
    }

    @Test fun saveForLaterPreservesUnsupportedSourceAsDisabled() {
        val store = LegadoSourceStore(folder.root)
        store.saveForLater(unsupported())
        val saved = store.list().single()
        assertEquals("Deferred", saved.name)
        assertFalse(saved.supportedSubset)
        assertFalse(saved.enabled)
        assertEquals(1, LegadoSourceDiscovery.select(
            store.list(), "", LegadoSourceDiscovery.Status.UNSUPPORTED,
        ).size)
    }

    @Test fun saveAllPersistsMixedSourcesAndDisablesUnsupportedEntries() {
        val store = LegadoSourceStore(folder.root)
        val result = store.saveAll(listOf(source(), unsupported("Deferred", "https://deferred.example")))
        val saved = store.list().associateBy { it.name }
        assertEquals(2, result.saved)
        assertEquals(1, result.disabled)
        assertEquals(0, result.duplicatesSkipped)
        assertTrue(saved.getValue("Fixture").supportedSubset)
        assertTrue(saved.getValue("Fixture").enabled)
        assertFalse(saved.getValue("Deferred").supportedSubset)
        assertFalse(saved.getValue("Deferred").enabled)
    }

    @Test fun saveAllSkipsDuplicateUrlsWithoutOverwritingTheFirstCandidate() {
        val store = LegadoSourceStore(folder.root)
        val result = store.saveAll(listOf(source(), source("Second name")))
        assertEquals(1, result.saved)
        assertEquals(1, result.duplicatesSkipped)
        assertEquals("Fixture", store.list().single().name)
    }

    @Test fun seedBundledOnceMergesMissingSourcesWithoutReplacingUserEdits() {
        val store = LegadoSourceStore(folder.root)
        store.save(source("User edited"))
        val pack = kotlinx.serialization.json.JsonArray(listOf(
            source("Bundled replacement").original,
            source("New bundled", "https://new.example").original,
            unsupported("Deferred", "https://deferred.example").original,
        )).toString()

        val result = store.seedBundledOnce(pack)!!
        val saved = store.list().associateBy { it.url }
        assertEquals(2, result.added)
        assertEquals(1, result.alreadyPresent)
        assertEquals(1, result.disabled)
        assertEquals(3, result.total)
        assertEquals("User edited", saved.getValue("https://example.com").name)
        assertTrue(saved.getValue("https://new.example").enabled)
        assertFalse(saved.getValue("https://deferred.example").enabled)
        assertNull(store.seedBundledOnce(pack))
    }
}
