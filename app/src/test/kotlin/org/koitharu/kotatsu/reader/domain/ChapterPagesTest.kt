package org.koitharu.kotatsu.reader.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.core.model.UnknownMangaSource
import org.koitharu.kotatsu.reader.ui.pager.ReaderPage
import kotlin.random.Random

class ChapterPagesTest {

	@Test
	fun getChaptersSize() {
		val pages = ChapterPages()
		pages.addFirst(1L, List(12) { page(1L) })
		pages.addFirst(2L, List(17) { page(2L) })
		assertEquals(2, pages.chaptersSize)
	}

	@Test
	fun removeFirst() {
		val pages = ChapterPages()
		pages.addLast(1L, List(12) { page(1L) })
		pages.addLast(2L, List(17) { page(2L) })
		pages.addLast(4L, List(2) { page(4L) })
		pages.removeFirst()
		assertEquals(2, pages.chaptersSize)
		assertEquals(17 + 2, pages.size)
	}

	@Test
	fun removeFirst_singleChapter() {
		val pages = ChapterPages()
		pages.addLast(1L, List(5) { page(1L) })
		pages.removeFirst()
		assertEquals(0, pages.chaptersSize)
		assertEquals(0, pages.size)
		// Removing when already empty should not throw
		pages.removeFirst()
		assertEquals(0, pages.chaptersSize)
	}

	@Test
	fun removeLast() {
		val pages = ChapterPages()
		pages.addLast(1L, List(12) { page(1L) })
		pages.addLast(2L, List(17) { page(2L) })
		pages.addLast(4L, List(2) { page(4L) })
		pages.removeLast()
		assertEquals(2, pages.chaptersSize)
		assertEquals(12 + 17, pages.size)
	}

	@Test
	fun removeLast_singleChapter() {
		val pages = ChapterPages()
		pages.addLast(1L, List(5) { page(1L) })
		pages.removeLast()
		assertEquals(0, pages.chaptersSize)
		assertEquals(0, pages.size)
		// Removing when already empty should not throw
		pages.removeLast()
		assertEquals(0, pages.chaptersSize)
	}

	@Test
	fun clear() {
		val pages = ChapterPages()
		pages.addLast(1L, List(12) { page(1L) })
		pages.addLast(2L, List(17) { page(2L) })
		pages.addLast(4L, List(2) { page(4L) })
		pages.clear()
		assertEquals(0, pages.chaptersSize)
		assertEquals(0, pages.size)
		assertEquals(0, pages.size(1L))
		assertEquals(0, pages.size(2L))
		assertEquals(0, pages.size(4L))
	}

	@Test
	fun subList() {
		val pages = ChapterPages()
		pages.addLast(1L, List(12) { page(1L) })
		pages.addLast(2L, List(17) { page(2L) })
		pages.addFirst(4L, List(2) { page(4L) })
		val subList = pages.subList(2L)
		assertEquals(17, subList.size)
		assertEquals(2L, subList.first().chapterId)
		assertEquals(2L, subList.last().chapterId)
		assertTrue(subList.all { it.chapterId == 2L })
		assertEquals(subList.size, pages.size(2L))
	}

	private fun page(chapterId: Long) = ReaderPage(
		id = Random.nextLong(),
		url = "http://localhost",
		preview = null,
		chapterId = chapterId,
		index = Random.nextInt(),
		source = UnknownMangaSource,
	)

	@Test
	fun `duplicate chapter ids are rejected without replacing the original pages`() {
		val pages = ChapterPages()
		val original = List(2) { page(1L) }
		val replacement = List(1) { page(1L) }

		assertTrue(pages.addLast(1L, original))
		assertFalse(pages.addFirst(1L, replacement))
		assertFalse(pages.addLast(1L, replacement))

		assertEquals(1, pages.chaptersSize)
		assertEquals(2, pages.size(1L))
		assertEquals(original, pages.subList(1L))
	}

	@Test
	fun `adding chapters at both ends keeps every chapter range aligned`() {
		val pages = ChapterPages()
		val middle = List(3) { page(2L) }
		val last = List(2) { page(3L) }
		val first = List(4) { page(1L) }
		val appended = List(1) { page(4L) }

		assertTrue(pages.addLast(2L, middle))
		assertTrue(pages.addLast(3L, last))
		assertTrue(pages.addFirst(1L, first))
		assertTrue(pages.addLast(4L, appended))

		assertEquals(first, pages.subList(1L))
		assertEquals(middle, pages.subList(2L))
		assertEquals(last, pages.subList(3L))
		assertEquals(appended, pages.subList(4L))
		assertEquals(4, pages.size(1L))
		assertEquals(3, pages.size(2L))
		assertEquals(2, pages.size(3L))
		assertEquals(1, pages.size(4L))
		assertEquals(10, pages.size)
	}

	@Test
	fun `removing edge chapters preserves the remaining chapter ranges`() {
		val pages = ChapterPages()
		val first = List(2) { page(10L) }
		val middle = List(3) { page(20L) }
		val last = List(4) { page(30L) }
		pages.addLast(10L, first)
		pages.addLast(20L, middle)
		pages.addLast(30L, last)

		pages.removeFirst()
		assertFalse(10L in pages)
		assertEquals(middle, pages.subList(20L))
		assertEquals(last, pages.subList(30L))
		assertEquals(7, pages.size)

		pages.removeLast()
		assertFalse(30L in pages)
		assertTrue(20L in pages)
		assertEquals(middle, pages.subList(20L))
		assertEquals(3, pages.size)
		assertEquals(0, pages.size(30L))
	}

