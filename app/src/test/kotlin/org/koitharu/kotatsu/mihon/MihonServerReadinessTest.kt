package org.koitharu.kotatsu.mihon

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MihonServerReadinessTest {
    @Test fun onlyKomgaPackageSlotsAreGuarded() {
        assertTrue(MihonServerReadiness.requiresServer("eu.kanade.tachiyomi.extension.all.komga"))
        assertFalse(MihonServerReadiness.requiresServer("eu.kanade.tachiyomi.extension.zh.goda"))
        assertFalse(MihonServerReadiness.requiresServer("example.komgaother"))
    }

    @Test fun acceptsExplicitHttpAndHttpsServerUrls() {
        listOf("http://localhost:25600", "https://example.org/komga", "http://192.168.0.10:25600").forEach {
            assertTrue(MihonServerReadiness.validServerUrl(it))
        }
    }

    @Test fun rejectsUnconfiguredOrRelativeAddresses() {
        listOf(null, "", "   ", "/api/v1/series", "example.org:25600", "ftp://example.org", "https://").forEach {
            assertFalse(MihonServerReadiness.validServerUrl(it))
        }
    }
}
