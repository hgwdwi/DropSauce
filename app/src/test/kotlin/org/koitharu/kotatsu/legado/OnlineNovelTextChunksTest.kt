package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelTextChunksTest {
    @Test fun reconstructsLongUnicodeTextWithoutDroppingWhitespace() {
        val text = ("第一段　日本語😀\n\n" + "文".repeat(300) + "\n").repeat(6)
        val chunks = OnlineNovelTextChunks.split(text)
        assertEquals(text, chunks.joinToString("") { it.text })
        assertTrue(chunks.all { it.text.length in 1..256 })
        var offset = 0
        for (chunk in chunks) {
            assertEquals(offset, chunk.start)
            offset += chunk.text.length
        }
        assertEquals(text.length, offset)
    }

    @Test fun neverSplitsSurrogatePairAtBoundary() {
        val text = "a".repeat(255) + "😀" + "b".repeat(300)
        val chunks = OnlineNovelTextChunks.split(text)
        assertEquals(text, chunks.joinToString("") { it.text })
        assertEquals(255, chunks.first().text.length)
        assertTrue(chunks[1].text.startsWith("😀"))
        assertFalse(chunks.any { it.text.first().isLowSurrogate() || it.text.last().isHighSurrogate() })
    }

    @Test fun restorationSelectsContainingChunkAndClampsBounds() {
        val chunks = OnlineNovelTextChunks.split("a".repeat(700))
        assertEquals(0, OnlineNovelTextChunks.indexForOffset(chunks, -1))
        assertEquals(0, OnlineNovelTextChunks.indexForOffset(chunks, 255))
        assertEquals(1, OnlineNovelTextChunks.indexForOffset(chunks, 256))
        assertEquals(1, OnlineNovelTextChunks.indexForOffset(chunks, 300))
        assertEquals(2, OnlineNovelTextChunks.indexForOffset(chunks, 700))
        assertEquals(2, OnlineNovelTextChunks.indexForOffset(chunks, Int.MAX_VALUE))
    }

    @Test fun emptyAndMinimumChunkSizesAreSafe() {
        assertTrue(OnlineNovelTextChunks.split("").isEmpty())
        assertEquals(0, OnlineNovelTextChunks.indexForOffset(emptyList(), 30))
        val chunks = OnlineNovelTextChunks.split("a😀b", maxChars = 2)
        assertEquals(listOf("a", "😀", "b"), chunks.map { it.text })
        assertThrows(IllegalArgumentException::class.java) { OnlineNovelTextChunks.split("a", 1) }
    }
}
