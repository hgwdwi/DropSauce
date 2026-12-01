package org.koitharu.kotatsu.backup.local.domain

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException

class BackupStagingTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun outputLimitIncludesSingleAndBulkWrites() {
        val bytes = ByteArrayOutputStream()
        val output = BackupStaging.bounded(bytes, 4)
        output.write(1)
        output.write(byteArrayOf(2, 3, 4))
        assertThrows(IOException::class.java) { output.write(5) }
        assertThrows(IOException::class.java) { output.write(byteArrayOf(5, 6)) }
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), bytes.toByteArray())
    }

    @Test fun cleanupDoesNotRemoveActiveOrUnrelatedFiles() {
        val first = BackupStaging.create(folder.root, "review")
        val directory = requireNotNull(first.parentFile)
        val stale = File(directory, "native-backup-restore-123.zip").apply {
            writeText("stale")
            assertTrue(setLastModified(System.currentTimeMillis() - 48L * 60 * 60 * 1000))
        }
        val unrelated = File(directory, "personal.zip").apply {
            writeText("keep")
            assertTrue(setLastModified(System.currentTimeMillis() - 48L * 60 * 60 * 1000))
        }
        assertTrue(first.setLastModified(System.currentTimeMillis() - 48L * 60 * 60 * 1000))
        val second = BackupStaging.create(folder.root, "write")
        try {
            assertFalse(stale.exists())
            assertTrue(first.exists())
            assertTrue(unrelated.exists())
            BackupStaging.release(unrelated)
            assertTrue(unrelated.exists())
        } finally {
            BackupStaging.release(first)
            BackupStaging.release(second)
        }
        assertFalse(first.exists())
        assertFalse(second.exists())
    }

    @Test fun failedProviderReadLeavesOnlyOwnedStageForCleanup() {
        val stage = BackupStaging.create(folder.root, "restore")
        val original = File(folder.root, "original.zip").apply { writeText("keep") }
        val input = object : java.io.InputStream() {
            private var read = false
            override fun read(): Int {
                if (read) throw IOException("fixture provider disconnected")
                read = true
                return 1
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (read) throw IOException("fixture provider disconnected")
                read = true
                buffer[offset] = 1
                return 1
            }
        }
        try {
            assertThrows(IOException::class.java) { BackupPreflight.stage(input, stage) }
            assertTrue(stage.exists())
        } finally {
            BackupStaging.release(stage)
        }
        assertFalse(stage.exists())
        assertEquals("keep", original.readText())
    }

    @Test fun interruptedCopyFailsAndOwnedStageIsReleased() {
        val stage = BackupStaging.create(folder.root, "restore")
        try {
            Thread.currentThread().interrupt()
            assertThrows(java.io.InterruptedIOException::class.java) {
                BackupPreflight.stage(java.io.ByteArrayInputStream(byteArrayOf(1, 2)), stage)
            }
        } finally {
            Thread.interrupted()
            BackupStaging.release(stage)
        }
        assertFalse(stage.exists())
    }
}
