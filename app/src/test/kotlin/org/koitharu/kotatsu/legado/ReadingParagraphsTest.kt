package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingParagraphsTest {
    @Test
    fun skipsBlankLinesAndExistingIndentation() {
        val text = "甲乙\n\n　丙\n丁"
        assertEquals(listOf(0..2, 7..7), ReadingParagraphs.indentRanges(text))
    }

    @Test
    fun continuationDoesNotReceiveAnotherIndent() {
        assertEquals(listOf(3..3), ReadingParagraphs.indentRanges("甲乙\n丙", false))
        val blocks = listOf(
            OnlineNovelMixedContent.Block.Text(0, "甲"),
            OnlineNovelMixedContent.Block.Text(1, "乙\n"),
            OnlineNovelMixedContent.Block.Text(3, "丙"),
            OnlineNovelMixedContent.Block.Image(4, "https://example.invalid/illustration.png"),
            OnlineNovelMixedContent.Block.Text(4, "丁"),
        )
        assertTrue(ReadingParagraphs.startsParagraph(blocks, 0))
        assertFalse(ReadingParagraphs.startsParagraph(blocks, 1))
        assertTrue(ReadingParagraphs.startsParagraph(blocks, 2))
        assertTrue(ReadingParagraphs.startsParagraph(blocks, 4))
    }

    @Test
    fun settingsAreBounded() {
        assertEquals(0, ReadingParagraphs.normalizeIndent(-1))
        assertEquals(2, ReadingParagraphs.normalizeIndent(9))
        assertEquals(0, ReadingParagraphs.normalizeWidth(1))
        assertEquals(listOf(0, 480, 600, 720), ReadingParagraphs.columnWidths)
        ReadingParagraphs.columnWidths.forEach { assertEquals(it, ReadingParagraphs.normalizeWidth(it)) }
        listOf(-480, 479, 481, 721, Int.MAX_VALUE).forEach {
            assertEquals(0, ReadingParagraphs.normalizeWidth(it))
        }
    }
}
