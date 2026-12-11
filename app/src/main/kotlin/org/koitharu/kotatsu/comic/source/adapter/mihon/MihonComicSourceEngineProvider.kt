package org.koitharu.kotatsu.comic.source.adapter.mihon

import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Opens an isolated comic-source session backed by the currently enabled Mihon extensions.
 *
 * Keep one returned engine for the lifetime of a search/detail/reader flow: the adapter session
 * owns the native Manga/Chapter/Page references required by Mihon's memo and image APIs.
 */
@Singleton
internal class MihonComicSourceEngineProvider @Inject constructor(
    private val adapterFactory: MihonComicSourceAdapterFactory,
) {
    suspend fun openSession(): ComicSourceEngine =
        ComicSourceEngine(adapterFactory.createAll())
}
