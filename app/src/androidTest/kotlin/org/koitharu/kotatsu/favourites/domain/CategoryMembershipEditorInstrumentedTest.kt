package org.koitharu.kotatsu.favourites.domain

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.core.db.MangaDatabase
import org.koitharu.kotatsu.core.db.entity.MangaEntity
import org.koitharu.kotatsu.favourites.data.FavouriteCategoryEntity
import org.koitharu.kotatsu.favourites.data.FavouriteEntity

@RunWith(AndroidJUnit4::class)
class CategoryMembershipEditorInstrumentedTest {

    private fun database() = Room.inMemoryDatabaseBuilder(
        InstrumentationRegistry.getInstrumentation().targetContext,
        MangaDatabase::class.java,
    ).build()

    private suspend fun seed(db: MangaDatabase) {
        for (id in 1..2) {
            db.getFavouriteCategoriesDao().insert(FavouriteCategoryEntity(
                categoryId = id, createdAt = 1, sortKey = id, title = "Category $id",
                order = "NEWEST", track = false, downloadNewChapters = false,
                isVisibleInLibrary = true, deletedAt = 0,
            ))
            db.getMangaDao().upsert(MangaEntity(
                id = id.toLong(), title = "Book $id", altTitles = null,
                url = "/fixture/$id", publicUrl = "/fixture/$id", rating = -1f,
                isNsfw = false, contentRating = null, coverUrl = "", largeCoverUrl = null,
                state = null, authors = null, description = null, source = "LOCAL", sourceTitle = null,
            ), emptyList())
        }
    }

    private fun membership(id: Long, category: Long) =
        FavouriteEntity(id, category, sortKey = 42, isPinned = true, createdAt = 123, deletedAt = 0)

    @Test fun addOnlyMissingAndRemoveOnlyTargetCategory() = runBlocking {
        val db = database()
        try {
            seed(db)
            val dao = db.getFavouritesDao()
            val existing = membership(1, 1)
            val unrelated = membership(1, 2)
            dao.insert(existing)
            dao.insert(unrelated)
            db.editCategoryMembership(1, listOf(1L, 2L, 2L), true) { missing ->
                assertEquals(listOf(2L), missing)
                missing.forEach { dao.insert(membership(it, 1)) }
            }
            assertEquals(setOf(existing, unrelated), dao.findAllRaw(1).toSet())
            assertEquals(listOf(membership(2, 1)), dao.findAllRaw(2))
            db.editCategoryMembership(1, listOf(1L, 2L), true) { fail("Repeated add must not rewrite rows") }
            db.editCategoryMembership(1, listOf(1L, 2L), false) { fail("Remove must not insert") }
            assertEquals(listOf(unrelated), dao.findAllRaw(1))
            assertTrue(dao.findAllRaw(2).isEmpty())
        } finally {
            db.close()
        }
        Unit
    }

    @Test fun rollbackAndDeletedCategoryRejection() = runBlocking {
        val db = database()
        try {
            seed(db)
            val dao = db.getFavouritesDao()
            assertTrue(runCatching {
                db.editCategoryMembership(1, listOf(1L, 2L), true) {
                    dao.insert(membership(1, 1))
                    error("Simulated second insert failure")
                }
            }.isFailure)
            assertTrue(dao.findAllRaw(1).isEmpty())
            db.getFavouriteCategoriesDao().delete(1)
            assertTrue(runCatching {
                db.editCategoryMembership(1, listOf(1L), true) { fail("Deleted category must reject edit") }
            }.isFailure)
            assertTrue(dao.findAllRaw(1).isEmpty())
        } finally {
            db.close()
        }
        Unit
    }
}
