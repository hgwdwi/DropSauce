package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class BookWallpaperKeyTest {
    @Test fun stableAndSafeFilename() {
        val key = BookWallpaperKey.of("https://example.test/?token=secret", "../book")
        assertTrue(BookWallpaperKey.valid(key))
        assertEquals(key, BookWallpaperKey.of("https://example.test/?token=secret", "../book"))
        assertFalse(key.contains("secret"))
        assertFalse(BookWallpaperKey.valid("../book"))
    }

    @Test fun separatesSourcesAndBooks() {
        assertNotEquals(BookWallpaperKey.of("a", "bc"), BookWallpaperKey.of("ab", "c"))
        assertNotEquals(BookWallpaperKey.of("a", "book"), BookWallpaperKey.of("b", "book"))
        assertNotEquals(BookWallpaperKey.of("a", "book"), BookWallpaperKey.of("a", "other"))
    }
}
