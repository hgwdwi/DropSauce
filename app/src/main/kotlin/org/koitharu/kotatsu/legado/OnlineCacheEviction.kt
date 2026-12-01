package org.koitharu.kotatsu.legado

/** Pure eviction planning over a fresh disk snapshot. No persistent index or deletion here. */
internal object OnlineCacheEviction {
    data class Entry(val name: String, val bytes: Long, val modified: Long)

    fun fits(bytes: Long, count: Int, incoming: Long, byteBudget: Long, fileBudget: Int): Boolean =
        incoming in 1..byteBudget && bytes <= byteBudget - incoming && count < fileBudget

    fun victims(entries: List<Entry>, incoming: Long, byteBudget: Long, fileBudget: Int,
                ownDirectory: String): List<Entry> {
        require(incoming in 1..byteBudget && fileBudget > 0)
        var bytes = entries.sumOf { it.bytes }
        var count = entries.size
        if (fits(bytes, count, incoming, byteBudget, fileBudget)) return emptyList()
        val result = ArrayList<Entry>()
        val ordered = entries.sortedWith(compareBy<Entry> { it.name == ownDirectory }
            .thenBy { it.modified }.thenBy { it.name })
        for (entry in ordered) {
            if (fits(bytes, count, incoming, byteBudget, fileBudget)) break
            result.add(entry)
            bytes -= entry.bytes
            count--
        }
        return result
    }
}
