package io.github.hgwdwi.tsubakireader.next.data

import org.junit.Assert.*
import org.junit.Test

class MihonSourceReconciliationTest {
    private fun row(id: String = "mihon:demo:1:9", hash: String = "apk-a",
                    enabled: Boolean = false, state: String = "IMPORTED_UNVERIFIED",
                    classification: String = "MANGA_MIHO_APK", time: Long = 10L) =
        SourceRecordEntity(id, id, "Demo", "https://example.org", 1, false,
            enabled, classification, "MIHON_EXTENSION_API", state, "{}", hash, 0, time,
            if (state == "MANGA_ACCEPTANCE_PASSED") "fixture-evidence" else "")

    @Test fun sameVersionAndBytesKeepVerifiedStateAcrossRestart() {
        val old = row(enabled = true, state = "MANGA_ACCEPTANCE_PASSED")
        val plan = MihonSourceReconciliation.plan(listOf(old), listOf(row(time = 20L)))
        assertTrue(plan.inserts.isEmpty())
        assertTrue(plan.updates.isEmpty())
    }

    @Test fun upgradeKeepsHistoryAndNewVersionRequiresVerification() {
        val old = row(enabled = true, state = "MANGA_ACCEPTANCE_PASSED")
        val new = row(id = "mihon:demo:2:9", hash = "apk-b")
        val plan = MihonSourceReconciliation.plan(listOf(old), listOf(new))
        assertEquals(new.id, plan.inserts.single().id)
        assertFalse(plan.inserts.single().enabled)
        assertEquals("IMPORTED_UNVERIFIED", plan.inserts.single().verificationState)
        assertEquals(old.id, plan.updates.single().id)
        assertFalse(plan.updates.single().enabled)
        assertEquals("EXTENSION_UNAVAILABLE", plan.updates.single().verificationState)
    }

    @Test fun sameVersionChangedBytesRevokeVerification() {
        val old = row(enabled = true, state = "MANGA_ACCEPTANCE_PASSED")
        val plan = MihonSourceReconciliation.plan(listOf(old), listOf(row(hash = "apk-b", time = 20L)))
        assertEquals("apk-b", plan.updates.single().sourcePackHash)
        assertEquals(10L, plan.updates.single().importedAtEpochMs)
        assertFalse(plan.updates.single().enabled)
        assertEquals("IMPORTED_UNVERIFIED", plan.updates.single().verificationState)
    }

    @Test fun missingSourcesRetainedAndReturningSourcesRequireRevalidation() {
        val old = row(enabled = true, state = "MANGA_ACCEPTANCE_PASSED")
        val native = row(id = "native", classification = "MANGA_NATIVE_JSON", enabled = true,
            state = "MANGA_ACCEPTANCE_PASSED")
        val missing = MihonSourceReconciliation.plan(listOf(old, native), emptyList())
        assertEquals(old.id, missing.updates.single().id)
        assertEquals("EXTENSION_UNAVAILABLE", missing.updates.single().verificationState)
        val restored = MihonSourceReconciliation.plan(missing.updates + native, listOf(row()))
        assertFalse(restored.updates.single().enabled)
        assertEquals("IMPORTED_UNVERIFIED", restored.updates.single().verificationState)
    }
}
