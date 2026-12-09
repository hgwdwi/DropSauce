package io.github.hgwdwi.tsubakireader.next

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the actual file-backed Room path without loading or executing any extension APK. */
@RunWith(AndroidJUnit4::class)
class MihonSourcePersistenceDeviceTest {
    @Test
    fun mihonSourcePersistsAcrossDatabaseReopenAndRemainsDisabled() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = SourceRecordEntity(
            id = "mihon:eu.kanade.tachiyomi.extension.zh.baozimhorg:106040:4242",
            sourceKey = "fixture-goda-source-key",
            name = "GoDa漫画",
            sourceUrl = "https://baozimh.org",
            declaredType = 1,
            originalEnabled = false,
            enabled = false,
            classification = "MANGA_MIHO_APK",
            ruleCompatibility = "MIHON_EXTENSION_API",
            verificationState = "IMPORTED_UNVERIFIED",
            rawJson = """{"engine":"mihon-apk","packageName":"eu.kanade.tachiyomi.extension.zh.baozimhorg"}""",
            sourcePackHash = "fixture-goda-apk-sha256",
            sourceIndex = 0,
            importedAtEpochMs = 1L
        )
        MihonSourcePersistenceAcceptance.verify(context, listOf(source), source.id)
    }
}
