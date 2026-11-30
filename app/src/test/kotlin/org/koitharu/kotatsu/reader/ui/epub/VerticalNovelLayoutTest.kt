package org.koitharu.kotatsu.reader.ui.epub

import org.junit.Assert.*
import org.junit.Test

class VerticalNovelLayoutTest {
    @Test fun keepsJapaneseUprightAndMapsPunctuation() {
        val tokens = VerticalNovelLayout.tokenize("日本語。「あ」ーA")
        assertEquals(VerticalNovelLayout.Orientation.UPRIGHT, tokens.first().orientation)
        assertEquals("︒", tokens[3].display)
        assertEquals("﹁", tokens[4].display)
        assertEquals(VerticalNovelLayout.Orientation.ROTATED, tokens.last().orientation)
    }

    @Test fun twoDigitsShareOneCellButLongerNumbersDoNot() {
        val tokens = VerticalNovelLayout.tokenize("第12話 123")
        assertEquals("12", tokens.single { it.orientation == VerticalNovelLayout.Orientation.TATE_CHU_YOKO }.source)
        assertEquals(3, tokens.takeLast(3).size)
        assertTrue(tokens.takeLast(3).all { it.orientation == VerticalNovelLayout.Orientation.ROTATED })
    }

    @Test fun shiftsColumnBreakBeforeClosingPunctuation() {
        val pages = VerticalNovelLayout.paginate("あいう。え", 3, 3)
        assertEquals(listOf("あい", "う。え"), pages.single().columns.map { column -> column.tokens.joinToString("") { it.source } })
    }

    @Test fun avoidsOpeningMarkAtColumnEnd() {
        val pages = VerticalNovelLayout.paginate("あい「う」", 3, 3)
        assertEquals(listOf("あい", "「う」"), pages.single().columns.map { column -> column.tokens.joinToString("") { it.source } })
    }

    @Test fun offsetsSurvivePageBreaksAndBlankLines() {
        val text = "序章\n\n日本語😀第12話\n終"
        val pages = VerticalNovelLayout.paginate(text, 3, 2)
        val tokens = pages.flatMap { it.columns }.flatMap { it.tokens }
        assertEquals(text, tokens.joinToString("") { it.source })
        assertEquals(0, tokens.first().start)
        assertEquals(text.length, tokens.last().end)
        assertTrue(tokens.zipWithNext().all { (a,b) -> a.end == b.start })
        for (i in pages.indices) assertEquals(i, VerticalNovelLayout.pageForOffset(pages, pages[i].start))
        assertEquals(pages.lastIndex, VerticalNovelLayout.pageForOffset(pages, text.length))
    }

    @Test fun terminatesWithPathologicalPunctuationAndValidatesLimits() {
        val text = "。。。。「「「"
        val pages = VerticalNovelLayout.paginate(text, 2, 1)
        assertEquals(text, pages.flatMap { it.columns }.flatMap { it.tokens }.joinToString("") { it.source })
        assertTrue(pages.all { it.columns.size <= 1 })
        assertThrows(IllegalArgumentException::class.java) { VerticalNovelLayout.paginate("x", 1, 1) }
        assertTrue(VerticalNovelLayout.paginate("", 2, 1).isEmpty())
    }
}
