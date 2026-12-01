package org.koitharu.kotatsu.history.ui

import org.koitharu.kotatsu.history.domain.model.MangaWithHistory
import org.koitharu.kotatsu.legado.OnlineLibraryOverview

/** Read-only recent-history projection. No writes or new database. */
internal sealed interface UnifiedRecentHistory {
    val timestamp: Long
    val stableKey: String
    data class Native(val value: MangaWithHistory) : UnifiedRecentHistory {
        override val timestamp get() = value.history.updatedAt.toEpochMilli()
        override val stableKey get() = "native:${value.manga.id}"
    }
    data class Online(val value: OnlineLibraryOverview.Item) : UnifiedRecentHistory {
        override val timestamp get() = value.updatedAt ?: 0L
        override val stableKey get() = "online:${value.entry.sourceUrl.length}:${value.entry.sourceUrl}${value.entry.bookUrl}"
    }
    companion object {
        const val LIMIT = 20
        fun merge(native: List<Native>, online: List<Online>): List<UnifiedRecentHistory> =
            (native + online.filter { it.value.available && it.value.hasPosition })
                .sortedWith(compareByDescending<UnifiedRecentHistory> { it.timestamp }.thenBy { it.stableKey })
                .distinctBy { it.stableKey }.take(LIMIT)
    }
}
