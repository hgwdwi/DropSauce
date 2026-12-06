package org.koitharu.kotatsu.local.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NativePageCacheKeyTest {
    @Test fun samePageIsStableAcrossConsumers() {
        val key = NativePageCacheKey.create("MIHON_123", 9L, "/data/page")
        assertEquals(key, NativePageCacheKey.create("MIHON_123", 9L, "/data/page"))
        assertTrue(key.matches(Regex("nativepagev2-[0-9a-f]{64}")))
    }

    @Test fun identicalRelativeOrAbsoluteUrlsDoNotCollideAcrossSources() {
        for (url in listOf("/data/page", "https://example.org/image.jpg")) {
            assertNotEquals(NativePageCacheKey.create("MIHON_123", 9L, url),
                NativePageCacheKey.create("MIHON_456", 9L, url))
        }
    }

    @Test fun pageIdAndOriginalAddressAreIndependentIdentityFields() {
        val key = NativePageCacheKey.create("MIHON_123", 9L, "/page")
        assertNotEquals(key, NativePageCacheKey.create("MIHON_123", 10L, "/page"))
        assertNotEquals(key, NativePageCacheKey.create("MIHON_123", 9L, "/other"))
    }

    @Test fun keysDoNotExposeSourceAddressOrQueryAndDoNotReuseLegacyUrlKey() {
        val url = "https://example.org/page?token=fixture-secret"
        val key = NativePageCacheKey.create("MIHON_123", 9L, url)
        assertNotEquals(url, key)
        assertFalse(key.contains("fixture-secret"))
        assertFalse(key.contains("MIHON_123"))
    }
}
