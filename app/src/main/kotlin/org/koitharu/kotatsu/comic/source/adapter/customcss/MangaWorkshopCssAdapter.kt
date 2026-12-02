package org.koitharu.kotatsu.comic.source.adapter.customcss

import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.ComicSourceAdapter
import org.koitharu.kotatsu.comic.source.ComicSourceCapability
import org.koitharu.kotatsu.comic.source.ComicSourceDescriptor
import org.koitharu.kotatsu.comic.source.ComicSourceKind
import org.koitharu.kotatsu.comic.source.ComicSourceTrust
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.legado.MangaWorkshopOnline
import org.koitharu.kotatsu.legado.MangaWorkshopSource

/**
 * Adapter for the existing restricted CSS manga-rule workshop.
 *
 * Registry persistence and UI policy are injected as callbacks. The generic comic engine therefore
 * does not depend on the Legado package or on the workshop's storage implementation.
 */
internal class MangaWorkshopCssAdapter(
    private val sourceId: String,
    raw: String,
    cdnRaw: String,
    enabled: Boolean,
    private val ensureSourceEnabled: suspend () -> Unit,
    private val allowed: () -> Boolean,
) : ComicSourceAdapter {

    private val source = MangaWorkshopSource.parse(raw)
    private val cdn = MangaWorkshopSource.cdnOrigin(cdnRaw)

    override val descriptor = ComicSourceDescriptor(
        id = sourceId,
        name = source.name,
        kind = ComicSourceKind.CUSTOM_CSS,
        enabled = enabled,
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
        return items.map { ComicWork(sourceId, it.title, it.url) }
    }

    override suspend fun chapters(work: ComicWork): List<ComicChapter> {
        require(work.sourceId == sourceId)
        ensureAvailable()
        val items = MangaWorkshopOnline.directory(source, work.url)
        ensureAvailable()
        return items.mapIndexed { index, item ->
            ComicChapter(sourceId, work.url, item.title, item.url, index)
        }
    }

    override suspend fun pages(chapter: ComicChapter): List<ComicPage> {
        require(chapter.sourceId == sourceId)
        ensureAvailable()
        val loaded = MangaWorkshopOnline.chapter(source, chapter.url, cdn)
        ensureAvailable()
        return loaded.pages.mapIndexed { index, url ->
            ComicPage(sourceId, loaded.url, url, index)
        }
    }

    private suspend fun ensureAvailable() {
        check(allowed()) { "Comic operation is no longer active" }
        ensureSourceEnabled()
    }
}
