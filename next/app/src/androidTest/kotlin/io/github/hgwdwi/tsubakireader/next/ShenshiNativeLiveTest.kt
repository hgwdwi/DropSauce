package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.source.MangaAcceptance
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchRequest
import io.github.hgwdwi.tsubakireader.next.source.ShenshiNativeMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.ShenshiNativeSourcePreset
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import io.github.hgwdwi.tsubakireader.next.source.SourceVerification
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Real-network acceptance for the JavaScript-free Shenshi adapter.
 * The built-in source remains disabled; only three bounded image pages are decoded in memory.
 */
@RunWith(AndroidJUnit4::class)
class ShenshiNativeLiveTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun liveNativeShenshiSearchesReadsThreeImagesAndPersistsAcceptance(): Unit = runBlocking<Unit> {
        assumeTrue(
            "Live network explicitly enabled",
            InstrumentationRegistry.getArguments().getString("liveNetwork") == "true"
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val preset = ShenshiNativeSourcePreset.record()

        composeRule.waitUntil(30_000) {
            runBlocking { database.sourceDao().getAll().any { it.id == preset.id } }
        }
        val record = database.sourceDao().getAll().single { it.id == preset.id }
        assertEquals("SHENSHI_NATIVE_V1", record.ruleCompatibility)
        assertFalse("Built-in 绅士漫画 source must remain disabled", record.enabled)

        val source = SourceDescriptor(
            id = record.id,
            name = record.name,
            baseUrl = record.sourceUrl,
            rawConfiguration = record.rawJson,
            enabled = record.enabled
        )
        val engine = ShenshiNativeMangaSourceEngine()
        val connectivity = engine.test(source)
        assertEquals(
            "绅士漫画 homepage connectivity failed: " + connectivity.safeMessage,
            SourceVerification.CONNECTIVITY_PASSED,
            connectivity.verification
        )

        // Use a stable category route rather than depending on a particular title remaining online.
        val query = "■1"
        val hits = engine.searchPage(source, MangaSearchRequest(query)).hits
        assertTrue("绅士漫画 live category search returned no titles", hits.isNotEmpty())

        var selectedTitle: String? = null
        var selectedPageCount = 0
        for (hit in hits.take(6)) {
            val detail = attempt { engine.loadDetail(source, hit.detailUrl) } ?: continue
            val chapters = attempt { engine.loadChapters(source, detail) }.orEmpty()
            for (chapter in chapters.take(1)) {
                val pages = attempt { engine.loadPages(source, chapter) }.orEmpty()
                if (pages.size >= 3) {
                    selectedTitle = hit.title
                    selectedPageCount = pages.size
                    break
                }
            }
            if (selectedTitle != null) break
        }
        val title = selectedTitle ?: error(
            "绅士漫画 live category results did not expose an accessible chapter with three image pages"
        )

        var imageFailureMessage: String? = null
        val report = MangaAcceptance().run(
            engine = engine,
            source = source,
            revision = record.sourcePackHash,
            keyword = query,
            title = title,
            chapterTitle = "单章",
            onFailure = { stage, error ->
                val safeMessage = error.message.orEmpty()
                    .replace(Regex("""https?://\S+"""), "<url>")
                    .take(160)
                if (stage == "IMAGES") imageFailureMessage = error.message
                Log.e(
                    "MangaAcceptance",
                    "LIVE_SHENSHI_FAIL stage=" + stage +
                        " type=" + error.javaClass.simpleName +
                        " detail=" + safeMessage
                )
            }
        )
        val blockedByCloudflare = !report.passed &&
            report.failedStage == "IMAGES" &&
            imageFailureMessage?.contains("HTTP 403") == true &&
            imageFailureMessage?.contains("server=cloudflare") == true
        if (blockedByCloudflare) {
            val unchanged = database.sourceDao().getAll().single { it.id == record.id }
            assertEquals("IMPORTED_UNVERIFIED", unchanged.verificationState)
            assertFalse("Cloudflare-blocked source must remain disabled", unchanged.enabled)
            Log.w(
                "MangaAcceptance",
                "LIVE_SHENSHI_EXTERNAL_BLOCKED status=403 server=cloudflare " +
                    "acceptance=NOT_PASSED enabled=false"
            )
            return@runBlocking
        }
        assertTrue(
            "绅士漫画 five-stage acceptance failed at " +
                report.failedStage + "/" + report.failureCode,
            report.passed
        )
        assertEquals(3, report.pages.size)
        assertEquals(3, report.pages.map { it.sha256 }.distinct().size)

        database.recordMangaAcceptance(record, report)
        val saved = database.sourceDao().getAll().single { it.id == record.id }
        assertEquals("MANGA_ACCEPTANCE_PASSED", saved.verificationState)
        assertFalse("A passing acceptance must not auto-enable 绅士漫画", saved.enabled)

        val enableGate = database.sourceDao().setEnabled(saved.id, true)
        database.sourceDao().setEnabled(saved.id, false)
        assertEquals("Passed native source should be eligible for explicit enable", 1, enableGate)
        val finalRecord = database.sourceDao().getAll().single { it.id == record.id }
        assertFalse(finalRecord.enabled)

        Log.i(
            "MangaAcceptance",
            "LIVE_SHENSHI_NATIVE_PASS titleLength=" + title.length +
                " searchHits=" + hits.size +
                " chapterPages=" + selectedPageCount +
                " acceptancePages=" + report.pages.size +
                " uniqueImages=" + report.pages.map { it.sha256 }.distinct().size +
                " verification=" + finalRecord.verificationState +
                " enableGate=PASS third_party_executed=NO"
        )
        Unit
    }

    private suspend fun <T> attempt(block: suspend () -> T): T? = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }
}
