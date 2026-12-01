package org.koitharu.kotatsu.backup.local.domain

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class BackupPreflightInstrumentedTest {
    private fun withArchive(vararg entries: Pair<String, String>, block: (File) -> Unit) {
        val file = File.createTempFile("review-test-", ".zip", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                entries.forEach { (name, content) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(content.toByteArray())
                    zip.closeEntry()
                }
            }
            block(file)
        } finally {
            file.delete()
        }
    }

    @Test fun validArchiveCountsRecordsAndReportsUnknownSections() {
        withArchive("index" to """[{"app_id":"example","app_version":1,"created_at":1,"format_version":1}]""",
            "history" to "[{},{}]", "settings" to "{}", "future" to "opaque") { file ->
            val review = BackupPreflight.inspect(file, "test")
            assertEquals(1, review.index?.formatVersion)
            assertEquals(2, review.counts[BackupSection.HISTORY])
            assertTrue(review.counts.containsKey(BackupSection.SETTINGS))
            assertEquals(1, review.unknownEntries)
        }
    }

    @Test fun malformedOrDuplicateOrFutureVersionFailsBeforeRestore() {
        withArchive("history" to "[{}] trailing") { file ->
            assertTrue(runCatching { BackupPreflight.inspect(file, "test") }.isFailure)
        }
        withArchive("history" to "[]", "HISTORY" to "[]") { file ->
            assertTrue(runCatching { BackupPreflight.inspect(file, "test") }.isFailure)
        }
        withArchive("index" to """[{"app_id":"example","app_version":1,"created_at":1,"format_version":99}]""",
            "history" to "[]") { file ->
            assertTrue(runCatching { BackupPreflight.inspect(file, "test") }.isFailure)
        }
    }

    @Test fun rejectsPathLikeEntriesAndTruncatedArchives() {
        for (name in listOf("../history", "folder/history", "folder\\history", "..")) {
            withArchive("history" to "[]", name to "[]") { file ->
                assertTrue(runCatching { BackupPreflight.inspect(file, "test") }.isFailure)
            }
        }
        withArchive("history" to "[{}]") { file ->
            val bytes = file.readBytes()
            file.writeBytes(bytes.copyOf(bytes.size - 12))
            assertTrue(runCatching { BackupPreflight.inspect(file, "test") }.isFailure)
        }
    }

    @Test fun rejectsCentralMetadataThatDiffersFromValidStreamingEntry() {
        withArchive("history" to "[{}]") { file ->
            assertEquals(1, BackupPreflight.inspect(file, "test").counts[BackupSection.HISTORY])
            val bytes = file.readBytes()
            val central = (0..bytes.size - 46).first {
                bytes[it] == 0x50.toByte() && bytes[it + 1] == 0x4b.toByte() &&
                    bytes[it + 2] == 0x01.toByte() && bytes[it + 3] == 0x02.toByte()
            }
            // Central CRC field only; leave local compressed data and descriptor intact.
            bytes[central + 16] = (bytes[central + 16].toInt() xor 1).toByte()
            file.writeBytes(bytes)
            assertTrue(runCatching { BackupPreflight.inspect(file, "test") }.isFailure)
        }
    }

    @Test fun reviewedStagingRejectsChangedProviderBytesBeforeSelection() {
        withArchive("history" to "[{}]") { original ->
            val stage = File.createTempFile("restore-fixture-", ".zip", original.parentFile)
            try {
                val review = original.inputStream().use { BackupPreflight.stageReviewed(it, stage, null) }
                val same = original.inputStream().use { BackupPreflight.stageReviewed(it, stage, review.sha256) }
                assertEquals(review, same)
                BackupPreflight.validateSelection(setOf(BackupSection.HISTORY), same)
                withArchive("history" to "[{},{}]") { changed ->
                    assertTrue(runCatching {
                        changed.inputStream().use { BackupPreflight.stageReviewed(it, stage, review.sha256) }
                    }.isFailure)
                }
            } finally {
                stage.delete()
            }
        }
    }

    @Test fun validStoredEntryAlsoPassesMetadataComparison() {
        val file = File.createTempFile("stored-fixture-", ".zip", InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)
        try {
            val data = "[{}]".toByteArray()
            val checksum = java.util.zip.CRC32().apply { update(data) }.value
            ZipOutputStream(file.outputStream()).use { zip ->
                val entry = ZipEntry("history").apply {
                    method = ZipEntry.STORED
                    size = data.size.toLong()
                    compressedSize = size
                    crc = checksum
                }
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
            assertEquals(1, BackupPreflight.inspect(file, "test").counts[BackupSection.HISTORY])
        } finally {
            file.delete()
        }
    }
}
