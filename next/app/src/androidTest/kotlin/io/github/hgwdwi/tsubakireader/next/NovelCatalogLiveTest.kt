package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.source.OkHttpRemoteSourcePackTransport
import io.github.hgwdwi.tsubakireader.next.source.BuiltInNovelSourceCatalog
import io.github.hgwdwi.tsubakireader.next.source.LegadoNovelSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import io.github.hgwdwi.tsubakireader.next.source.SourceVerification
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
            val builtIn = BuiltInNovelSourceCatalog.records().single()
            assertEquals("BASIC_CSS_GET", builtIn.ruleCompatibility)
            assertEquals("IMPORTED_UNVERIFIED", builtIn.verificationState)
            assertEquals(1, dao.insertIfAbsent(listOf(builtIn)).count { it != -1L })

            val report = LegadoNovelSourceEngine().test(
                SourceDescriptor(
                    id = builtIn.id,
                    name = builtIn.name,
                    baseUrl = builtIn.sourceUrl,
                    rawConfiguration = builtIn.rawJson,
                    enabled = false
                )
            )
            Log.i("MangaAcceptance", "LIVE_NOVEL_BUILTIN_DIAGNOSTIC verification=" +
                report.verification.name + " stage=" + report.stage + " message=" + report.safeMessage)
            assertEquals(
                "内置 ESJ Zone 完整验收失败：" + report.stage + " / " + report.safeMessage,
                SourceVerification.CONTENT_PASSED,
                report.verification
            )
            assertEquals("CONTENT", report.stage)
            dao.updateVerificationState(builtIn.id, report.verification.name)
            assertEquals(1, dao.setEnabled(builtIn.id, true))
            Log.i("MangaAcceptance", "LIVE_NOVEL_BUILTIN_PASS id=" + builtIn.id +
                " stage=" + report.stage + " " + report.safeMessage)

            val rows = dao.getAll()
            assertEquals(6, rows.size)
            val remoteRows = rows.filter { it.id != builtIn.id }
            assertEquals(5, remoteRows.size)
            assertTrue(remoteRows.all { !it.enabled && it.verificationState == "IMPORTED_UNVERIFIED" })
            assertTrue(rows.single { it.id == builtIn.id }.enabled)
            Unit
        } finally { db.close() }
    }
}
