package org.koitharu.kotatsu.tracker.ui.updates

import org.koitharu.kotatsu.R

internal enum class UpdatesDisplayFilter(val label: Int) {
    ALL(R.string.rc32_updates_all),
    NOVELS(R.string.rc32_updates_novels),
    MANGA(R.string.rc32_updates_manga);

    fun accepts(novel: Boolean): Boolean = when (this) {
        ALL -> true
        NOVELS -> novel
        MANGA -> !novel
    }
}

internal enum class UpdatesDisplayOrder(val label: Int) {
    ORIGINAL(R.string.rc32_updates_original),
    MOST_NEW(R.string.rc32_updates_most_new);

    fun <T> apply(items: List<T>, newCount: (T) -> Int): List<T> =
        if (this == MOST_NEW) items.sortedByDescending(newCount) else items
}
