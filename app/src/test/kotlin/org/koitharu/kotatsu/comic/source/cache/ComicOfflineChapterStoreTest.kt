package org.koitharu.kotatsu.comic.source.cache

import org.koitharu.kotatsu.comic.source.ComicPage
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ComicOfflineChapterStoreTest {

    @get:Rule
    val directory = TemporaryFolder()

    private val scope = "source-id\nprivate-rule-config\ncdn.example"
    private val firstPage = ComicPage(
        sourceId = "custom-css:offline-test",
        chapterUrl = "https://library.example/chapter/1",
        url = "https://cdn.example/1.jpg",
        index = 0,
    )
    private val secondPage = firstPage.copy(url = "https://cdn.example/2.jpg", index = 1)
    private val jpegOne = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 1, 2, 3)
    private val jpegTwo = byteArrayOf(0xff.toByte(), 0xd8.toByte(), 0xff.toByte(), 4, 5, 6)

    private fun store() = ComicOfflineChapterStore(directory.root)

    @Test
    fun pagesSurviveStoreRecreationAndChapterIsMarkedComplete() {
        val pages = listOf(firstPage, secondPage)
        store().putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)
        store().putPage(secondPage, pages.size, scope, "image/jpeg", jpegTwo)

        val reopened = store()
        assertArrayEquals(jpegOne, reopened.readPage(firstPage, pages.size, scope)?.bytes)
        assertArrayEquals(jpegTwo, reopened.readPage(secondPage, pages.size, scope)?.bytes)
        val snapshot = reopened.snapshot(pages, scope)
        assertEquals(2, snapshot.downloadedPages)
        assertEquals(2, snapshot.totalPages)
        assertEquals((jpegOne.size + jpegTwo.size).toLong(), snapshot.totalBytes)
        assertTrue(snapshot.isComplete)
    }

    @Test
    fun incompleteOrChangedPageListCannotBeReportedAsOfflineComplete() {
        val original = listOf(firstPage, secondPage)
        store().putPage(firstPage, original.size, scope, "image/jpeg", jpegOne)
        val partial = store().snapshot(original, scope)
        assertEquals(1, partial.downloadedPages)
        assertFalse(partial.isComplete)

        val changed = listOf(firstPage, secondPage.copy(url = "https://cdn.example/replaced.jpg"))
        val changedSnapshot = store().snapshot(changed, scope)
        assertEquals(1, changedSnapshot.downloadedPages)
        assertFalse(changedSnapshot.isComplete)
    }

    @Test
    fun sourceConfigurationIsPartOfTheOfflineIdentity() {
        val pages = listOf(firstPage, secondPage)
        store().putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)

        assertNull(store().readPage(firstPage, pages.size, "different-source-config"))
    }

    @Test
    fun tamperedPageIsRejectedAndRemovedFromTheVerifiedSnapshot() {
        val pages = listOf(firstPage)
        val offline = store()
        offline.putPage(firstPage, pages.size, scope, "image/jpeg", jpegOne)
        val stored = directory.root.walkTopDown().first { it.isFile && it.name.endsWith(".jpg") }
        stored.writeBytes(jpegTwo)

        assertNull(offline.readPage(firstPage, pages.size, scope))
        assertEquals(0, offline.snapshot(pages, scope).downloadedPages)
        assertFalse(offline.snapshot(pages, scope).isComplete)
    }

    @Test
    fun wrongMimeSignatureIsRejectedBeforeWriting() {
        val failure = runCatching {
            store().putPage(firstPage, 1, scope, "image/png", jpegOne)
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0L, store().totalBytes())
    }

    @Test
    fun deletingChapterRemovesOnlyItsSourceScopedCopy() {
        val offline = store()
        offline.putPage(firstPage, 1, scope, "image/jpeg", jpegOne)
        offline.putPage(firstPage.copy(sourceId = "custom-css:another"), 1, scope, "image/jpeg", jpegTwo)

        assertTrue(offline.deleteChapter(firstPage.sourceId, firstPage.chapterUrl, scope))
        assertNull(offline.readPage(firstPage, 1, scope))
        assertArrayEquals(
            jpegTwo,
            offline.readPage(firstPage.copy(sourceId = "custom-css:another"), 1, scope)?.bytes,
        )
    }

    @Test
    fun rejectsUnorderedAndDuplicatePageLists() {
        val failure = runCatching {
            store().snapshot(listOf(secondPage, firstPage), scope)
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
    }
}
