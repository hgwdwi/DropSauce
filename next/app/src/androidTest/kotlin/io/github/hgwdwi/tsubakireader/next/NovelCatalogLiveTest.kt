package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.source.OkHttpRemoteSourcePackTransport
import io.github.hgwdwi.tsubakireader.next.source.RemoteNovelSourceCatalog
import io.github.hgwdwi.tsubakireader.next.source.RemoteNovelSourceImporter
import io.github.hgwdwi.tsubakireader.next.source.RemoteSourcePackTransport
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NovelCatalogLiveTest {
    @Test fun importsRealUpstreamPacksWithoutEnablingUnverifiedSources(): Unit = runBlocking {
        assumeTrue("Live network explicitly enabled",
            InstrumentationRegistry.getArguments().getString("liveNetwork") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, ReaderDatabase::class.java).build()
        try {
            val dao = db.sourceDao()
            val transport = OkHttpRemoteSourcePackTransport()
            val presets = RemoteNovelSourceCatalog.entries
            assertEquals(setOf("wenku8", "lk-lightnovel", "esjzone", "bilinovel", "masiro"),
                presets.map { it.id }.toSet())
            for (preset in presets) {
                val bytes = transport.fetch(preset.sourcePackUrl)
                // Replay identical real upstream bytes for deterministic idempotence verification.
                val importer = RemoteNovelSourceImporter(RemoteSourcePackTransport { url ->
                    assertEquals(preset.sourcePackUrl, url)
                    bytes
                })
                val first = importer.importPreset(preset, dao)
                val second = importer.importPreset(preset, dao)
                assertEquals(1, first.inserted)
                assertEquals(0, second.inserted)
                assertEquals(1, second.alreadyPresent)
                assertEquals("IMPORTED_UNVERIFIED", first.verificationState)
                val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
                Log.i("MangaAcceptance", "LIVE_NOVEL_PACK id=" + preset.id +
                    " bytes=" + bytes.size + " sha256=" + digest + " compatibility=" + first.compatibility)
            }
            val rows = dao.getAll()
            assertEquals(5, rows.size)
            assertTrue(rows.all { !it.enabled && it.verificationState == "IMPORTED_UNVERIFIED" })
            assertTrue(rows.all { dao.setEnabled(it.id, true) == 0 })
            Unit
        } finally { db.close() }
    }
}
