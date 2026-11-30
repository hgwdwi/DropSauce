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
}
