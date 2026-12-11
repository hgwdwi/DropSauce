package org.koitharu.kotatsu.comic.source.adapter.mihon

import org.koitharu.kotatsu.comic.source.ComicSourceAdapter
import org.koitharu.kotatsu.core.parser.MangaRepository
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.explore.data.MangaSourcesRepository
import org.koitharu.kotatsu.mihon.MihonExtensionManager
import org.koitharu.kotatsu.mihon.model.MihonMangaSource
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds comic adapters only from extensions that the existing Mihon loader has successfully
 * installed and activated. Novel extensions are intentionally excluded, and the user's extension
 * content filter is applied before a source becomes discoverable.
 */
@Singleton
internal class MihonComicSourceAdapterFactory @Inject constructor(
    private val extensionManager: MihonExtensionManager,
    private val repositories: MangaRepository.Factory,
    private val settings: AppSettings,
    private val sourcesRepository: MangaSourcesRepository,
) {

    suspend fun create(sourceId: Long): MihonComicSourceAdapter? {
        extensionManager.ensureReady()
        val source = extensionManager.getMihonMangaSourceById(sourceId) ?: return null
        if (source.isNovel || source.contentWarning > settings.contentFilter) return null
        return MihonComicSourceAdapter(
            source = source,
            repository = repositories.create(source),
        )
    }

    suspend fun createAll(): List<ComicSourceAdapter> {
        extensionManager.ensureReady()
        return sourcesRepository.getEnabledSources()
            .asSequence()
            .filterIsInstance<MihonMangaSource>()
            .filterNot { it.isNovel || it.contentWarning > settings.contentFilter }
            .map { source ->
                MihonComicSourceAdapter(
                    source = source,
                    repository = repositories.create(source),
                )
            }
            .toList()
    }
}
