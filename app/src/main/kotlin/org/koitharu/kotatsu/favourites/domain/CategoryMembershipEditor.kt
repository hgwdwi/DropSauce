package org.koitharu.kotatsu.favourites.domain

import androidx.room.withTransaction
import org.koitharu.kotatsu.core.db.MangaDatabase

/** Category-only edit. Add callback runs in the same transaction and receives only missing IDs. */
internal suspend fun MangaDatabase.editCategoryMembership(
    categoryId: Long,
    ids: Collection<Long>,
    add: Boolean,
    addMissing: suspend (List<Long>) -> Unit,
) {
    require(ids.isNotEmpty())
    withTransaction {
        check(getFavouriteCategoriesDao().findAll().any { it.categoryId.toLong() == categoryId }) {
            "Category no longer exists"
        }
        val dao = getFavouritesDao()
        val changed = ids.distinct().filter { id ->
            (categoryId in dao.findCategoriesIds(id)) != add
        }
        if (add) {
            if (changed.isNotEmpty()) addMissing(changed)
        } else {
            for (id in changed) dao.delete(mangaId = id, categoryId = categoryId)
        }
    }
}
