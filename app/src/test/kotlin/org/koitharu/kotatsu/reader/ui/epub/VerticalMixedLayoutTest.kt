package org.koitharu.kotatsu.reader.ui.epub

import org.junit.Assert.*
import org.junit.Test

class VerticalMixedLayoutTest {
    @Test fun imagesHaveDedicatedPagesInOriginalOrder() {
        val text = "前\uFFFC後\uFFFC終"
        val pages = VerticalMixedLayout.paginate(text, emptyList(), listOf(
            VerticalMixedLayout.Image(1, 2, 1), VerticalMixedLayout.Image(3, 4, 3),
        ), 5, 3)
        assertEquals(listOf(null, 1, null, 3, null), pages.map { it.imageKey })
        assertEquals(listOf(0, 1, 2, 3, 4), pages.map { it.start })
        assertEquals(5, pages.last().end)
        assertEquals(3, VerticalNovelLayout.pageForOffset(pages, 3))
    }

    @Test fun rubyRetainsOffsetsWithoutRepeatingReadingAsBase() {
        val text = "漢字(かんじ)の本"
        val pages = VerticalMixedLayout.paginate(text, listOf(
            VerticalMixedLayout.Ruby(0, 7, "漢字", "かんじ"),
        ), emptyList(), 8, 3)
        val tokens = pages.flatMap { it.columns }.flatMap { it.tokens }
        assertEquals("漢字の本", tokens.joinToString("") { it.display })
        assertEquals("かんじ", tokens.joinToString("") { it.reading })
        assertEquals(text, tokens.joinToString("") { it.source })
        assertTrue(tokens.zipWithNext().all { (a, b) -> a.end == b.start })
        assertEquals(text.length, pages.last().end)
    }

    @Test fun unsupportedRubyFallsBackToLiteralText() {
        val text = "漢(かん)字"
        val pages = VerticalMixedLayout.paginate(text, listOf(
            VerticalMixedLayout.Ruby(0, text.length, "漢字", "かんじ"),
        ), emptyList(), 8, 3)
        assertEquals(text, pages.flatMap { it.columns }.flatMap { it.tokens }.joinToString("") { it.source })
        assertTrue(pages.flatMap { it.columns }.flatMap { it.tokens }.all { it.reading.isEmpty() })
    }

    @Test fun hiddenRubyCharactersDoNotAffectColumnBreak() {
        val text = "あい漢(かん)字。"
        val pages = VerticalMixedLayout.paginate(text, listOf(
            VerticalMixedLayout.Ruby(2, 7, "漢", "かん"),
        ), emptyList(), 4, 3)
        val cols = pages.flatMap { it.columns }
        assertEquals(text, cols.flatMap { it.tokens }.joinToString("") { it.source })
        assertFalse(cols.drop(1).any { it.tokens.first().display == "︒" })
    }

    @Test fun rejectsOverlappingSpans() {
        assertThrows(IllegalArgumentException::class.java) {
            VerticalMixedLayout.paginate("abcdef", listOf(VerticalMixedLayout.Ruby(0, 4, "a", "b")),
                listOf(VerticalMixedLayout.Image(3, 5, 1)), 5, 2)
        }
    }
}
