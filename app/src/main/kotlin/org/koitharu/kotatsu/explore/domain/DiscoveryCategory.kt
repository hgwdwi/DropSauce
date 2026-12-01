package org.koitharu.kotatsu.explore.domain

import org.koitharu.kotatsu.parsers.model.SortOrder

internal enum class DiscoveryCategory(private val orders: List<SortOrder>) {
    POPULAR(listOf(SortOrder.POPULARITY)),
    LATEST(listOf(SortOrder.UPDATED, SortOrder.NEWEST)),
    TOP_RATED(listOf(SortOrder.RATING));

    fun supportedOrder(available: Set<SortOrder>): SortOrder? =
        orders.firstOrNull { it in available }
}
