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

    fun summarize(items: List<Item>): Summary {
        val order = compareByDescending<Item> { it.updatedAt ?: 0L }
            .thenByDescending { it.entry.addedAt }
            .thenBy { it.entry.sourceUrl }
            .thenBy { it.entry.bookUrl }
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
