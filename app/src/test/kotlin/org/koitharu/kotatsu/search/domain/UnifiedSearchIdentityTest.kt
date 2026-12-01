package org.koitharu.kotatsu.search.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class UnifiedSearchIdentityTest {
    @Test
    fun engineNamespacesDoNotCollide() {
        assertNotEquals(SearchSourceIdentity.lnreader("42"), SearchSourceIdentity.legado("42"))
    }

    @Test
    fun mihonPackageAndSourceIdBothMatter() {
        assertNotEquals(SearchSourceIdentity.mihon("a", 42), SearchSourceIdentity.mihon("b", 42))
        assertNotEquals(SearchSourceIdentity.mihon("a", 42), SearchSourceIdentity.mihon("a", 43))
        assertEquals(SearchSourceIdentity.mihon("a", 42), SearchSourceIdentity.mihon("a", 42))
    }

    @Test
    fun configuredLegadoUrlsRemainDistinct() {
        assertNotEquals(SearchSourceIdentity.legado("https://example.org/a"), SearchSourceIdentity.legado("https://example.org/a/"))
    }

    @Test
    fun nativeWorkIdsAreScopedToSources() {
        assertNotEquals(
            SearchWorkIdentity(SearchSourceIdentity.lnreader("a"), "book"),
            SearchWorkIdentity(SearchSourceIdentity.lnreader("b"), "book"),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun blankNativeIdIsRejected() {
        SearchWorkIdentity(SearchSourceIdentity.lnreader("a"), " ")
    }
}
