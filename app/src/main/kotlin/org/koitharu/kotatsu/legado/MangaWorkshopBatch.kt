package org.koitharu.kotatsu.legado

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object MangaWorkshopBatch {
    const val MAX_SOURCES = 4
    const val MAX_PER_SOURCE = 20

    data class Hit(val entry: MangaWorkshopRegistry.Entry, val item: MangaWorkshopSource.Item)
    data class Section(val entry: MangaWorkshopRegistry.Entry, val hits: List<Hit>, val failed: Boolean, val total: Int)

    fun plan(entries: List<MangaWorkshopRegistry.Entry>, query: String): List<String> {
        require(query.isNotBlank() && query.length <= 256)
        require(entries.size in 1..MAX_SOURCES && entries.all { it.enabled })
        require(entries.map { it.id }.distinct().size == entries.size)
        return entries.map {
            val source = it.source()
            MangaWorkshopOnline.chapterUrl(source, MangaWorkshopSource.searchUrl(source, query)).toString()
        }
    }

    suspend fun search(entries: List<MangaWorkshopRegistry.Entry>, query: String,
        registry: MangaWorkshopRegistry, allowed: () -> Boolean): List<Section> {
        plan(entries, query)
        return entries.map { entry ->
            try {
                check(allowed())
                withContext(Dispatchers.IO) { registry.requireEnabled(entry) }
                val items = MangaWorkshopOnline.search(entry.source(), query)
                check(allowed())
                withContext(Dispatchers.IO) { registry.requireEnabled(entry) }
                Section(entry, items.take(MAX_PER_SOURCE).map { Hit(entry, it) }, false, items.size)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Section(entry, emptyList(), true, 0)
            }
        }
    }
}
