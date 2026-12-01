package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelPortableBackupTest {
    @Test fun excludesQueryFragmentCredentialsAndNonHttpUrls() {
        assertTrue(OnlineNovelPortableBackup.safeUrl("https://example.org/book/1"))
        for (url in listOf("https://example.org/book?token=secret", "https://example.org/#part",
            "https://user:password@example.org/book", "file:///book", " https://example.org/book")) {
            assertFalse(OnlineNovelPortableBackup.safeUrl(url))
        }
    }

    @Test fun shelfRestorePreservesExistingGroupAndEdition() {
        val dir = java.nio.file.Files.createTempDirectory("shelf-restore").toFile()
        try {
            val store = OnlineNovelShelfStore(dir)
            val entry = OnlineNovelShelfStore.Entry("https://example.org", "a".repeat(64),
                "https://example.org/book", "Book", null, 1L, "Original")
            assertTrue(OnlineNovelPortableBackup.eligible(entry))
            assertFalse(OnlineNovelPortableBackup.eligible(entry.copy(bookUrl = "https://other.example/book")))
            assertEquals(entry, store.restoreMissing(entry))
            assertEquals(entry, store.restoreMissing(entry.copy(group = "Incoming", sourceFingerprint = "b".repeat(64))))
            assertEquals(listOf(entry), store.list())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun retryAfterShelfOnlyRestorePreservesLocalLabelsAndMergesBookmarksOnce() {
        val dir = java.nio.file.Files.createTempDirectory("restore-retry").toFile()
        try {
            val shelf = OnlineNovelShelfStore(dir)
            val entry = OnlineNovelShelfStore.Entry("https://example.org", "a".repeat(64),
                "https://example.org/book", "Book", null, 1L, "Original")
            // Simulate interruption after the shelf store has been committed.
            shelf.restoreMissing(entry)
            assertTrue(shelf.editLabelBatch(shelf.list().toSet(), "Local", true))
            val marks = OnlineNovelBookmarkStore(dir)
            val key = OnlineNovelBookmarkStore.key(entry.sourceUrl, entry.bookUrl, entry.sourceFingerprint)
            val position = OnlineNovelSession.Position("https://example.org/chapter/1", 10, 1)
            val local = marks.add(key, "Local title", position)
            val incoming = listOf(local.copy(id = java.util.UUID.randomUUID().toString(), chapterTitle = "Incoming"),
                local.copy(id = java.util.UUID.randomUUID().toString(), offset = 20))
            repeat(2) {
                shelf.restoreMissing(entry.copy(group = "Backup group"))
                marks.restoreMissing(key, incoming)
            }
            assertEquals("Original", shelf.list().single().group)
            assertEquals(listOf("Local"), shelf.list().single().labels)
            assertEquals(setOf(local, incoming[1]), marks.list(key).toSet())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun rejectedBookmarkBatchDoesNotPartiallyWrite() {
        val dir = java.nio.file.Files.createTempDirectory("restore-invalid").toFile()
        try {
            val marks = OnlineNovelBookmarkStore(dir)
            val key = "a".repeat(64)
            val local = marks.add(key, "Local", OnlineNovelSession.Position("https://example.org/chapter/1", 10, 1))
            val file = java.io.File(dir, "online-bookmarks-v1.json")
            val before = file.readBytes()
            val valid = local.copy(id = java.util.UUID.randomUUID().toString(), offset = 20)
            val invalid = valid.copy(id = java.util.UUID.randomUUID().toString(), offset = -1)
            assertTrue(runCatching { marks.restoreMissing(key, listOf(valid, invalid)) }.isFailure)
            assertArrayEquals(before, file.readBytes())
            assertEquals(listOf(local), marks.list(key))
        } finally {
            dir.deleteRecursively()
        }
    }
}
