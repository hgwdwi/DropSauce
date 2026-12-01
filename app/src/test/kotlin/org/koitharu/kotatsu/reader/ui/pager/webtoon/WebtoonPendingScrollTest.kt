package org.koitharu.kotatsu.reader.ui.pager.webtoon

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebtoonPendingScrollTest {

	@Test
	fun zeroIsAnExplicitRestoreAndIsConsumedOnce() {
		val state = WebtoonPendingScroll()
		state.bind(1L, 2L)
		state.set(0)
		assertEquals(0, state.peek())
		assertEquals(0, state.take())
		assertNull(state.take())
	}

	@Test
	fun samePageRebindPreservesPendingOffset() {
		val state = WebtoonPendingScroll()
		state.bind(1L, 2L)
		state.set(1200)
		state.bind(1L, 2L)
		assertEquals(1200, state.take())
	}

	@Test
	fun differentChapterOrPageDiscardsStaleOffset() {
		val state = WebtoonPendingScroll()
		state.bind(1L, 2L)
		state.set(500)
		state.bind(2L, 2L)
		assertNull(state.peek())
		state.set(600)
		state.bind(2L, 3L)
		assertNull(state.peek())
	}

	@Test
	fun recycleClearsOffsetEvenWhenSamePageReturns() {
		val state = WebtoonPendingScroll()
		state.bind(1L, 2L)
		state.set(900)
		state.clear()
		state.bind(1L, 2L)
		assertNull(state.take())
	}
}
