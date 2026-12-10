package org.koitharu.kotatsu.reader.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReaderStateTest {

	@Test
	fun `exact epub offsets round trip without losing precision`() {
		val offsets = listOf(0, 1, 2, 127, 1_000, 1_000_000, Int.MAX_VALUE)

		for (offset in offsets) {
			val encoded = ReaderState.encodeEpubOffset(offset)
			assertEquals(offset, ReaderState.decodeEpubOffset(encoded))
		}
	}

	@Test
	fun `legacy epub permille values remain distinguishable from exact offsets`() {
		for (legacyValue in listOf(0, 1, 250, 500, 750, 1_000)) {
			assertNull(ReaderState.decodeEpubOffset(legacyValue))
		}
	}

	@Test
	fun `zero character offset uses the exact offset encoding`() {
		assertEquals(-1, ReaderState.encodeEpubOffset(0))
		assertEquals(0, ReaderState.decodeEpubOffset(-1))
	}
}
