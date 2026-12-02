package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MangaWorkshopRegistryTest {
    @get:Rule val directory = TemporaryFolder()
    private val raw = MangaWorkshopSource.template.replace("example.invalid", "library.example")
    private val book = MangaWorkshopSource.Item("Manga", "https://library.example/book/1")
    private val chapterUrl = "https://library.example/chapter/1"

    @Test fun newSourceIsDisabledAndSurvivesReload() {
        val store = MangaWorkshopRegistry(directory.root)
        val entry = store.create(raw, "https://cdn.example/")
        assertFalse(entry.enabled)
        assertEquals(entry, MangaWorkshopRegistry(directory.root).list().single())
        assertTrue(runCatching { store.requireEnabled(entry) }.isFailure)
        val active = store.setEnabled(entry, true)
        store.requireEnabled(active)
        assertTrue(runCatching { store.requireEnabled(entry) }.isFailure)
    }

    @Test fun duplicateAndPlaceholderSourcesAreRejectedWithoutOverwrite() {
        val store = MangaWorkshopRegistry(directory.root)
        val original = store.create(raw, "")
        assertTrue(runCatching { store.create(raw.replace("My manga source", "Other"), "") }.isFailure)
        assertTrue(runCatching { store.create(MangaWorkshopSource.template, "") }.isFailure)
        assertEquals(original, store.list().single())
    }

    @Test fun bookAndCheckpointSurviveReloadAndPageReordering() {
        val store = MangaWorkshopRegistry(directory.root)
        val active = store.setEnabled(store.create(raw, ""), true)
        val saved = store.saveBook(active, book)
        val pages = listOf("https://library.example/image/1.jpg", "https://library.example/image/2.jpg")
        val chapter = MangaWorkshopOnline.Chapter(active.source(), chapterUrl, null, pages)
        val position = store.checkpoint(active, saved, chapter, 1)
        val restored = MangaWorkshopRegistry(directory.root).books(active).single()
        assertEquals(position, restored)
        assertEquals(0, store.resumeIndex(restored, chapter.copy(pages = pages.reversed())))
        assertNull(store.resumeIndex(restored, chapter.copy(pages = pages.take(1))))
        assertNull(store.resumeIndex(restored, chapter.copy(url = "https://library.example/chapter/2")))
        assertEquals(position, store.saveBook(active, book))
    }

    @Test fun initialPageIndexPrefersSavedPageOverRequestedStart() {
        val store = MangaWorkshopRegistry(directory.root)
        val active = store.setEnabled(store.create(raw, ""), true)
        val saved = store.saveBook(active, book)
        val pages = listOf("https://library.example/image/1.jpg", "https://library.example/image/2.jpg")
        val chapter = MangaWorkshopOnline.Chapter(active.source(), chapterUrl, null, pages)
        val checkpoint = store.checkpoint(active, saved, chapter, 1)

        assertEquals(1, store.initialPageIndex(checkpoint, chapter, 0))
    }

    @Test fun initialPageIndexFollowsSavedUrlAfterPageReordering() {
        val store = MangaWorkshopRegistry(directory.root)
        val active = store.setEnabled(store.create(raw, ""), true)
        val saved = store.saveBook(active, book)
        val pages = listOf("https://library.example/image/1.jpg", "https://library.example/image/2.jpg")
        val chapter = MangaWorkshopOnline.Chapter(active.source(), chapterUrl, null, pages)
        val checkpoint = store.checkpoint(active, saved, chapter, 1)

        assertEquals(0, store.initialPageIndex(checkpoint, chapter.copy(pages = pages.reversed()), 1))
    }

    @Test fun initialPageIndexFallsBackForAnotherChapterOrMissingPage() {
        val store = MangaWorkshopRegistry(directory.root)
        val active = store.setEnabled(store.create(raw, ""), true)
        val saved = store.saveBook(active, book)
        val pages = listOf("https://library.example/image/1.jpg", "https://library.example/image/2.jpg")
        val chapter = MangaWorkshopOnline.Chapter(active.source(), chapterUrl, null, pages)
        val checkpoint = store.checkpoint(active, saved, chapter, 1)

        assertEquals(0, store.initialPageIndex(checkpoint, chapter.copy(url = "https://library.example/chapter/2"), 0))
        assertEquals(1, store.initialPageIndex(checkpoint, chapter.copy(pages = pages.take(1)), 99))
        assertEquals(1, store.initialPageIndex(null, chapter, 99))
        assertEquals(0, store.initialPageIndex(null, chapter, -10))
    }

    @Test fun initialPageIndexRejectsAnEmptyChapter() {
        val store = MangaWorkshopRegistry(directory.root)
        val active = store.setEnabled(store.create(raw, ""), true)
        val empty = MangaWorkshopOnline.Chapter(active.source(), chapterUrl, null, emptyList())

        assertTrue(runCatching { store.initialPageIndex(null, empty, 0) }.isFailure)
    }

    @Test fun disabledSourceCannotWriteBooksAndRemovalClearsShelf() {
        val store = MangaWorkshopRegistry(directory.root)
        val active = store.setEnabled(store.create(raw, ""), true)
        store.saveBook(active, book)
        val inactive = store.setEnabled(active, false)
        assertTrue(runCatching { store.saveBook(active, book) }.isFailure)
        assertTrue(runCatching { store.saveBook(inactive, book) }.isFailure)
        assertEquals(1, store.books(inactive).size)
        store.remove(inactive)
        val replacement = store.create(raw, "")
        assertTrue(store.books(replacement).isEmpty())
    }

    @Test fun crossOriginBooksAndUnapprovedImageCheckpointsAreRejected() {
        val store = MangaWorkshopRegistry(directory.root)
        val active = store.setEnabled(store.create(raw, ""), true)
        assertTrue(runCatching { store.saveBook(active, book.copy(url = "https://other.example/book")) }.isFailure)
        val saved = store.saveBook(active, book)
        val bad = MangaWorkshopOnline.Chapter(active.source(), chapterUrl, null,
            listOf("https://other.example/image.jpg"))
        assertTrue(runCatching { store.checkpoint(active, saved, bad, 0) }.isFailure)
        assertNull(store.books(active).single().pageUrl)
    }
}
