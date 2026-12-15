package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.reader.MangaOfflineChapterStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs only after the acceptance script force-stops the target application package. */
@RunWith(AndroidJUnit4::class)
class MangaProcessDeathRestoreVerificationTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun forceStoppedProcessRebuildsTheExactOfflineReaderSessionFromRoom() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = ReaderDatabase.get(context)
        val readerStore = MangaReaderStore(context)
        val offlineStore = MangaOfflineChapterStore(context)
        val processDeathPhase = InstrumentationRegistry.getArguments()
            .getString("mangaProcessDeathVerifyPhase") ?: "post-force-stop"
        require(processDeathPhase == "pre-force-stop" || processDeathPhase == "post-force-stop")
        var resumeRecord: io.github.hgwdwi.tsubakireader.next.data.MangaReaderResumeEntity? = null

        try {
            composeRule.waitUntil(45_000) {
                composeRule.onAllNodesWithContentDescription("第 2 页")
                    .fetchSemanticsNodes().isNotEmpty() &&
                    composeRule.onAllNodesWithText("2 / 3")
                        .fetchSemanticsNodes().isNotEmpty()
            }

            resumeRecord = runBlocking { database.mangaReaderResumeDao().get() }
            val record = requireNotNull(resumeRecord) { "The durable manga resume record is missing" }
            assertTrue("The process-death resume intent must remain active", record.active)
            assertEquals("The exact saved page index must be restored", 1, record.page)
            assertEquals("The reading direction must be restored", "LTR", record.readingMode)
            assertEquals(MangaReadingMode.LTR, readerStore.mode())

            val retained = ViewModelProvider(composeRule.activity)[MangaReaderRetainedState::class.java]
            val session = requireNotNull(retained.mangaReaderSession.value) {
                "MainActivity displayed a page without rebuilding its MangaReaderSession"
            }
            assertEquals("offline://local", session.source.baseUrl)
            assertEquals(record.sourceId, session.source.id)
            assertEquals(record.bookKey, session.bookKey)
            assertEquals(record.chapterUrl, session.chapter.url)
            assertEquals(3, session.pages.size)

            if (processDeathPhase == "pre-force-stop") {
                Log.i(
                    "MangaAcceptance",
                    "MANGA_PROCESS_RESUME_RESTORE_PASS source=${record.sourceId} " +
                        "chapter=${record.chapterUrl} page=2 mode=LTR offline=YES"
                )
                return
            }

            Log.i(
                "MangaAcceptance",
                "MANGA_OS_FORCE_STOP_RESTORE_PASS source=${record.sourceId} " +
                    "chapter=${record.chapterUrl} page=2 mode=LTR offline=YES"
            )

            composeRule.onNodeWithText("返回").performClick()
            composeRule.waitUntil(15_000) {
                runBlocking { database.mangaReaderResumeDao().get()?.active == false }
            }
        } finally {
            if (processDeathPhase == "pre-force-stop") {
                Log.i("MangaAcceptance", "MANGA_FORCE_STOP_FIXTURE_PRESERVED_AFTER_PRECHECK=YES")
            } else {
                val record = resumeRecord ?: runBlocking { database.mangaReaderResumeDao().get() }
                if (record != null) {
                    val key = offlineStore.chapterKey(
                        record.sourceId, record.sourceRevision, record.bookKey, record.chapterUrl
                    )
                    runBlocking {
                        database.libraryDao().getAllOnce()
                            .filter { it.sourceId == record.sourceId }
                            .forEach { database.libraryDao().delete(it.id) }
                        offlineStore.delete(key)
                        database.sourceDao().deleteById(record.sourceId)
                        database.mangaReaderResumeDao().delete()
                        readerStore.saveMode(MangaReadingMode.VERTICAL)
                        readerStore.clearCache()
                    }
                }
            }
        }
    }
}
