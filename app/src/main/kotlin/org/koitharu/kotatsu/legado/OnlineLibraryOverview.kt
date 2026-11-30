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
        val recent = items.asSequence().filter { it.available && it.hasPosition }
            .sortedWith(compareByDescending<Item> { it.updatedAt ?: 0L }
                .thenByDescending { it.entry.addedAt }
                .thenBy { it.entry.sourceUrl }
                .thenBy { it.entry.bookUrl })
            .firstOrNull()?.entry
        return Summary(items.size, items.count { !it.available }, recent)
    }
}
