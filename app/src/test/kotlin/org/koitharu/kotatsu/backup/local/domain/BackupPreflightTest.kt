package org.koitharu.kotatsu.backup.local.domain

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream

class BackupPreflightTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun stagingPreservesBytesAndCalculatesSha256() {
        val file = folder.newFile()
        val digest = BackupPreflight.stage(ByteArrayInputStream("abc".toByteArray()), file)
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", digest)
        assertEquals("abc", file.readText())
        assertThrows(IllegalArgumentException::class.java) {
            BackupPreflight.stage(ByteArrayInputStream(byteArrayOf()), file)
        }
    }

    @Test fun selectionRequiresAvailableSectionsAndDependencies() {
        val review = BackupPreflight.Review("hash", null,
            mapOf(BackupSection.FAVOURITES to 1, BackupSection.CATEGORIES to 2), 0, 0)
        BackupPreflight.validateSelection(setOf(BackupSection.FAVOURITES, BackupSection.CATEGORIES), review)
        assertThrows(IllegalArgumentException::class.java) {
            BackupPreflight.validateSelection(setOf(BackupSection.FAVOURITES), review)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackupPreflight.validateSelection(setOf(BackupSection.HISTORY), review)
        }
    }
}
