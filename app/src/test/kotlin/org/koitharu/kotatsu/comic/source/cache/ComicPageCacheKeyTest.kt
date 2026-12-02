package org.koitharu.kotatsu.comic.source.cache

import org.koitharu.kotatsu.comic.source.ComicPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ComicPageCacheKeyTest {

    private val page = ComicPage(
        sourceId = "custom-css:source-one",
        chapterUrl = "https://reader.example/chapter/1",
        url = "https://cdn.example/images/001.jpg",
        index = 0,
    )

    @Test
    fun keyIsStableForTheSameSourceAndPageIdentity() {
        val first = ComicPageCacheKey.create(page, "source-config-v1")
        val second = ComicPageCacheKey.create(page, "source-config-v1")

        assertEquals(first, second)
        assertTrue(first.startsWith("comicv1-"))
        assertEquals("comicv1-".length + 64, first.length)
    }

    @Test
    fun keySeparatesSourceConfigurationAndEveryPageIdentityField() {
        val original = ComicPageCacheKey.create(page, "source-config-v1")

        assertFalse(original == ComicPageCacheKey.create(page.copy(sourceId = "custom-css:source-two"), "source-config-v1"))
        assertFalse(original == ComicPageCacheKey.create(page, "source-config-v2"))
        assertFalse(original == ComicPageCacheKey.create(page.copy(chapterUrl = "https://reader.example/chapter/2"), "source-config-v1"))
        assertFalse(original == ComicPageCacheKey.create(page.copy(url = "https://cdn.example/images/002.jpg"), "source-config-v1"))
        assertFalse(original == ComicPageCacheKey.create(page.copy(index = 1), "source-config-v1"))
    }

    @Test
    fun keyDoesNotExposeRawSourceConfigurationOrPageUrl() {
        val secretScope = "referer=https://private.example/session-token"
        val key = ComicPageCacheKey.create(page, secretScope)

        assertFalse(key.contains("private"))
        assertFalse(key.contains("session-token"))
        assertFalse(key.contains("cdn.example"))
    }
}
