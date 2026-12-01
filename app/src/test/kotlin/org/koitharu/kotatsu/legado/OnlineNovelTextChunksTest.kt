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

    @Test fun avoidsForcedBoundaryBeforeClosingPunctuation() {
        val text = "文".repeat(256) + "。」" + "文".repeat(300)
        val chunks = OnlineNovelTextChunks.split(text)
        assertEquals(text, chunks.joinToString("") { it.text })
        assertEquals(255, chunks.first().text.length)
        assertFalse(chunks.drop(1).any { it.text.first() in "。」" })
    }

    @Test fun avoidsSplittingCombiningMarksAndEmojiJoinersWhenPossible() {
        for (text in listOf("a".repeat(255) + "e\u0301" + "b".repeat(300),
            "a".repeat(254) + "👩\u200D💻" + "b".repeat(300),
            "a".repeat(255) + "\r\n" + "b".repeat(300))) {
            val chunks = OnlineNovelTextChunks.split(text)
            assertEquals(text, chunks.joinToString("") { it.text })
            assertTrue(chunks.all { it.text.length in 1..256 })
            assertFalse(chunks.drop(1).any { it.text.first() in listOf('\u0301', '\u200D', '\n') })
        }
    }

    @Test fun restorationUsesCharacterOffsetAcrossChangedChunkBoundaries() {
        val text = "文".repeat(256) + "。" + "文".repeat(300)
        val chunks = OnlineNovelTextChunks.split(text)
        val offset = 256
        val chunk = chunks[OnlineNovelTextChunks.indexForOffset(chunks, offset)]
        assertTrue(offset in chunk.start until chunk.start + chunk.text.length)
        assertEquals('。', chunk.text[offset - chunk.start])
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
