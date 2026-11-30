package org.koitharu.kotatsu.reader.ui.epub

import org.junit.Assert.*
import org.junit.Test

class RubyTextPartsTest {
    @Test fun acceptsBasicReading() {
        assertEquals(RubyTextParts.Parts("漢字", "かんじ"),
            RubyTextParts.extract("漢字かんじ", RubyTextParts.Range(2, 5), emptyList()))
    }

    @Test fun removesFallbackParenthesesWithoutChangingSource() {
        val text = "漢字(かんじ)"
        assertEquals(RubyTextParts.Parts("漢字", "かんじ"),
            RubyTextParts.extract(text, RubyTextParts.Range(3, 6),
                listOf(RubyTextParts.Range(2, 3), RubyTextParts.Range(6, 7))))
        assertEquals("漢字(かんじ)", text)
    }

    @Test fun rejectsMalformedOrMultilineGroups() {
        assertNull(RubyTextParts.extract("漢かん字", RubyTextParts.Range(1, 3), emptyList()))
        assertNull(RubyTextParts.extract("漢\nかん", RubyTextParts.Range(2, 4), emptyList()))
        assertNull(RubyTextParts.extract("漢かん", RubyTextParts.Range(1, 3), listOf(RubyTextParts.Range(0, 2))))
    }
}
