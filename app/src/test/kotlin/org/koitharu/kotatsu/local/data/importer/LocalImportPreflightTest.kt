package org.koitharu.kotatsu.local.data.importer

import org.junit.Assert.*
import org.junit.Test

class LocalImportPreflightTest {
    @Test fun classifiesRecognizedBooksAndUnsupportedFiles() {
        assertEquals(LocalImportPreflight.Kind.TXT, LocalImportPreflight.classify("小说.TXT"))
        assertEquals(LocalImportPreflight.Kind.ARCHIVE, LocalImportPreflight.classify("book.epub"))
        assertEquals(LocalImportPreflight.Kind.ARCHIVE, LocalImportPreflight.classify("comic.cbz"))
        assertEquals(LocalImportPreflight.Kind.UNSUPPORTED, LocalImportPreflight.classify("notes.exe"))
        assertEquals(LocalImportPreflight.Kind.UNREADABLE, LocalImportPreflight.classify(null))
    }

    @Test fun rejectsPathLikeControlAndOversizedNames() {
        for (name in listOf("../book.epub", "a\\book.txt", "bad\n.txt", ".", "..", "a".repeat(256))) {
            assertEquals(LocalImportPreflight.Kind.UNSAFE_NAME, LocalImportPreflight.classify(name))
        }
        assertTrue(LocalImportPreflight.safeName("日本語 中文 01.epub"))
    }

    @Test fun onlySupportedKindsCanBeSelected() {
        assertEquals(setOf(LocalImportPreflight.Kind.TXT, LocalImportPreflight.Kind.ARCHIVE),
            LocalImportPreflight.Kind.entries.filter(LocalImportPreflight::supported).toSet())
    }
}
