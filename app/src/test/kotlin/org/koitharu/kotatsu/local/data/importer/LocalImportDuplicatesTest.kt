package org.koitharu.kotatsu.local.data.importer

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class LocalImportDuplicatesTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun identicalBytesUnderDifferentNamesReuseExistingPath() {
        val stage = folder.newFile("incoming.tmp").apply { writeText("same bytes") }
        val existing = folder.newFile("old.epub").apply { writeText("same bytes") }
        assertEquals(existing, LocalImportDuplicates.find(stage, folder.root, "new.epub"))
        assertTrue(stage.exists())
        assertTrue(existing.exists())
    }

    @Test fun sameNameAndLengthDoNotEstablishIdentity() {
        val stage = folder.newFile("incoming.tmp").apply { writeText("abcd") }
        val existing = folder.newFile("book.epub").apply { writeText("wxyz") }
        folder.newFile("other.cbz").writeText("abcd")
        assertNull(LocalImportDuplicates.find(stage, folder.root, existing.name))
        assertEquals("wxyz", existing.readText())
    }

    @Test fun prefersMatchingNameAndRejectsEmptyInput() {
        val stage = folder.newFile("incoming.tmp").apply { writeText("abc") }
        folder.newFile("a.epub").writeText("abc")
        val preferred = folder.newFile("b.epub").apply { writeText("abc") }
        assertEquals(preferred, LocalImportDuplicates.find(stage, folder.root, preferred.name))
        stage.writeText("")
        assertNull(LocalImportDuplicates.find(stage, folder.root, preferred.name))
    }
}
