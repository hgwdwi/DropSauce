package org.koitharu.kotatsu.reader.ui.pager.webtoon

import org.junit.Assert.assertEquals
import org.junit.Test

class WebtoonCurrentPagePositionTest {

	@Test
	fun hitAtReadingLineTakesPriority() {
		assertEquals(4, WebtoonCurrentPagePosition.resolve(4, 2, 7))
	}

	@Test
	fun emptySpaceAfterShortPageFallsBackToLastVisiblePage() {
		assertEquals(-1 + 7, WebtoonCurrentPagePosition.resolve(-1, 3, 6))
	}

	@Test
	fun fallsBackToFirstVisibleWhenLastVisibleIsUnavailable() {
		assertEquals(2, WebtoonCurrentPagePosition.resolve(-1, 2, -1))
	}

	@Test
	fun keepsNoPositionWhenNothingIsVisible() {
		assertEquals(-1, WebtoonCurrentPagePosition.resolve(-1, -1, -1))
	}
}