	@Test
	fun `alternating insertions and repeated edge trims preserve page ranges`() {
		val pages = ChapterPages()
		val expected = ArrayDeque<Pair<Long, List<ReaderPage>>>()

		for (chapterId in 1L..20L) {
			val chapterPages = List((chapterId % 4 + 1).toInt()) { page(chapterId) }
			if (chapterId % 2L == 0L) {
				assertTrue(pages.addFirst(chapterId, chapterPages))
				expected.addFirst(chapterId to chapterPages)
			} else {
				assertTrue(pages.addLast(chapterId, chapterPages))
				expected.addLast(chapterId to chapterPages)
			}
		}

		repeat(7) {
			pages.removeFirst()
			expected.removeFirst()
		}
		repeat(4) {
			pages.removeLast()
			expected.removeLast()
		}

		assertEquals(expected.size, pages.chaptersSize)
		assertEquals(expected.sumOf { it.second.size }, pages.size)
		for ((chapterId, chapterPages) in expected) {
			assertEquals(chapterPages, pages.subList(chapterId))
			assertEquals(chapterPages.size, pages.size(chapterId))
		}
	}

	@Test
	fun `duplicate chapter does not trim existing pages at either edge`() {
		val pages = ChapterPages()
		val first = List(3) { page(1L) }
		val last = List(3) { page(2L) }
		pages.addLast(1L, first)
		pages.addLast(2L, last)

		assertFalse(pages.addChapterAndTrim(2L, listOf(page(2L)), isNext = true, maxPages = 4))
		assertFalse(pages.addChapterAndTrim(1L, listOf(page(1L)), isNext = false, maxPages = 4))

		assertEquals(6, pages.size)
		assertEquals(2, pages.chaptersSize)
		assertEquals(first, pages.subList(1L))
		assertEquals(last, pages.subList(2L))
	}

	@Test
	fun `accepted next chapter trims the old edge only when the prior buffer is over threshold`() {
		val pages = ChapterPages()
		val first = List(3) { page(1L) }
		val middle = List(2) { page(2L) }
		val next = listOf(page(3L))
		pages.addLast(1L, first)
		pages.addLast(2L, middle)

		assertTrue(pages.addChapterAndTrim(3L, next, isNext = true, maxPages = 4))

		assertFalse(1L in pages)
		assertEquals(middle, pages.subList(2L))
		assertEquals(next, pages.subList(3L))
		assertEquals(3, pages.size)
	}

	@Test
	fun `accepted previous chapter trims the far edge only when the prior buffer is over threshold`() {
		val pages = ChapterPages()
		val middle = List(2) { page(2L) }
		val last = List(3) { page(3L) }
		val previous = listOf(page(1L))
		pages.addLast(2L, middle)
		pages.addLast(3L, last)

		assertTrue(pages.addChapterAndTrim(1L, previous, isNext = false, maxPages = 4))

		assertEquals(previous, pages.subList(1L))
		assertEquals(middle, pages.subList(2L))
		assertFalse(3L in pages)
		assertEquals(3, pages.size)
	}

	@Test
	fun `adding a second chapter does not evict a single oversized current chapter`() {
		val pages = ChapterPages()
		val current = List(5) { page(1L) }
		val next = listOf(page(2L))
		pages.addLast(1L, current)

		assertTrue(pages.addChapterAndTrim(2L, next, isNext = true, maxPages = 4))

		assertEquals(current, pages.subList(1L))
		assertEquals(next, pages.subList(2L))
		assertEquals(6, pages.size)
	}


	@Test
	fun `long chapters preserve page order through sustained forward and backward navigation`() {
		val pages = ChapterPages()
		val expected = ArrayDeque<Pair<Long, List<ReaderPage>>>()
		val pagesPerChapter = 256
		val firstChapterId = 10_000L

		fun chapterPages(chapterId: Long): List<ReaderPage> = List(pagesPerChapter) { index ->
			ReaderPage(
				id = chapterId * 1_000L + index,
				url = "https://example.invalid/$chapterId/$index.jpg",
				preview = null,
				chapterId = chapterId,
				index = index,
				source = UnknownMangaSource,
			)
		}

		fun assertRangesRemainAligned() {
			assertEquals(expected.size, pages.chaptersSize)
			assertEquals(expected.sumOf { it.second.size }, pages.size)
			for ((chapterId, chapter) in expected) {
				assertEquals(chapter, pages.subList(chapterId))
				assertEquals(chapter.size, pages.size(chapterId))
			}
			val visiblePages = expected.flatMap { it.second }
			for (index in visiblePages.indices) {
				assertEquals(visiblePages[index], pages[index])
			}
		}

		val first = chapterPages(firstChapterId)
		assertTrue(pages.addLast(firstChapterId, first))
		expected.addLast(firstChapterId to first)
		assertRangesRemainAligned()

		// Exercise the same add-and-trim operation used by ChaptersLoader for hundreds of
		// forward transitions, with a long chapter that exceeds the production trim threshold.
		for (chapterId in firstChapterId + 1..firstChapterId + 240) {
			val shouldTrim = expected.size > 1 && expected.sumOf { it.second.size } > 120
			val chapter = chapterPages(chapterId)
			assertTrue(pages.addChapterAndTrim(chapterId, chapter, isNext = true, maxPages = 120))
			if (shouldTrim) expected.removeFirst()
			expected.addLast(chapterId to chapter)
			assertRangesRemainAligned()
		}

		// Reverse direction and verify the far edge is trimmed without shifting retained indices.
		for (chapterId in firstChapterId + 238 downTo firstChapterId) {
			val shouldTrim = expected.size > 1 && expected.sumOf { it.second.size } > 120
			val chapter = chapterPages(chapterId)
			assertTrue(pages.addChapterAndTrim(chapterId, chapter, isNext = false, maxPages = 120))
			if (shouldTrim) expected.removeLast()
			expected.addFirst(chapterId to chapter)
			assertRangesRemainAligned()
		}
	}
}
