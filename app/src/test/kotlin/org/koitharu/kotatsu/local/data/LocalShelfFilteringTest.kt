package org.koitharu.kotatsu.local.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LocalShelfFilteringTest {

    private data class Entry(val id: Int, val file: File?)

    private val entries = listOf(
        Entry(5, File("b.cbz")),
        Entry(2, File("a.epub")),
        Entry(9, null),
        Entry(1, File("c.pdf")),
        Entry(8, File("d.EPUB")),
        Entry(3, File("readme.txt")),
    )

    private fun ids(shelf: LocalShelf) =
        LocalShelfClassifier.filter(entries, shelf) { it.file }.map { it.id }

    @Test
    fun allReturnsOriginalCollectionWithoutResolvingFiles() {
        assertSame(entries, LocalShelfClassifier.filter(entries, LocalShelf.ALL) {
            error("All shelf must not resolve files")
        })
    }

    @Test
    fun filtersPreserveExistingSortOrder() {
        assertEquals(listOf(5, 1), ids(LocalShelf.COMICS))
        assertEquals(listOf(2, 8), ids(LocalShelf.NOVELS))
    }

    @Test
    fun repeatedSwitchesDoNotMutateSourceOrLeakPreviousResults() {
        repeat(100) {
            assertEquals(listOf(2, 8), ids(LocalShelf.NOVELS))
            assertEquals(listOf(5, 1), ids(LocalShelf.COMICS))
            assertEquals(listOf(5, 2, 9, 1, 8, 3), ids(LocalShelf.ALL))
        }
    }

    @Test
    fun unmatchedAndEmptyInputsReturnEmpty() {
        assertEquals(emptyList<Entry>(), LocalShelfClassifier.filter(entries.filter { it.file == null }, LocalShelf.COMICS) { it.file })
        assertEquals(emptyList<Entry>(), LocalShelfClassifier.filter(emptyList<Entry>(), LocalShelf.NOVELS) { it.file })
    }

    @Test
    fun tenThousandEntriesResolveAtMostOncePerEntryPerFilteredPass() {
        val items = List(10_000) { i ->
            Entry(i, File(if (i % 2 == 0) "item$i.cbz" else "item$i.epub"))
        }
        var calls = 0
        val result = LocalShelfClassifier.filter(items, LocalShelf.NOVELS) {
            calls++
            it.file
        }
        assertEquals(10_000, calls)
        assertEquals((1 until 10_000 step 2).toList(), result.map { it.id })
    }
}
