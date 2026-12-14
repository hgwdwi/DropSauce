package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.source.DumanwuNativeMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.DumanwuNativeSourcePreset
import io.github.hgwdwi.tsubakireader.next.source.MangaAcceptance
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchRequest
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Live network acceptance for the native 读漫屋 adapter. It uses the app's seeded source record,
 * persists only bounded image evidence, and never enables the source or runs third-party code.
 */
@RunWith(AndroidJUnit4::class)
class DumanwuNativeLiveTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun liveNativeDumanwuSearchesReadsThreeImagesAndPersistsAcceptance(): Unit = runBlocking<Unit> {
        assumeTrue(
            "Live network explicitly enabled",
            InstrumentationRegistry.getArguments().getString("liveNetwork") == "true"
        )
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val preset = DumanwuNativeSourcePreset.record()

        composeRule.waitUntil(30_000) {
            runBlocking { database.sourceDao().getAll().any { it.id == preset.id } }
        }
        val record = database.sourceDao().getAll().single { it.id == preset.id }
        assertEquals("DUMANWU_NATIVE_V1", record.ruleCompatibility)
        assertFalse("Built-in 读漫屋 source must remain disabled", record.enabled)

        val source = SourceDescriptor(
            id = record.id,
            name = record.name,
            baseUrl = record.sourceUrl,
            rawConfiguration = record.rawJson,
            enabled = record.enabled
        )
        val engine = DumanwuNativeMangaSourceEngine()
        // This title is present in the live site's current recommendation/ranking feed.
        val query = "斗罗大陆"
        val hits = engine.searchPage(source, MangaSearchRequest(query)).hits
        assertTrue("读漫屋 live search returned no titles", hits.isNotEmpty())

        var selected: Triple<MangaDetail, MangaChapter, Int>? = null
        val diagnostics = mutableListOf<String>()
        fun safeError(error: Throwable): String =
            error.javaClass.simpleName + ":" + error.message.orEmpty()
                .replace(Regex("""https?://\S+"""), "<url>")
                .take(240)
        fun safeTarget(raw: String): String {
            val value = raw.substringAfter("://", raw)
            val host = value.substringBefore('/')
            val path = value.substringAfter('/', "").substringBefore('?').substringBefore('#')
            return (host + "/" + path).take(180)
        }
        for ((hitIndex, hit) in hits.take(4).withIndex()) {
            val detailResult = runCatching { engine.loadDetail(source, hit.detailUrl) }
            if (detailResult.isFailure) {
                diagnostics += "hit=" + hitIndex + " target=" + safeTarget(hit.detailUrl) +
                    " detail=" + safeError(detailResult.exceptionOrNull()!!)
                continue
            }
            val detail = detailResult.getOrThrow()
            val chapterResult = runCatching { engine.loadChapters(source, detail) }
            if (chapterResult.isFailure) {
                diagnostics += "hit=" + hitIndex + " chapters=" + safeError(chapterResult.exceptionOrNull()!!)
                continue
            }
            val chapters = chapterResult.getOrThrow()
            for ((chapterIndex, chapter) in chapters.take(8).withIndex()) {
                val pageResult = runCatching { engine.loadPages(source, chapter) }
                if (pageResult.isFailure) {
                    diagnostics += "hit=" + hitIndex +
                        " title=" + detail.title.take(40) +
                        " chapter=" + chapterIndex +
                        " chapterTitle=" + chapter.title.take(40) +
                        " target=" + safeTarget(chapter.url) +
                        " pages=" + safeError(pageResult.exceptionOrNull()!!)
                    continue
                }
                val pages = pageResult.getOrThrow()
                diagnostics += "hit=" + hitIndex + " chapter=" + chapterIndex + " pageCount=" + pages.size
                if (pages.size >= 3) {
                    selected = Triple(detail, chapter, pages.size)
                    break
                }
            }
            if (selected != null) break
        }
        val (detail, chapter, pageCount) = selected ?: run {
            Log.w("MangaAcceptance", "LIVE_DUMANWU_DIAGNOSTICS " + diagnostics.joinToString(" | ").take(1800))
            error("读漫屋 live results did not expose a chapter with three image pages")
        }

        val report = MangaAcceptance().run(
            engine = engine,
            source = source,
            revision = record.sourcePackHash,
            keyword = query,
            title = detail.title,
            chapterTitle = chapter.title
        )
        assertTrue(
            "读漫屋 five-stage acceptance failed at " + report.failedStage + "/" + report.failureCode,
            report.passed
        )
        assertEquals(3, report.pages.size)
        assertEquals(3, report.pages.map { it.sha256 }.distinct().size)

        database.recordMangaAcceptance(record, report)
        val saved = database.sourceDao().getAll().single { it.id == record.id }
        assertEquals("MANGA_ACCEPTANCE_PASSED", saved.verificationState)
        assertFalse("A passing acceptance must not auto-enable 读漫屋", saved.enabled)
        val enableGate = database.sourceDao().setEnabled(saved.id, true)
        database.sourceDao().setEnabled(saved.id, false)
        assertEquals("Passed native source should be eligible for explicit enable", 1, enableGate)
        val finalRecord = database.sourceDao().getAll().single { it.id == record.id }
        assertFalse(finalRecord.enabled)

        Log.i(
            "MangaAcceptance",
            "LIVE_DUMANWU_NATIVE_PASS titleLength=" + detail.title.length +
                " chapterLength=" + chapter.title.length +
                " searchHits=" + hits.size +
                " chapterPages=" + pageCount +
                " acceptancePages=" + report.pages.size +
                " uniqueImages=" + report.pages.map { it.sha256 }.distinct().size +
                " verification=" + finalRecord.verificationState +
                " enableGate=PASS third_party_executed=NO"
        )
        Unit
    }
}
