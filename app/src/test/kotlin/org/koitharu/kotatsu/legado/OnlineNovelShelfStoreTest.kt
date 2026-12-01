package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class OnlineNovelShelfStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun source(name: String = "Fixture", url: String = "https://example.com") =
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

    private val seed = LegadoCssReader.Book("Example", "https://example.com/book/1", "Author")

    @Test fun persistsAndReconstructsSeedAcrossInstances() {
        val first = OnlineNovelShelfStore(folder.root)
        assertTrue(first.list().isEmpty())
        val entry = first.save(source(), seed)
        val reopened = OnlineNovelShelfStore(folder.root)
        assertEquals(entry, reopened.list().single())
        assertEquals(seed, reopened.list().single().seed())
        assertTrue(reopened.contains(entry.sourceUrl, entry.bookUrl))
    }

    @Test fun duplicateSaveUpdatesWithoutReplacingAddedTime() {
        val store = OnlineNovelShelfStore(folder.root)
        val entry = store.save(source(), seed)
        store.save(source(), seed.copy(title = "Updated"))
        assertEquals("Updated", store.list().single().title)
        assertEquals(entry.addedAt, store.list().single().addedAt)
    }

    @Test fun staleOrMissingSourceCannotResolveUntilExplicitResave() {
        val store = OnlineNovelShelfStore(folder.root)
        val original = source()
        val updated = source("Changed")
        val entry = store.save(original, seed)
        assertNotNull(store.resolve(entry, listOf(original)))
        assertNull(store.resolve(entry, emptyList()))
        assertNull(store.resolve(entry, listOf(updated)))
        assertNotNull(store.resolve(store.save(updated, seed), listOf(updated)))
    }

    @Test fun rejectsTransientVariablesAndCrossOriginWithoutDestroyingExistingData() {
        val store = OnlineNovelShelfStore(folder.root)
        val entry = store.save(source(), seed)
        assertTrue(runCatching {
            store.save(source(), seed.copy(variables = mapOf("token" to "secret")))
        }.isFailure)
        assertTrue(runCatching {
            store.save(source(), seed.copy(url = "https://foreign.example/book"))
        }.isFailure)
        assertEquals(listOf(entry), store.list())
        assertFalse(File(folder.root, "online-shelf-v1.json").readText().contains("secret"))
    }

    @Test fun removesOnlySelectedEntry() {
        val store = OnlineNovelShelfStore(folder.root)
        val second = store.save(source(), seed.copy(url = "https://example.com/book/2"))
        val first = store.save(source(), seed)
        assertTrue(store.remove(first.sourceUrl, first.bookUrl))
        assertFalse(store.remove(first.sourceUrl, first.bookUrl))
        assertEquals(listOf(second), store.list())
    }

    @Test fun groupSurvivesReloadAndSourceRefresh() {
        val store = OnlineNovelShelfStore(folder.root)
        val entry = store.save(source(), seed)
        assertNull(entry.group)
        assertTrue(store.setGroup(entry.sourceUrl, entry.bookUrl, "  Light novels  "))
        assertEquals("Light novels", OnlineNovelShelfStore(folder.root).list().single().group)
        assertEquals("Light novels", store.save(source("Changed"), seed).group)
        assertTrue(store.setGroup(entry.sourceUrl, entry.bookUrl, " "))
        assertNull(store.list().single().group)
        assertFalse(store.setGroup(entry.sourceUrl, "https://example.com/missing", "Other"))
    }

    @Test fun invalidGroupDoesNotOverwriteRegistry() {
        val store = OnlineNovelShelfStore(folder.root)
        val entry = store.save(source(), seed)
        assertTrue(runCatching { store.setGroup(entry.sourceUrl, entry.bookUrl, "x".repeat(41)) }.isFailure)
        assertTrue(runCatching { store.setGroup(entry.sourceUrl, entry.bookUrl, "a\nb") }.isFailure)
        assertEquals(entry, store.list().single())
    }

    @Test fun legacyEntryWithoutGroupStillLoads() {
        val store = OnlineNovelShelfStore(folder.root)
        val entry = store.save(source(), seed)
        val file = File(folder.root, "online-shelf-v1.json")
        assertFalse(file.readText().contains("\"group\""))
        assertEquals(entry, OnlineNovelShelfStore(folder.root).list().single())
    }

    @Test fun alternateRetainsOriginalAndGroupAndExistingAlternate() {
        val store = OnlineNovelShelfStore(folder.root)
        val first = store.save(source(), seed)
        store.setGroup(first.sourceUrl, first.bookUrl, "Reading")
        val original = store.list().single()
        val other = source("Other", "https://other.example")
        val otherSeed = seed.copy(url = "https://other.example/book/1")
        val alternate = store.addAlternate(original, other, otherSeed)
        assertEquals("Reading", alternate.group)
        assertEquals(setOf(original, alternate), store.list().toSet())
        store.setGroup(alternate.sourceUrl, alternate.bookUrl, "Existing group")
        assertEquals("Existing group", store.addAlternate(original, other, otherSeed).group)
        assertEquals(2, store.list().size)
    }

    @Test fun alternateRejectsStaleOriginalForeignAndTransientSeed() {
        val store = OnlineNovelShelfStore(folder.root)
        val first = store.save(source(), seed)
        val other = source("Other", "https://other.example")
        val otherSeed = seed.copy(url = "https://other.example/book/1")
        assertTrue(runCatching { store.addAlternate(first, source(), seed) }.isFailure)
        assertTrue(runCatching { store.addAlternate(first, other, seed) }.isFailure)
        assertTrue(runCatching {
            store.addAlternate(first, other, otherSeed.copy(variables = mapOf("token" to "secret")))
        }.isFailure)
        store.setGroup(first.sourceUrl, first.bookUrl, "New")
        assertTrue(runCatching { store.addAlternate(first, other, otherSeed) }.isFailure)
        assertEquals(1, store.list().size)
        assertEquals("New", store.list().single().group)
    }

    @Test fun confirmedRemovalOnlyDeletesUnchangedEntry() {
        val store = OnlineNovelShelfStore(folder.root)
        val original = store.save(source(), seed)
        store.setGroup(original.sourceUrl, original.bookUrl, "Changed")
        assertFalse(store.removeIfUnchanged(original))
        val current = store.list().single()
        assertEquals("Changed", current.group)
        val alternate = store.save(source(), seed.copy(url = "https://example.com/book/2"))
        assertTrue(store.removeIfUnchanged(current))
        assertFalse(store.removeIfUnchanged(current))
        assertEquals(listOf(alternate), store.list())
    }

    @Test fun batchGroupAndUngroupPreserveUnselectedRecords() {
        val store = OnlineNovelShelfStore(folder.root)
        val a = store.save(source(), seed)
        val b = store.save(source(), seed.copy(url = "https://example.com/book/2"))
        val c = store.save(source(), seed.copy(url = "https://example.com/book/3"))
        assertTrue(store.setGroupBatch(setOf(a, b), "  Reading  "))
        val grouped = store.list().filter { it.group == "Reading" }.toSet()
        assertEquals(setOf(a.copy(group = "Reading"), b.copy(group = "Reading")), grouped)
        assertTrue(c in store.list())
        assertTrue(store.setGroupBatch(grouped, " "))
        assertEquals(setOf(a, b, c), OnlineNovelShelfStore(folder.root).list().toSet())
    }

    @Test fun batchMutationsRejectAnyStaleSnapshotWithoutPartialChanges() {
        val store = OnlineNovelShelfStore(folder.root)
        val a = store.save(source(), seed)
        val b = store.save(source(), seed.copy(url = "https://example.com/book/2"))
        store.setGroup(a.sourceUrl, a.bookUrl, "Changed")
        val before = store.list().toSet()
        assertFalse(store.setGroupBatch(setOf(a, b), "New"))
        assertFalse(store.removeBatch(setOf(a, b)))
        assertEquals(before, store.list().toSet())
    }

    @Test fun batchRemoveOnlySelectedEntriesAndRejectInvalidGroup() {
        val store = OnlineNovelShelfStore(folder.root)
        val a = store.save(source(), seed)
        val b = store.save(source(), seed.copy(url = "https://example.com/book/2"))
        val c = store.save(source(), seed.copy(url = "https://example.com/book/3"))
        assertTrue(runCatching { store.setGroupBatch(setOf(a, b), "x".repeat(41)) }.isFailure)
        assertTrue(runCatching { store.removeBatch(emptySet()) }.isFailure)
        assertEquals(setOf(a, b, c), store.list().toSet())
        assertTrue(store.removeBatch(setOf(a, b)))
        assertFalse(store.removeBatch(setOf(a, b)))
        assertEquals(listOf(c), OnlineNovelShelfStore(folder.root).list())
    }

    @Test fun malformedRegistryIsNotSilentlyOverwritten() {
        val store = OnlineNovelShelfStore(folder.root)
        val file = File(folder.root, "online-shelf-v1.json")
        file.writeText("{broken")
        assertTrue(runCatching { store.list() }.isFailure)
        assertTrue(runCatching { store.save(source(), seed) }.isFailure)
        assertEquals("{broken", file.readText())
    }

    @Test fun labelsPersistAndSurviveResaveAndAlternate() {
        val store = OnlineNovelShelfStore(folder.root)
        val original = store.save(source(), seed)
        assertTrue(original.labels.isEmpty())
        assertFalse(File(folder.root, "online-shelf-v1.json").readText().contains("\"labels\""))
        assertTrue(store.editLabelBatch(setOf(original), "  Fantasy  ", true))
        val labeled = OnlineNovelShelfStore(folder.root).list().single()
        assertEquals(listOf("Fantasy"), labeled.labels)
        assertTrue(store.editLabelBatch(setOf(labeled), "Fantasy", true))
        assertEquals(labeled, store.list().single())
        val changed = store.save(source("Updated"), seed)
        assertEquals(labeled.labels, changed.labels)
        val alternate = store.addAlternate(changed, source("Other", "https://other.example"),
            seed.copy(url = "https://other.example/book/1"))
        assertEquals(changed.labels, alternate.labels)
    }

    @Test fun labelsRejectStaleSelectionAndLimitWithoutPartialWrite() {
        val store = OnlineNovelShelfStore(folder.root)
        val a = store.save(source(), seed)
        val b = store.save(source(), seed.copy(url = "https://example.com/book/2"))
        repeat(OnlineShelfLabels.MAX_PER_BOOK) { index ->
            val current = store.list().single { it.bookUrl == a.bookUrl }
            assertTrue(store.editLabelBatch(setOf(current), "Label-$index", true))
        }
        val before = store.list().toSet()
        assertFalse(store.editLabelBatch(setOf(a, b), "New", true))
        assertTrue(runCatching { store.editLabelBatch(before, "Overflow", true) }.isFailure)
        assertEquals(before, store.list().toSet())
        assertTrue(store.editLabelBatch(before, "Label-0", false))
        assertTrue(store.list().none { "Label-0" in it.labels })
    }

    @Test fun legacyArchiveOmitsEmptyLabelsEvenWithDefaults() {
        val store = OnlineNovelShelfStore(folder.root)
        val entry = store.save(source(), seed)
        val json = Json { encodeDefaults = true }
        val book = OnlineNovelPortableBackup.Book(entry.copy(labels = emptyList()), emptyList())
        assertFalse(json.encodeToString(book).contains("\"labels\""))
    }

    @Test fun normalizesUnicodeAndRejectsInvalidLabels() {
        assertEquals("é", OnlineShelfLabels.normalize(" e\u0301 "))
        assertTrue(runCatching { OnlineShelfLabels.normalize("a\nb") }.isFailure)
        assertTrue(runCatching { OnlineShelfLabels.normalize("x".repeat(41)) }.isFailure)
        assertTrue(runCatching { OnlineShelfLabels.normalize(" ") }.isFailure)
    }
}
