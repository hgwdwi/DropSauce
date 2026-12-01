package org.koitharu.kotatsu.search.domain

import org.koitharu.kotatsu.mihon.model.MihonMangaSource
import org.koitharu.kotatsu.lnreader.model.LnMangaSource
import org.koitharu.kotatsu.parsers.model.MangaSource

/** Search-only identity. Never replace persisted library or reader identifiers with this key. */
internal enum class SearchEngine { MIHON, LNREADER, LEGADO, OTHER }
internal enum class SearchMedia { NOVEL, MANGA, UNKNOWN }

internal data class SearchSourceIdentity(
    val engine: SearchEngine,
    val namespace: String,
    val id: String,
) {
    init {
        require(id.isNotBlank())
    }

    companion object {
        fun mihon(packageName: String, sourceId: Long) =
            SearchSourceIdentity(SearchEngine.MIHON, packageName, sourceId.toString())

        fun lnreader(pluginId: String) =
            SearchSourceIdentity(SearchEngine.LNREADER, "", pluginId)

        // Preserve the exact configured URL: normalization could conflate distinct sources.
        fun legado(sourceUrl: String) =
            SearchSourceIdentity(SearchEngine.LEGADO, "", sourceUrl)

        fun from(source: MangaSource): SearchSourceIdentity = when (source) {
            is MihonMangaSource -> mihon(source.pkgName, source.sourceId)
            is LnMangaSource -> lnreader(source.pluginId)
            else -> SearchSourceIdentity(SearchEngine.OTHER, "", source.name)
        }
    }
}

internal data class SearchWorkIdentity(
    val source: SearchSourceIdentity,
    val nativeId: String,
) {
    init {
        require(nativeId.isNotBlank())
    }
}

/** Metadata is for presentation and matching, not for replacing native navigation payloads. */
internal data class UnifiedSearchHit(
    val identity: SearchWorkIdentity,
    val title: String,
    val author: String?,
    val media: SearchMedia,
    val language: String?,
    val canGroup: Boolean = true,
)
