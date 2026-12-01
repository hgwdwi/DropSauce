package org.koitharu.kotatsu.legado

/** Preserve existing stable timestamp ordering, but inspect timestamps only when eviction is needed. */
internal object OnlineProgressEviction {
    fun <V> keys(entries: Map<String, V>, current: String, limit: Int,
                 updatedAt: (V) -> Long): List<String> {
        require(limit > 0)
        val count = entries.size + if (current in entries) 0 else 1
        val remove = (count - limit).coerceAtLeast(0)
        if (remove == 0) return emptyList()
        return entries.asSequence().filter { it.key != current }
            .map { it.key to updatedAt(it.value) }
            .sortedBy { it.second }.take(remove).map { it.first }.toList()
    }
}
