package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelCacheReadPolicyTest {
    @Test fun weakNetworkPrefersValidPlainCacheWithoutChangingNormalUpgradePolicy() {
        assertEquals("Cached chapter", OnlineNovelCacheReadPolicy.preferredPlain("Cached chapter", false, true))
        assertNull(OnlineNovelCacheReadPolicy.preferredPlain("Cached chapter", false, false))
    }

    @Test fun explicitOfflineModeUsesPlainCacheAndRejectsMissingOrInvalidText() {
        assertEquals("Cached", OnlineNovelCacheReadPolicy.preferredPlain("Cached", true, false))
        for (text in listOf(null, "", "  ", "x".repeat(2_000_001))) {
            assertNull(OnlineNovelCacheReadPolicy.preferredPlain(text, true, true))
            assertNull(OnlineNovelCacheReadPolicy.preferredPlain(text, false, true))
        }
    }

    @Test fun weakNetworkDisablesSpeculationWithoutOverwritingUserPreference() {
        assertTrue(OnlineNovelCacheReadPolicy.allowPrefetch(true, false, false))
        assertFalse(OnlineNovelCacheReadPolicy.allowPrefetch(true, false, true))
        assertFalse(OnlineNovelCacheReadPolicy.allowPrefetch(true, true, false))
        assertFalse(OnlineNovelCacheReadPolicy.allowPrefetch(false, false, false))
    }
}
