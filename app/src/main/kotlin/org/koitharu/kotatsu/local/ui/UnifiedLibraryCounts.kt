package org.koitharu.kotatsu.local.ui

import org.koitharu.kotatsu.local.data.LocalShelf

/** Counts per collection, never a claimed deduplicated union of independent identity spaces. */
internal object UnifiedLibraryCounts {
    data class Local(val comics: Int, val novels: Int, val unknown: Int) {
        val total: Int get() = comics + novels + unknown
    }
    data class Favourites(val comics: Int, val novels: Int) {
        val total: Int get() = comics + novels
    }

    fun local(kinds: Iterable<LocalShelf>): Local {
        var comics = 0
        var novels = 0
        var unknown = 0
        for (kind in kinds) when (kind) {
            LocalShelf.COMICS -> comics++
            LocalShelf.NOVELS -> novels++
            LocalShelf.ALL -> unknown++
        }
        return Local(comics, novels, unknown)
    }

    fun favourites(items: Iterable<Pair<Long, Boolean>>): Favourites {
        val distinct = items.distinctBy { it.first }
        val novels = distinct.count { it.second }
        return Favourites(distinct.size - novels, novels)
    }
}
