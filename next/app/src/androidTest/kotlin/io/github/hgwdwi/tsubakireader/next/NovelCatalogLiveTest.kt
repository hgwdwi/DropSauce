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
    @Test fun probesCurrentLkPublicBookWithoutEnablingSource(): Unit = runBlocking {
        assumeTrue("Live network explicitly enabled",
            InstrumentationRegistry.getArguments().getString("liveNetwork") == "true")
        val base = "https://www.lightnovel.fun"
        val source = SourceDescriptor("lk-public-probe", "LK public probe", base,
            """{"bookSourceUrl":"$base","ruleToc":{"chapterList":"a"}}""", false)
        val engine = LegadoNovelSourceEngine()
        val attempt = runCatching {
            val detail = engine.loadDetail(source, "$base/book/33301")
            val chapters = engine.loadChapters(source, detail)
            require(chapters.size == 2) { "Expected two public chapters in diagnostic fixture" }
            val content = chapters.map { engine.loadContent(source, it) }
            require(content.all {
                !it.isTruncated && io.github.hgwdwi.tsubakireader.next.source.NovelContentAcceptance.rejectionReason(it.text) == null
            }) { "Incomplete or insufficient public prose" }
            val fingerprints = content.map {
                io.github.hgwdwi.tsubakireader.next.source.NovelContentAcceptance.fingerprint(it.text)
            }
            require(fingerprints.distinct().size == 2) { "Duplicate chapter text" }
            content.sumOf { it.text.length }
        }
        val error = attempt.exceptionOrNull()
        if (error is kotlinx.coroutines.CancellationException) throw error
        if (attempt.isSuccess) {
            Log.i("MangaAcceptance", "LIVE_LK_PUBLIC_BOOK_PASS chapters=2 chars=" + attempt.getOrThrow() +
                " enabled=false search_verified=NO")
        } else {
            Log.w("MangaAcceptance", "LIVE_LK_PUBLIC_BOOK_NOT_PASSED reason=" +
                (error?.javaClass?.simpleName ?: "unknown") + " message=" + (error?.message ?: "").take(180) +
                " enabled=false search_verified=NO")
        }
        // Independently measure the current search pages and expanded catalogue.
        // Do not hide a failing stage behind a successful two-chapter fixture.
        val search = runCatching {
            val first = engine.search(source, io.github.hgwdwi.tsubakireader.next.source.NovelSearchRequest("女神", 1))
            val second = engine.search(source, io.github.hgwdwi.tsubakireader.next.source.NovelSearchRequest("女神", 2))
            val firstIds = first.map { it.detailUrl }.toSet()
            val secondIds = second.map { it.detailUrl }.toSet()
            require(firstIds.size >= 2 && secondIds.size >= 2 && firstIds != secondIds) { "Search pagination unverified" }
            firstIds.size to secondIds.size
        }
        search.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        if (search.isSuccess) {
            val counts = search.getOrThrow()
            Log.i("MangaAcceptance", "LIVE_LK_SEARCH_PASS page1=" + counts.first + " page2=" + counts.second + " enabled=false")
        } else {
            Log.w("MangaAcceptance", "LIVE_LK_SEARCH_NOT_PASSED reason=" + search.exceptionOrNull()?.javaClass?.simpleName + " enabled=false")
        }
        val expanded = runCatching {
            val detail = engine.loadDetail(source, "$base/book/1043")
            val chapters = engine.loadChapters(source, detail)
            require(chapters.size == 36 && chapters.map { it.url }.distinct().size == 36) { "Expanded catalogue incomplete or changed" }
            require(chapters.map { it.order } == chapters.indices.toList()) { "Chapter ordering invalid" }
            val locked = chapters.count { it.locked }
            require(locked in 1 until chapters.size) { "Expected mixed public and restricted chapters" }
            locked
        }
        expanded.exceptionOrNull()?.let { if (it is kotlinx.coroutines.CancellationException) throw it }
        if (expanded.isSuccess) {
            Log.i("MangaAcceptance", "LIVE_LK_EXPANDED_TOC_PASS chapters=36 locked=" + expanded.getOrThrow() + " enabled=false")
        } else {
            Log.w("MangaAcceptance", "LIVE_LK_EXPANDED_TOC_NOT_PASSED reason=" + expanded.exceptionOrNull()?.javaClass?.simpleName +
                " message=" + (expanded.exceptionOrNull()?.message ?: "").take(180) + " enabled=false")
        }
        // Keep all three independent live probes visible, but never let diagnostic
        // logging turn a failed LK implementation into a green instrumentation test.
        assertTrue(
            "LK public detail/content failed: " + (attempt.exceptionOrNull()?.message ?: "unknown"),
            attempt.isSuccess
        )
        assertTrue(
            "LK search pagination failed: " + (search.exceptionOrNull()?.message ?: "unknown"),
            search.isSuccess
        )
        assertTrue(
            "LK expanded 36-chapter TOC failed: " + (expanded.exceptionOrNull()?.message ?: "unknown"),
            expanded.isSuccess
        )
        assertFalse("LK diagnostic source must remain disabled", source.enabled)
        Unit
    }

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
                val imported = dao.getAll().single { it.name == first.name }
                val raw = kotlinx.serialization.json.Json.parseToJsonElement(imported.rawJson)
                    as kotlinx.serialization.json.JsonObject
                Log.i("MangaAcceptance", "LIVE_NOVEL_RULE_AUDIT id=" + preset.id + " " +
                    io.github.hgwdwi.tsubakireader.next.source.LegadoRuleDependencyAudit.summary(raw))
                assertFalse(imported.enabled)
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
            assertFalse("Built-in ESJ source must start disabled", builtIn.enabled)
            // A remote read timeout is an external availability block, not proof that the
            // adapter works. Preserve IMPORTED_UNVERIFIED and keep the source disabled.
            val externalNetworkTimeout = report.verification == SourceVerification.FAILED &&
                report.stage in setOf("BASE_URL", "SEARCH", "DETAIL", "TOC", "CONTENT") &&
                (report.safeMessage.contains("timeout", ignoreCase = true) ||
                    report.safeMessage.contains("timed out", ignoreCase = true) ||
                    report.safeMessage.contains("SocketTimeoutException", ignoreCase = true))
            if (externalNetworkTimeout) {
                val blocked = dao.getAll().single { it.id == builtIn.id }
                assertFalse("External timeout must never enable ESJ Zone", blocked.enabled)
                assertEquals("IMPORTED_UNVERIFIED", blocked.verificationState)
                Log.w("MangaAcceptance",
                    "LIVE_NOVEL_BUILTIN_EXTERNAL_BLOCKED stage=" + report.stage +
                        " reason=timeout enabled=false third_party_executed=NO")
            } else {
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
            }

            val rows = dao.getAll()
            assertEquals(6, rows.size)
            val remoteRows = rows.filter { it.id != builtIn.id }
            assertEquals(5, remoteRows.size)
            assertTrue(remoteRows.all { !it.enabled && it.verificationState == "IMPORTED_UNVERIFIED" })
            val builtInRow = rows.single { it.id == builtIn.id }
            if (externalNetworkTimeout) {
                assertFalse(builtInRow.enabled)
                assertEquals("IMPORTED_UNVERIFIED", builtInRow.verificationState)
            } else {
                assertTrue(builtInRow.enabled)
                assertEquals("CONTENT_PASSED", builtInRow.verificationState)
            }
            Unit
        } finally { db.close() }
    }
}
