package io.github.hgwdwi.tsubakireader.next

import android.content.Context
import android.util.Log
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import org.junit.Assert.*

/**
 * Verifies Mihon source reconciliation against the application's real Room database.
 * The test row is restored or removed afterwards so this check is safe to repeat.
 */
internal object MihonSourcePersistenceAcceptance {
    suspend fun verify(
        context: Context,
        discovered: List<SourceRecordEntity>,
        expectedSourceId: String
    ) {
        require(discovered.any { it.id == expectedSourceId }) {
            "Discovered Mihon source record is missing"
        }

        var previousMihonRows: List<SourceRecordEntity> = emptyList()
        var previousCaptured = false
        try {
            val first = ReaderDatabase.get(context)
            previousMihonRows = first.sourceDao().getAll()
                .filter { it.classification == "MANGA_MIHO_APK" }
            previousCaptured = true

            first.reconcileMihonSources(discovered)
            assertUnverifiedAndDisabled(first, expectedSourceId)
            assertEquals(
                "Unverified source must not be enabled",
                0,
                first.sourceDao().setEnabled(expectedSourceId, true)
            )

            // Close the app's singleton and obtain a fresh instance for the reopen assertion.
            ReaderDatabase.closeForInstrumentationTest()
            val reopened = ReaderDatabase.get(context)
            assertUnverifiedAndDisabled(reopened, expectedSourceId)
            Log.i("MangaAcceptance", "LIVE_MIHON_SOURCE_PERSISTENCE_PASS reopen=PASS disabled=PASS database=APP")
        } finally {
            ReaderDatabase.closeForInstrumentationTest()
            if (previousCaptured) {
                val cleanup = ReaderDatabase.get(context)
                try {
                    val dao = cleanup.sourceDao()
                    val priorIds = previousMihonRows.mapTo(mutableSetOf()) { it.id }
                    dao.getAll()
                        .filter { it.classification == "MANGA_MIHO_APK" && it.id !in priorIds }
                        .forEach { dao.deleteById(it.id) }
                    if (previousMihonRows.isNotEmpty()) {
                        dao.updateRecords(previousMihonRows)
                    }
                } finally {
                    ReaderDatabase.closeForInstrumentationTest()
                }
            }
        }
    }

    private suspend fun assertUnverifiedAndDisabled(
        database: ReaderDatabase,
        expectedSourceId: String
    ) {
        val row = database.sourceDao().getAll().single { it.id == expectedSourceId }
        assertEquals("MANGA_MIHO_APK", row.classification)
        assertEquals("IMPORTED_UNVERIFIED", row.verificationState)
        assertFalse("New Mihon source must remain disabled", row.enabled)
        assertTrue("Live fetch is not a reader acceptance record", row.mangaAcceptanceJson.isBlank())
    }
}
