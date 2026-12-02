package org.koitharu.kotatsu.legado

/** All calls are made on the Compose main thread. Eviction drops references, never recycles displayed bitmaps. */
internal class MangaReaderCache<T>(private val maxBytes: Long, private val maxEntries: Int, private val weigh: (T) -> Long) {
    private data class Entry<T>(val value: T, val bytes: Long)
    private val entries = LinkedHashMap<Int, Entry<T>>(4, 0.75f, true)
    var bytes: Long = 0
        private set
    val size: Int get() = entries.size

    init { require(maxBytes > 0 && maxEntries > 0) }

    fun get(index: Int): T? = entries[index]?.value

    fun put(index: Int, value: T) {
        require(index >= 0)
        val weight = weigh(value)
        require(weight > 0)
        entries.remove(index)?.let { bytes -= it.bytes }
        if (weight > maxBytes) return
        while (entries.isNotEmpty() && (bytes > maxBytes - weight || entries.size >= maxEntries)) {
            val first = entries.entries.iterator()
            bytes -= first.next().value.bytes
            first.remove()
        }
        entries[index] = Entry(value, weight)
        bytes += weight
    }

    /** Drop least-recently-used references until the requested memory budget is met. */
    fun trimToBytes(targetBytes: Long) {
        require(targetBytes >= 0)
        while (entries.isNotEmpty() && bytes > targetBytes) {
            val first = entries.entries.iterator()
            bytes -= first.next().value.bytes
            first.remove()
        }
    }

    fun clear() {
        entries.clear()
        bytes = 0
    }
}
