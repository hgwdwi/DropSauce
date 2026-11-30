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
}
