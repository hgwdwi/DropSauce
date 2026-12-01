package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MangaWorkshopIntegrationTest {
    @get:Rule val directory = TemporaryFolder()

    private fun add(store: MangaWorkshopRegistry, host: String, enabled: Boolean = true): MangaWorkshopRegistry.Entry {
        val entry = store.create(MangaWorkshopSource.template.replace("example.invalid", host), "")
        return if (enabled) store.setEnabled(entry, true) else entry
    }

    @Test fun planIncludesOnlyExplicitlySelectedSources() {
        val store = MangaWorkshopRegistry(directory.root)
        val a = add(store, "a.example")
        add(store, "b.example")
        val c = add(store, "c.example")
        assertEquals(listOf("https://c.example/search?q=two%20words",
            "https://a.example/search?q=two%20words"), MangaWorkshopBatch.plan(listOf(c, a), "two words"))
    }

    @Test fun planRejectsDisabledDuplicateOrExcessSources() {
        val store = MangaWorkshopRegistry(directory.root)
        val entries = (1..5).map { add(store, "source$it.example") }
        val disabled = add(store, "inactive.example", false)
        for (selection in listOf(emptyList(), entries, listOf(entries.first(), entries.first()), listOf(disabled))) {
            assertTrue(runCatching { MangaWorkshopBatch.plan(selection, "test") }.isFailure)
        }
        assertTrue(runCatching { MangaWorkshopBatch.plan(entries.take(1), " ") }.isFailure)
    }

    @Test fun shelfKeepsDifferentEditionsAndDisabledSources() {
        val store = MangaWorkshopRegistry(directory.root)
        val a = add(store, "a.example")
        val b = add(store, "b.example")
        val first = store.saveBook(a, MangaWorkshopSource.Item("Same title", "https://a.example/book"))
        val second = store.saveBook(b, MangaWorkshopSource.Item("Same title", "https://b.example/book"))
        val disabled = store.setEnabled(b, false)
        val rows = MangaWorkshopRegistry(directory.root).shelf()
        assertEquals(2, rows.size)
        assertEquals(first, rows.single { it.source == a }.book)
        assertEquals(second, rows.single { it.source == disabled }.book)
        assertFalse(rows.single { it.book == second }.source.enabled)
    }

    @Test fun sourceRemovalUpdatesCrossSourceShelfOnlyForThatSource() {
        val store = MangaWorkshopRegistry(directory.root)
        val a = add(store, "a.example")
        val b = add(store, "b.example")
        store.saveBook(a, MangaWorkshopSource.Item("A", "https://a.example/book"))
        val book = store.saveBook(b, MangaWorkshopSource.Item("B", "https://b.example/book"))
        store.remove(a)
        assertEquals(listOf(MangaWorkshopRegistry.ShelfRow(b, book)), store.shelf())
    }
}
