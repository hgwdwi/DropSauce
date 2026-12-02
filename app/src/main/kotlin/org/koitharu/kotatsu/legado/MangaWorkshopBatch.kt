package org.koitharu.kotatsu.legado

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.comic.source.adapter.customcss.MangaWorkshopCssAdapter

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
        val adapters = entries.map { entry ->
            MangaWorkshopCssAdapter(
                sourceId = entry.id,
                raw = entry.raw,
                cdnRaw = entry.cdn,
                enabled = entry.enabled,
                ensureSourceEnabled = {
                    withContext(Dispatchers.IO) { registry.requireEnabled(entry) }
                },
                allowed = allowed,
            )
        }
        val results = ComicSourceEngine(
            adapters = adapters,
            maxSources = MAX_SOURCES,
            maxResultsPerSource = MAX_PER_SOURCE,
        ).search(query, entries.map { it.id })

        return results.mapIndexed { index, result ->
            val entry = entries[index]
            Section(
                entry = entry,
                hits = result.works.map { work ->
                    Hit(entry, MangaWorkshopSource.Item(work.title, work.url))
                },
                failed = result.failure != null,
                total = result.totalCount,
            )
        }
    }
}
