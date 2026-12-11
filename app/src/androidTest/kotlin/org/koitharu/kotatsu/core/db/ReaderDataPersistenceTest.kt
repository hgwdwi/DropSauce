package org.koitharu.kotatsu.core.db

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.bookmarks.data.BookmarkEntity
import org.koitharu.kotatsu.core.db.entity.MangaEntity
import org.koitharu.kotatsu.favourites.data.FavouriteCategoryEntity
import org.koitharu.kotatsu.favourites.data.FavouriteEntity
import org.koitharu.kotatsu.history.data.HistoryEntity
import org.koitharu.kotatsu.reader.ui.ReaderState
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ReaderDataPersistenceTest {

	private val context = InstrumentationRegistry.getInstrumentation().targetContext

	@Test
	fun readingProgressBookmarksAndFavoritesSurviveDatabaseReopen() = runTest {
		val databaseName = "reader-data-persistence-${UUID.randomUUID()}.db"
		val mangaId = 8_800_001L
		val chapterId = 99_001L
		val pageId = 99_001_007L
		val categoryId = 9_001
		val createdAt = 1_800_000_000_000L
		val encodedEpubOffset = ReaderState.encodeEpubOffset(321_000)

		val manga = MangaEntity(
			id = mangaId,
			title = "Reader persistence fixture",
			altTitles = null,
			url = "/reader-persistence-fixture",
			publicUrl = "",
			rating = -1f,
			isNsfw = false,
			contentRating = null,
			coverUrl = "",
			largeCoverUrl = null,
			state = null,
			authors = null,
			description = null,
			source = "MIHON_READER_PERSISTENCE_TEST",
			sourceTitle = "Reader persistence test source",
		)
		val category = FavouriteCategoryEntity(
			categoryId = categoryId,
			createdAt = createdAt,
			sortKey = 0,
			title = "Reader persistence test",
			order = "SOURCE",
			track = false,
			downloadNewChapters = false,
			isVisibleInLibrary = true,
			deletedAt = 0L,
		)
		val history = HistoryEntity(
			mangaId = mangaId,
			createdAt = createdAt,
			updatedAt = createdAt + 1_000L,
			chapterId = chapterId,
			page = 37,
			scroll = encodedEpubOffset.toFloat(),
			percent = 0.375f,
			deletedAt = 0L,
			chaptersCount = 96,
		)
		val bookmark = BookmarkEntity(
			mangaId = mangaId,
			pageId = pageId,
			chapterId = chapterId,
			page = 37,
			scroll = 12,
			imageUrl = "https://example.invalid/reader/page-37.jpg",
			createdAt = createdAt + 2_000L,
			percent = 0.375f,
		)
		val favorite = FavouriteEntity(
			mangaId = mangaId,
			categoryId = categoryId.toLong(),
			sortKey = 0,
			isPinned = false,
			createdAt = createdAt + 3_000L,
			deletedAt = 0L,
		)

		var database = openDatabase(databaseName)
		try {
			database.getMangaDao().upsert(manga)
			database.getFavouriteCategoriesDao().insert(category)
			database.getHistoryDao().upsert(history)
			database.getBookmarksDao().upsert(listOf(bookmark))
			database.getFavouritesDao().upsert(favorite)

			// An in-chapter autosave changes position but must not rewrite the history entry's identity.
			val positionUpdatedAt = createdAt + 4_000L
			val updatedEpubOffset = ReaderState.encodeEpubOffset(654_321)
			assertEquals(
				1,
				database.getHistoryDao().updatePosition(
					mangaId = mangaId,
					chapterId = chapterId,
					page = 41,
					scroll = updatedEpubOffset.toFloat(),
					percent = 0.421f,
					updatedAt = positionUpdatedAt,
				),
			)
			val updatedHistory = history.copy(
				updatedAt = positionUpdatedAt,
				page = 41,
				scroll = updatedEpubOffset.toFloat(),
				percent = 0.421f,
			)
			assertEquals(updatedHistory, database.getHistoryDao().find(mangaId))
			database.close()

			// Reopening the same on-disk database models process recreation, not an in-memory DAO round trip.
			database = openDatabase(databaseName)
			assertEquals(updatedHistory, database.getHistoryDao().find(mangaId))
			assertEquals(bookmark, database.getBookmarksDao().find(pageId))
			assertEquals(listOf(favorite), database.getFavouritesDao().findAllRaw(mangaId))

			val restoredCategory = database.getFavouriteCategoriesDao().find(categoryId)
			assertNotNull(restoredCategory)
			assertEquals(category.title, restoredCategory.title)
			assertEquals(category.order, restoredCategory.order)

			// The negative encoding distinguishes exact EPUB character offsets from legacy permille progress.
			assertEquals(updatedEpubOffset, database.getHistoryDao().find(mangaId)!!.scroll.toInt())

			// Incremental progress is scoped to the chapter already stored in history.
			assertEquals(
				0,
				database.getHistoryDao().updatePosition(
					mangaId = mangaId,
					chapterId = chapterId + 1,
					page = 99,
					scroll = 99f,
					percent = 0.99f,
					updatedAt = positionUpdatedAt + 1_000L,
				),
			)
			assertEquals(updatedHistory, database.getHistoryDao().find(mangaId))

			// The DAO's position-only update must not write through a soft-deleted row. The repository's fallback policy is separate.
			database.getHistoryDao().delete(mangaId)
			val deletedHistory = database.getHistoryDao().findIncludingDeleted(mangaId)
			assertNotNull(deletedHistory)
			assertEquals(
				0,
				database.getHistoryDao().updatePosition(
					mangaId = mangaId,
					chapterId = chapterId,
					page = 100,
					scroll = 100f,
					percent = 1f,
					updatedAt = positionUpdatedAt + 2_000L,
				),
			)
			assertEquals(deletedHistory, database.getHistoryDao().findIncludingDeleted(mangaId))
		} finally {
			database.close()
			context.deleteDatabase(databaseName)
		}
	}

	private fun openDatabase(name: String): MangaDatabase =
		Room.databaseBuilder(context, MangaDatabase::class.java, name)
			.addMigrations(*getDatabaseMigrations(context))
			.build()
}
