package org.koitharu.kotatsu.legado

/** Local metadata only. No source requests, cache mutations or credentials. */
internal object OnlineLibraryOverview {
    data class Item(
        val entry: OnlineNovelShelfStore.Entry,
        val available: Boolean,
        val hasPosition: Boolean,
        val updatedAt: Long?,
    )
    data class Summary(val total: Int, val unavailable: Int, val recent: OnlineNovelShelfStore.Entry?)

    private val order = compareByDescending<Item> { it.updatedAt ?: 0L }
        .thenByDescending { it.entry.addedAt }
        .thenBy { it.entry.sourceUrl }
        .thenBy { it.entry.bookUrl }

    const val RECENT_LIMIT = 5

    fun recentEntries(items: List<Item>): List<OnlineNovelShelfStore.Entry> = items.asSequence()
        .filter { it.available && it.hasPosition }
        .sortedWith(order)
        .distinctBy { it.entry.sourceUrl to it.entry.bookUrl }
        .take(RECENT_LIMIT).map { it.entry }.toList()

    fun summarize(items: List<Item>): Summary {
        var recent: Item? = null
        var unavailable = 0
        for (item in items) {
            if (!item.available) {
                unavailable++
                continue
            }
            if (!item.hasPosition) continue
            val previous = recent
            if (previous == null || order.compare(item, previous) < 0) recent = item
        }
        return Summary(items.size, unavailable, recent?.entry)
    }
}
