package io.github.hgwdwi.tsubakireader.next.data

import org.junit.Assert.*
import org.junit.Test

class LibraryRecordsTest {
    @Test fun sourceAndFamilyIdentityIsIndependent() {
        fun row(family: String, source: String) = LibraryWork.create(family, source, source, "/book", "Same title", null)
        assertNotEquals(row("NOVEL", "a").id, row("MANGA", "a").id)
        assertNotEquals(row("MANGA", "a").id, row("MANGA", "b").id)
        assertEquals(row("MANGA", "a").id, row("MANGA", "a").id)
    }
    @Test fun filterAndSortAndDirectoryFingerprint() {
        val a = LibraryWork.create("MANGA", "a", "A", "/1", "Z", null).copy(favorite = true, category = "Japan", lastReadAt = 100)
        val b = LibraryWork.create("NOVEL", "b", "B", "/1", "A", null).copy(lastReadAt = 200)
        assertEquals(listOf(b, a), filterLibrary(listOf(a,b), LibraryFilter.ALL, LibrarySort.RECENT, "", null))
        assertEquals(listOf(a), filterLibrary(listOf(a,b), LibraryFilter.FAVORITES, LibrarySort.TITLE, "", "Japan"))
        assertEquals(listOf(b), filterLibrary(listOf(a,b), LibraryFilter.NOVELS, LibrarySort.TITLE, "A", null))
        assertEquals(chapterFingerprint(listOf("/1","/2")), chapterFingerprint(listOf("/2","/1","/1")))
        assertNotEquals(chapterFingerprint(listOf("/1","/2")), chapterFingerprint(listOf("/1","/3")))
    }
}
