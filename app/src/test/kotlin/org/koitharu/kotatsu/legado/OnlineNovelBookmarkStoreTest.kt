package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class OnlineNovelBookmarkStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val key = OnlineNovelBookmarkStore.key("https://example.com", "https://example.com/book", "a".repeat(64))
    private val other = OnlineNovelBookmarkStore.key("https://example.com", "https://example.com/book", "b".repeat(64))
    private val position = OnlineNovelSession.Position("https://example.com/chapter", 12, 2)

    @Test fun persistsDeduplicatesAndIsolatesConfiguration() {
        val store = OnlineNovelBookmarkStore(folder.root)
        val first = store.add(key, "Chapter", position)
        assertEquals(first, store.add(key, "Renamed", position))
        val reopened = OnlineNovelBookmarkStore(folder.root)
        assertEquals(listOf(first), reopened.list(key))
        assertTrue(reopened.list(other).isEmpty())
        assertFalse(reopened.remove(other, first.id))
        assertTrue(reopened.remove(key, first.id))
        assertFalse(reopened.remove(key, first.id))
        assertTrue(reopened.list(key).isEmpty())
    }

    @Test fun sharedTextOffsetWithDifferentBlocksIsNotDeduplicated() {
        val store = OnlineNovelBookmarkStore(folder.root)
        val first = store.add(key, "Chapter", position)
        val second = store.add(key, "Chapter", position.copy(blockIndex = 3))
        assertNotEquals(first.id, second.id)
        assertEquals(setOf(first, second), store.list(key).toSet())
    }

    @Test fun invalidAndFullRecordsFailWithoutOverwriting() {
        val store = OnlineNovelBookmarkStore(folder.root)
        repeat(OnlineNovelBookmarkStore.MAX_PER_BOOK) { i ->
            store.add(key, "Chapter", position.copy(characterOffset = i))
        }
        val before = store.list(key).toSet()
        assertTrue(runCatching { store.add(key, "Overflow", position.copy(characterOffset = 1000)) }.isFailure)
        assertTrue(runCatching { store.add(other, "Invalid", position.copy(characterOffset = -1)) }.isFailure)
        assertEquals(before, store.list(key).toSet())
        assertEquals(1, listOf(store.add(other, "Other", position)).size)
        assertEquals(1, store.list(other).size)
    }

    @Test fun corruptRegistryFailsClosed() {
        val file = File(folder.root, "online-bookmarks-v1.json")
        file.writeText("{broken")
        val store = OnlineNovelBookmarkStore(folder.root)
        assertTrue(runCatching { store.list(key) }.isFailure)
        assertTrue(runCatching { store.add(key, "Chapter", position) }.isFailure)
        assertEquals("{broken", file.readText())
    }
}
