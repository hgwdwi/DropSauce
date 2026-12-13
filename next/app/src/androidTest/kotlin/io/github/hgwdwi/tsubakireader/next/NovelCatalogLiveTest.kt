package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.source.OkHttpRemoteSourcePackTransport
import io.github.hgwdwi.tsubakireader.next.source.BuiltInNovelSourceCatalog
import io.github.hgwdwi.tsubakireader.next.source.LegadoNovelSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.NoveliaNovelSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.NovelReadingOptions
import io.github.hgwdwi.tsubakireader.next.source.NovelTranslationEngine
import io.github.hgwdwi.tsubakireader.next.source.NovelContentMode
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
    @Test fun importsRealUpstreamPacksAndVerifiesOnlyBuiltIns(): Unit = runBlocking {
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
            val builtIns = BuiltInNovelSourceCatalog.records()
            assertEquals(2, builtIns.size)
            val esj = builtIns.single { it.name.startsWith("ESJ Zone") }
            val novelia = builtIns.single { it.name == NoveliaNovelSourceEngine.BUILTIN_NAME }
            assertEquals("BASIC_CSS_GET", esj.ruleCompatibility)
            assertEquals("NOVELIA_API_V1", novelia.ruleCompatibility)
            assertTrue(builtIns.all { it.verificationState == "IMPORTED_UNVERIFIED" && !it.enabled })
            assertEquals(2, dao.insertIfAbsent(builtIns).count { it != -1L })

            val esjReport = LegadoNovelSourceEngine().test(
                SourceDescriptor(
                    id = esj.id,
                    name = esj.name,
                    baseUrl = esj.sourceUrl,
                    rawConfiguration = esj.rawJson,
                    enabled = false
                )
            )
            Log.i("MangaAcceptance", "LIVE_NOVEL_BUILTIN_DIAGNOSTIC verification=" +
                esjReport.verification.name + " stage=" + esjReport.stage + " message=" + esjReport.safeMessage)
            assertEquals(
                "内置 ESJ Zone 完整验收失败：" + esjReport.stage + " / " + esjReport.safeMessage,
                SourceVerification.CONTENT_PASSED,
                esjReport.verification
            )
            assertEquals("CONTENT", esjReport.stage)
            dao.updateVerificationState(esj.id, esjReport.verification.name)
            assertEquals(1, dao.setEnabled(esj.id, true))
            Log.i("MangaAcceptance", "LIVE_NOVEL_BUILTIN_PASS id=" + esj.id +
                " stage=" + esjReport.stage + " " + esjReport.safeMessage)

            val noveliaEngine = NoveliaNovelSourceEngine()
            val noveliaReport = noveliaEngine.test(
                SourceDescriptor(
                    id = novelia.id,
                    name = novelia.name,
                    baseUrl = novelia.sourceUrl,
                    rawConfiguration = novelia.rawJson,
                    enabled = false
                )
            )
            Log.i("MangaAcceptance", "LIVE_NOVELIA_BUILTIN_DIAGNOSTIC verification=" +
                noveliaReport.verification.name + " stage=" + noveliaReport.stage +
                " message=" + noveliaReport.safeMessage)
            assertEquals(
                "内置 Novelia 完整验收失败：" + noveliaReport.stage + " / " + noveliaReport.safeMessage,
                SourceVerification.CONTENT_PASSED,
                noveliaReport.verification
            )
            assertEquals("CONTENT", noveliaReport.stage)

            val liveNoveliaSource = SourceDescriptor(
                id = novelia.id,
                name = novelia.name,
                baseUrl = novelia.sourceUrl,
                rawConfiguration = novelia.rawJson,
                enabled = false
            )
            val homeHits = noveliaEngine.search(
                liveNoveliaSource,
                io.github.hgwdwi.tsubakireader.next.source.NovelSearchRequest(
                    NoveliaNovelSourceEngine.CHECK_KEYWORD
                )
            )
            var sampleChapter: io.github.hgwdwi.tsubakireader.next.source.NovelChapter? = null
            var sampleHasTranslation = false
            for (hit in homeHits.take(3)) {
                val detail = runCatching {
                    noveliaEngine.loadDetail(liveNoveliaSource, hit.detailUrl)
                }.getOrNull() ?: continue
                val toc = runCatching {
                    noveliaEngine.loadChapters(liveNoveliaSource, detail)
                }.getOrNull().orEmpty()
                for (candidate in toc.take(3)) {
                    val candidateContent = runCatching {
                        noveliaEngine.loadContent(
                            liveNoveliaSource,
                            candidate,
                            NovelReadingOptions(NovelTranslationEngine.SAKURA, NovelContentMode.CHINESE)
                        )
                    }.getOrNull() ?: continue
                    if (candidateContent.text.isNotBlank() &&
                        candidateContent.translationEngineLabel != "日文原文"
                    ) {
                        sampleChapter = candidate
                        sampleHasTranslation = true
                        break
                    }
                }
                if (sampleChapter != null) break
            }
            val selectedChapter = requireNotNull(sampleChapter) {
                "Novelia 首页前三部作品的前 3 章没有找到可用中文译文"
            }
            assertTrue("Novelia live sample should include at least one translated chapter", sampleHasTranslation)

            NovelTranslationEngine.entries.forEach { selectedEngine ->
                val selectedContent = noveliaEngine.loadContent(
                    liveNoveliaSource,
                    selectedChapter,
                    NovelReadingOptions(selectedEngine, NovelContentMode.CHINESE)
                )
                assertTrue(selectedContent.text.isNotBlank())
                Log.i("MangaAcceptance", "LIVE_NOVELIA_TRANSLATION_PASS selected=" +
                    selectedEngine.name + " actual=" + selectedContent.translationEngineLabel)
            }
            val originalContent = noveliaEngine.loadContent(
                liveNoveliaSource,
                selectedChapter,
                NovelReadingOptions(NovelTranslationEngine.SAKURA, NovelContentMode.JAPANESE)
            )
            val translatedContent = noveliaEngine.loadContent(
                liveNoveliaSource,
                selectedChapter,
                NovelReadingOptions(NovelTranslationEngine.SAKURA, NovelContentMode.CHINESE)
            )
            val bilingualContent = noveliaEngine.loadContent(
                liveNoveliaSource,
                selectedChapter,
                NovelReadingOptions(NovelTranslationEngine.SAKURA, NovelContentMode.BILINGUAL)
            )
            assertEquals("日文原文", originalContent.translationEngineLabel)
            assertNotEquals("日文原文", translatedContent.translationEngineLabel)
            assertTrue(bilingualContent.text.contains(originalContent.text.take(12)))
            assertTrue(bilingualContent.text.contains(translatedContent.text.take(12)))
            assertEquals("中日对照", bilingualContent.contentModeLabel)
            Log.i("MangaAcceptance", "LIVE_NOVELIA_BILINGUAL_PASS actual=" +
                bilingualContent.translationEngineLabel)

            dao.updateVerificationState(novelia.id, noveliaReport.verification.name)
            assertEquals(1, dao.setEnabled(novelia.id, true))
            Log.i("MangaAcceptance", "LIVE_NOVELIA_BUILTIN_PASS id=" + novelia.id +
                " stage=" + noveliaReport.stage + " " + noveliaReport.safeMessage)

            val rows = dao.getAll()
            assertEquals(7, rows.size)
            val builtInIds = builtIns.map { it.id }.toSet()
            val remoteRows = rows.filter { it.id !in builtInIds }
            assertEquals(5, remoteRows.size)
            assertTrue(remoteRows.all { !it.enabled && it.verificationState == "IMPORTED_UNVERIFIED" })
            assertTrue(rows.single { it.id == esj.id }.enabled)
            assertTrue(rows.single { it.id == novelia.id }.enabled)
            Unit
        } finally { db.close() }
    }
}
