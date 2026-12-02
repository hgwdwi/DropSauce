package org.koitharu.kotatsu.comic.source.adapter.mihon

import org.koitharu.kotatsu.core.parser.MangaRepository
import org.koitharu.kotatsu.mihon.MihonExtensionManager
import org.koitharu.kotatsu.comic.source.ComicSourceAdapter
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Builds comic adapters only from extensions that the existing Mihon loader has successfully
 * installed and activated. Novel extensions are intentionally excluded.
 */
@Singleton
internal class MihonComicSourceAdapterFactory @Inject constructor(
    private val extensionManager: MihonExtensionManager,
    private val repositories: MangaRepository.Factory,
) {

    suspend fun create(sourceId: Long): MihonComicSourceAdapter? {
        extensionManager.ensureReady()
        val source = extensionManager.getMihonMangaSourceById(sourceId) ?: return null
        if (source.isNovel) return null
        return MihonComicSourceAdapter(
            source = source,
            repository = repositories.create(source),
        )
    }

    suspend fun createAll(): List<ComicSourceAdapter> {
        extensionManager.ensureReady()
        return extensionManager.getMihonMangaSources()
            .asSequence()
            .filterNot { it.isNovel }
            .map { source ->
                MihonComicSourceAdapter(
                    source = source,
                    repository = repositories.create(source),
                )
            }
            .toList()
    }
}
