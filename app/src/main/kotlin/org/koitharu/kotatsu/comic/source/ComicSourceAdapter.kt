package org.koitharu.kotatsu.comic.source

import org.koitharu.kotatsu.parsers.model.Manga

/**
 * Stable metadata exposed by a comic source adapter. This contract is independent of Legado
 * novel rules, Mihon implementation details, and the shared reader UI.
 */
internal data class ComicSourceDescriptor(
    val id: String,
    val name: String,
    val kind: ComicSourceKind,
    val enabled: Boolean,
    val trust: ComicSourceTrust,
    val capabilities: Set<ComicSourceCapability>,
    val language: String? = null,
    val homepage: String? = null,
    val licenseId: String? = null,
) {
    init {
        require(SOURCE_ID.matches(id)) { "Invalid comic source ID" }
        require(name.isNotBlank() && name.length <= 120) { "Invalid comic source name" }
        require(capabilities.isNotEmpty()) { "A comic source must declare its capabilities" }
    }

    private companion object {
        val SOURCE_ID = Regex("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")
    }
}

internal enum class ComicSourceKind {
    MIHON_EXTENSION,
    KOTATSU_PARSER,
    LEGADO_RULE,
    CUSTOM_CSS,
    CUSTOM_JSON,
}

internal enum class ComicSourceTrust {
    OFFICIAL,
    COMMUNITY,
    USER_CONFIGURED,
    UNVERIFIED,
}

internal enum class ComicSourceCapability {
    SEARCH,
    CHAPTERS,
    PAGES,
    PAGINATION,
    FILTERS,
    AUTHENTICATION,
}

internal data class ComicWork(
    val sourceId: String,
    val title: String,
    val url: String,
)

internal data class ComicChapter(
    val sourceId: String,
    val workUrl: String,
    val title: String,
    val url: String,
    val ordinal: Int,
)

internal data class ComicPage(
    val sourceId: String,
    val chapterUrl: String,
    val url: String,
    val index: Int,
)

/**
 * Adapter contract implemented by Mihon extensions, native parsers, and user-configured
 * comic rules. Implementations own their request, authentication, parsing, and safety policies.
 */
internal interface ComicSourceAdapter {
    val descriptor: ComicSourceDescriptor

    suspend fun search(query: String): List<ComicWork>

    /**
     * Returns one search page. Legacy adapters remain first-page compatible and deliberately
     * advertise no continuation until they implement a real source-specific paging strategy.
     */
    suspend fun searchPage(query: String, continuationToken: String?): ComicAdapterSearchPage {
        require(continuationToken == null) { "This comic source does not support pagination" }
        val works = search(query)
        return ComicAdapterSearchPage(
            works = works,
            nextToken = null,
            totalCount = works.size,
        )
    }

    /** Returns the native catalogue entity when this adapter is backed by an installed source. */
    fun nativeManga(work: ComicWork): Manga? = null

    suspend fun chapters(work: ComicWork): List<ComicChapter>

    suspend fun pages(chapter: ComicChapter): List<ComicPage>
}
