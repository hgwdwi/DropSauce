package org.koitharu.kotatsu.comic.source.adapter.customcss

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicSourceAdapter
import org.koitharu.kotatsu.comic.source.ComicSourceCapability
import org.koitharu.kotatsu.comic.source.ComicSourceDescriptor
import org.koitharu.kotatsu.comic.source.ComicSourceKind
import org.koitharu.kotatsu.comic.source.ComicSourceTrust
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.legado.MangaWorkshopOnline
import org.koitharu.kotatsu.legado.MangaWorkshopRegistry
import org.koitharu.kotatsu.legado.MangaWorkshopSource

/**
 * Adapter for the existing restricted CSS manga-rule workshop.
 *
 * The adapter is deliberately the only bridge into the legacy Manga Workshop implementation. The generic comic engine
 * does not import Legado classes and can accept Mihon or native-parser adapters independently.
 */
internal class MangaWorkshopCssAdapter(
    private val entry: MangaWorkshopRegistry.Entry,
    private val registry: MangaWorkshopRegistry,
    private val allowed: () -> Boolean,
) : ComicSourceAdapter {

    private val source by lazy(LazyThreadSafetyMode.NONE) { entry.source() }

    override val descriptor = ComicSourceDescriptor(
        id = entry.id,
        name = source.name,
        kind = ComicSourceKind.CUSTOM_CSS,
        enabled = entry.enabled,
        trust = ComicSourceTrust.USER_CONFIGURED,
        homepage = source.base.toString(),
        capabilities = setOf(
            ComicSourceCapability.SEARCH,
            ComicSourceCapability.CHAPTERS,
            ComicSourceCapability.PAGES,
        ),
    )

    override suspend fun search(query: String): List<ComicWork> {
        ensureAvailable()
        val items = MangaWorkshopOnline.search(source, query)
        ensureAvailable()
        return items.map { ComicWork(entry.id, it.title, it.url) }
    }

    override suspend fun chapters(work: ComicWork): List<ComicChapter> {
        require(work.sourceId == entry.id)
        ensureAvailable()
        val items = MangaWorkshopOnline.directory(source, work.url)
        ensureAvailable()
        return items.mapIndexed { index, item ->
            ComicChapter(entry.id, work.url, item.title, item.url, index)
        }
    }

    override suspend fun pages(chapter: ComicChapter): List<ComicPage> {
        require(chapter.sourceId == entry.id)
        ensureAvailable()
        val cdn = MangaWorkshopSource.cdnOrigin(entry.cdn)
        val loaded = MangaWorkshopOnline.chapter(source, chapter.url, cdn)
        ensureAvailable()
        return loaded.pages.mapIndexed { index, url ->
            ComicPage(entry.id, loaded.url, url, index)
        }
    }

    private suspend fun ensureAvailable() {
        check(allowed()) { "Comic search is no longer active" }
        withContext(Dispatchers.IO) {
            registry.requireEnabled(entry)
        }
    }
}
