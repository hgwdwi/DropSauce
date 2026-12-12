package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.source.GoDaNativeMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.GoDaNativeSourcePreset
import io.github.hgwdwi.tsubakireader.next.source.MangaAcceptance
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GoDaNativeLiveTest {

    @Test
    fun brainHoleStudentCouncilChapter179UsesRealGoDaApi(): Unit = runBlocking {
        assumeTrue(
            "Live network explicitly enabled",
            InstrumentationRegistry.getArguments().getString("liveNetwork") == "true"
        )
        val record = GoDaNativeSourcePreset.record()
        val source = SourceDescriptor(
            id = record.id,
            name = record.name,
            baseUrl = record.sourceUrl,
            rawConfiguration = record.rawJson,
            enabled = false
        )
        val report = MangaAcceptance().run(
            engine = GoDaNativeMangaSourceEngine(),
            source = source,
            revision = record.sourcePackHash,
            keyword = "脑洞学生会",
            title = "脑洞学生会",
            chapterTitle = "第179话"
        )
        assertTrue(
            "GoDa native live acceptance failed at " + report.failedStage +
                " code=" + report.failureCode + " searches=" + report.searchCount +
                " chapters=" + report.chapterCount + " pages=" + report.pageCount,
            report.passed
        )
        Log.i(
            "MangaAcceptance",
            "LIVE_GODA_NATIVE_PASS title=脑洞学生会 chapter=第179话 " +
                "searches=" + report.searchCount + " chapters=" + report.chapterCount +
                " pages=" + report.pages.size +
                " imageSha256=" + report.pages.joinToString(",") { it.sha256 }
        )
    }
}
