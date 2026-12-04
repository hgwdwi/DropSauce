package org.koitharu.kotatsu.comic.source.adapter.zaimanhua

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZaiMangaV4TokenValidationTest {

    @Test fun acceptsBearerTokenCharactersAndPadding() {
        assertTrue(isValidZaiMangaV4Token("opaque.token_123-abc"))
        assertTrue(isValidZaiMangaV4Token("opaque/token+with=="))
    }

    @Test fun rejectsWhitespaceControlCharactersAndHeaderInjection() {
        assertFalse(isValidZaiMangaV4Token(""))
        assertFalse(isValidZaiMangaV4Token("token with spaces"))
        assertFalse(isValidZaiMangaV4Token("token\r\nX-Evil: injected"))
        assertFalse(isValidZaiMangaV4Token("token\u0000"))
    }

    @Test fun rejectsOversizedTokens() {
        assertFalse(isValidZaiMangaV4Token("a".repeat(4097)))
    }
}
