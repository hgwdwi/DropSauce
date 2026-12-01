package org.koitharu.kotatsu.explore.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.koitharu.kotatsu.parsers.model.SortOrder

class DiscoveryCategoryTest {
    @Test fun unsupportedCategoryDoesNotSubstituteUnrelatedOrder() {
        assertNull(DiscoveryCategory.POPULAR.supportedOrder(setOf(SortOrder.UPDATED)))
        assertNull(DiscoveryCategory.TOP_RATED.supportedOrder(emptySet()))
    }

    @Test fun latestPrefersUpdatedAndAcceptsNewest() {
        assertEquals(SortOrder.UPDATED, DiscoveryCategory.LATEST.supportedOrder(setOf(SortOrder.NEWEST, SortOrder.UPDATED)))
        assertEquals(SortOrder.NEWEST, DiscoveryCategory.LATEST.supportedOrder(setOf(SortOrder.NEWEST)))
    }

    @Test fun supportedCategoryRetainsItsExactOrder() {
        assertEquals(SortOrder.POPULARITY, DiscoveryCategory.POPULAR.supportedOrder(setOf(SortOrder.POPULARITY, SortOrder.RATING)))
        assertEquals(SortOrder.RATING, DiscoveryCategory.TOP_RATED.supportedOrder(setOf(SortOrder.RATING)))
    }
}
