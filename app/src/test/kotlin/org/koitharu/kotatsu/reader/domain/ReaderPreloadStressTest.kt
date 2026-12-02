package org.koitharu.kotatsu.reader.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderPreloadStressTest {

	@Test
	fun largeChaptersAreChunkedWithoutLosingOrDuplicatingPages() {
		for (pageCount in listOf(100, 300, 500)) {
			val pages = (0 until pageCount).toList()
			for ((start, max) in listOf(1 to 1, 2 to 3, 3 to 5, 4 to 5)) {
				val chunks = ReaderPreloadChunker.rollingChunked(pages, start, max)
				val flattened = chunks.flatten()

				assertEquals("page count=$pageCount, chunk=$start..$max", pages, flattened)
				assertEquals(pageCount, flattened.toSet().size)
				assertTrue(chunks.all { it.isNotEmpty() && it.size <= max })
				assertEquals(start, chunks.first().size)
				assertTrue(chunks.zipWithNext().all { (previous, next) ->
					next.size <= max && next.size <= previous.size + 1
				})
			}
		}
	}

	@Test
	fun longChapterTraversalPreservesForwardAndBackwardPriorityAtBoundaries() {
		for (pageCount in listOf(100, 300, 500)) {
			for (current in listOf(0, pageCount / 2, pageCount - 1)) {
				val forward = ReaderPreloadOrder.indices(
					pageCount,
					current,
					ReaderScrollDirection.FORWARD,
				)
				val backward = ReaderPreloadOrder.indices(
					pageCount,
					current,
					ReaderScrollDirection.BACKWARD,
				)

				assertCompletePermutation(pageCount, current, forward)
				assertCompletePermutation(pageCount, current, backward)

				assertEquals((current + 1 until pageCount).toList(), forward.drop(1).take(pageCount - current - 1))
				assertEquals((current - 1 downTo 0).toList(), forward.drop(pageCount - current))
				assertEquals((current - 1 downTo 0).toList(), backward.drop(1).take(current))
				assertEquals((current + 1 until pageCount).toList(), backward.drop(current + 1))
			}
		}
	}

	@Test
	fun restrictedAndOfflineProfilesNeverExpandUnderFastScrolling() {
		for (network in listOf(ReaderPreloadNetwork.RESTRICTED, ReaderPreloadNetwork.OFFLINE)) {
			val base = ReaderPreloadBudget.forMode(
				webtoon = true,
				lowRam = false,
				network = network,
			)
			val fast = base.withScrollMotion(ReaderScrollDirection.FORWARD, 5f)
			assertEquals(base, fast)
			assertTrue(!fast.allowFullChapterPrefetch)
			assertTrue(!fast.allowNextChapterPrefetch)
		}
	}

	@Test
	fun rollingChunkerRejectsInvalidBounds() {
		val pages = (0 until 10).toList()
		assertInvalid { ReaderPreloadChunker.rollingChunked(pages, 0, 2) }
		assertInvalid { ReaderPreloadChunker.rollingChunked(pages, 3, 2) }
	}

	private fun assertCompletePermutation(size: Int, current: Int, order: List<Int>) {
		assertEquals(size, order.size)
		assertEquals(size, order.toSet().size)
		assertEquals((0 until size).toSet(), order.toSet())
		assertEquals(current, order.first())
	}

	private fun assertInvalid(block: () -> Unit) {
		try {
			block()
			throw AssertionError("Expected IllegalArgumentException")
		} catch (_: IllegalArgumentException) {
			// Expected invalid batch bounds.
		}
	}
}
