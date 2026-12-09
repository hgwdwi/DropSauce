package io.github.hgwdwi.tsubakireader.next

import android.content.Context
import android.util.Log
import androidx.room.Room
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import org.junit.Assert.*

/** Shared file-backed Room check used by the fixture and opt-in live-extension tests. */
internal object MihonSourcePersistenceAcceptance {
    suspend fun verify(
        context: Context,
        discovered: List<SourceRecordEntity>,
        expectedSourceId: String
    ) {
        require(discovered.any { it.id == expectedSourceId }) {
            "Discovered Mihon source record is missing"
        }
        val databaseName = "goda-live-persistence-${System.currentTimeMillis()}.db"
        try {
            val first = Room.databaseBuilder(context, ReaderDatabase::class.java, databaseName).build()
            try {
                first.reconcileMihonSources(discovered)
                val row = first.sourceDao().getAll().single { it.id == expectedSourceId }
                assertEquals("MANGA_MIHO_APK", row.classification)
                assertEquals("IMPORTED_UNVERIFIED", row.verificationState)
                assertFalse("New Mihon source must remain disabled", row.enabled)
                assertTrue("Live fetch is not a reader acceptance record", row.mangaAcceptanceJson.isBlank())
                assertEquals(
                    "Unverified source must not be enabled",
                    0,
                    first.sourceDao().setEnabled(expectedSourceId, true)
                )
            } finally {
                first.close()
            }

            val reopened = Room.databaseBuilder(context, ReaderDatabase::class.java, databaseName).build()
            try {
                val row = reopened.sourceDao().getAll().single { it.id == expectedSourceId }
                assertEquals("MANGA_MIHO_APK", row.classification)
                assertEquals("IMPORTED_UNVERIFIED", row.verificationState)
                assertFalse("Source enabled state changed after database reopen", row.enabled)
                assertTrue("Unexpected trust evidence after database reopen", row.mangaAcceptanceJson.isBlank())
                Log.i("MangaAcceptance", "LIVE_MIHON_SOURCE_PERSISTENCE_PASS reopen=PASS disabled=PASS")
            } finally {
                reopened.close()
            }
        } finally {
            context.deleteDatabase(databaseName)
        }
    }
}
