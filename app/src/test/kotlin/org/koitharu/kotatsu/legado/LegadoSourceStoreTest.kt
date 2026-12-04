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
        val result = store.saveAll(listOf(source(), unsupported(url = "https://deferred.example")))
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

    @Test fun mixedMediaImportKeepsMangaCandidatesDisabledAndOriginalRules() {
        val novel = source()
        val manga = LegadoSourcePreflight.inspect(source("Comic", "https://comic.example").original.toString()
            .replace("\"bookSourceName\"", "\"bookSourceType\":2,\"bookSourceName\"")).single()
        val mislabeled = LegadoSourcePreflight.inspect(source("Comic review", "https://review.example").original.toString()
            .replace("\"bookSourceName\"", "\"bookSourceGroup\":\"漫画\",\"bookSourceName\"")).single()
        val store = LegadoSourceStore(folder.root)
        val result = store.saveAll(listOf(novel, manga, mislabeled))
        assertEquals(3, result.saved)
        assertEquals(2, result.disabled)
        val saved = LegadoSourceStore(folder.root).list()
        assertEquals(1, LegadoSourceDiscovery.select(saved, "", LegadoSourceDiscovery.Status.READY).size)
        val candidates = LegadoSourceDiscovery.select(saved, "", LegadoSourceDiscovery.Status.MANGA_REVIEW)
        assertEquals(2, candidates.size)
        assertTrue(candidates.all { !it.enabled && !it.supportedSubset })
        assertEquals(manga.original["ruleContent"], candidates.first { it.url == manga.url }.original["ruleContent"])
        assertEquals(mislabeled.original["ruleContent"], candidates.first { it.url == mislabeled.url }.original["ruleContent"])
    }

    @Test fun upgradedRegistryDisablesNewlyUnsupportedSourcesWithoutBlockingWrites() {
        val old = LegadoSourcePreflight.inspect(source("Old comic", "https://old.example").original.toString()
            .replace("\"bookSourceName\"", "\"bookSourceGroup\":\"漫画\",\"bookSourceName\"")).single()
        assertFalse(old.supportedSubset)
        assertTrue(old.enabled)
        val untouched = source("User disabled", "https://disabled.example")
        val disabledOriginal = kotlinx.serialization.json.JsonObject(untouched.original.toMutableMap().apply {
            put("enabled", kotlinx.serialization.json.JsonPrimitive(false))
        })
        val registry = java.io.File(folder.root, "legado-sources.json")
        val legacyBytes = kotlinx.serialization.json.JsonArray(listOf(old.original, disabledOriginal)).toString()
        registry.writeText(legacyBytes, Charsets.UTF_8)

        val store = LegadoSourceStore(folder.root)
        val before = store.list().associateBy { it.url }
        assertFalse(before.getValue(old.url).enabled)
        assertFalse(before.getValue(old.url).supportedSubset)
        assertEquals(old.original["ruleContent"], before.getValue(old.url).original["ruleContent"])
        assertEquals(legacyBytes, registry.readText(Charsets.UTF_8))

        store.save(source("New", "https://new.example"))
        val saved = LegadoSourceStore(folder.root).list().associateBy { it.url }
        assertEquals(3, saved.size)
        assertFalse(saved.getValue(old.url).enabled)
        assertFalse(saved.getValue(untouched.url).enabled)
        assertEquals(old.original["ruleContent"], saved.getValue(old.url).original["ruleContent"])
        assertTrue(saved.getValue("https://new.example").enabled)
        val persisted = LegadoSourcePreflight.inspect(registry.readText(Charsets.UTF_8))
        assertFalse(persisted.single { it.url == old.url }.enabled)
    }

    @Test fun upgradedRegistryAllowsConfirmedRemovalOfNewlyUnsupportedEntry() {
        val legacy = unsupported("Old source")
        val registry = java.io.File(folder.root, "legado-sources.json")
        registry.writeText(kotlinx.serialization.json.JsonArray(listOf(legacy.original)).toString(), Charsets.UTF_8)
        val store = LegadoSourceStore(folder.root)
        val reviewed = store.list().single()
        assertFalse(reviewed.enabled)
        assertTrue(store.removeIfUnchanged(reviewed))
        assertTrue(store.list().isEmpty())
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
