package org.koitharu.kotatsu.reader.ui.pager

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.core.model.MissingMangaSource
import org.koitharu.kotatsu.parsers.model.MangaChapter

class ReaderUiStateTest {

	@Test
	fun `chapter number is one based while chapter index is zero based`() {
		assertEquals(1, state(chapterIndex = 0, chaptersTotal = 4).chapterNumber)
		assertEquals(4, state(chapterIndex = 3, chaptersTotal = 4).chapterNumber)
	}

	@Test
	fun `first middle and last chapters expose correct navigation boundaries`() {
		val first = state(chapterIndex = 0, chaptersTotal = 3)
		val middle = state(chapterIndex = 1, chaptersTotal = 3)
		val last = state(chapterIndex = 2, chaptersTotal = 3)

		assertFalse(first.hasPreviousChapter())
		assertTrue(first.hasNextChapter())

		assertTrue(middle.hasPreviousChapter())
		assertTrue(middle.hasNextChapter())

		assertTrue(last.hasPreviousChapter())
		assertFalse(last.hasNextChapter())
	}

	@Test
	fun `single chapter has no previous or next chapter`() {
		val only = state(chapterIndex = 0, chaptersTotal = 1)

		assertFalse(only.hasPreviousChapter())
		assertFalse(only.hasNextChapter())
	}

	@Test
	fun `page slider is available for a multi page chapter including its last valid page`() {
		assertTrue(state(currentPage = 0, totalPages = 12).isSliderAvailable())
		assertTrue(state(currentPage = 11, totalPages = 12).isSliderAvailable())
		assertTrue(state(currentPage = 1000, totalPages = 1001).isSliderAvailable())
	}

	@Test
	fun `page slider is unavailable for empty single page and out of range states`() {
		assertFalse(state(currentPage = 0, totalPages = 0).isSliderAvailable())
		assertFalse(state(currentPage = 0, totalPages = 1).isSliderAvailable())
		assertFalse(state(currentPage = 12, totalPages = 12).isSliderAvailable())
		assertFalse(state(currentPage = 13, totalPages = 12).isSliderAvailable())
	}

	private fun state(
		chapterIndex: Int = 0,
		chaptersTotal: Int = 1,
		currentPage: Int = 0,
		totalPages: Int = 1,
	) = ReaderUiState(
		mangaName = "Test manga",
		chapter = MangaChapter(
			id = chapterIndex.toLong() + 1,
			title = "Chapter ${chapterIndex + 1}",
			number = chapterIndex.toFloat() + 1f,
			volume = 0,
			url = "/chapter/${chapterIndex + 1}",
			scanlator = null,
			uploadDate = 0L,
			branch = null,
			source = MissingMangaSource("TEST"),
		),
		chapterIndex = chapterIndex,
		chaptersTotal = chaptersTotal,
		currentPage = currentPage,
		totalPages = totalPages,
		percent = 0f,
		incognito = false,
	)
}
