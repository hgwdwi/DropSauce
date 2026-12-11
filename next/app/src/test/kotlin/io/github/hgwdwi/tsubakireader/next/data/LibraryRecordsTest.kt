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
        val a = LibraryWork.create(
            "MANGA", "a", "A", "/1", "Z", null,
            author = "椿作者", artist = "椿画师", genres = listOf("动作"),
            alternativeTitles = listOf("别名")
        ).copy(favorite = true, category = "Japan", lastReadAt = 100)
        val b = LibraryWork.create("NOVEL", "b", "B", "/1", "A", null).copy(lastReadAt = 200)
        assertEquals(listOf(b, a), filterLibrary(listOf(a,b), LibraryFilter.ALL, LibrarySort.RECENT, "", null))
        assertEquals(listOf(a), filterLibrary(listOf(a,b), LibraryFilter.FAVORITES, LibrarySort.TITLE, "", "Japan"))
        assertEquals(listOf(b), filterLibrary(listOf(a,b), LibraryFilter.NOVELS, LibrarySort.TITLE, "A", null))
        assertEquals(listOf(a), filterLibrary(listOf(a,b), LibraryFilter.ALL, LibrarySort.TITLE, "椿作者", null))
        assertEquals(listOf(a), filterLibrary(listOf(a,b), LibraryFilter.ALL, LibrarySort.TITLE, "动作", null))
        assertEquals(listOf(a), filterLibrary(listOf(a,b), LibraryFilter.ALL, LibrarySort.TITLE, "别名", null))
        assertEquals(chapterFingerprint(listOf("/1","/2")), chapterFingerprint(listOf("/2","/1","/1")))
        assertNotEquals(chapterFingerprint(listOf("/1","/2")), chapterFingerprint(listOf("/1","/3")))
    }

    @Test fun mangaMetadataIsBoundedAndStoredWithoutChangingWorkIdentity() {
        val plain = LibraryWork.create("MANGA", "source", "Source", "/manga/1", "Title", null)
        val enriched = LibraryWork.create(
            "MANGA", "source", "Source", "/manga/1", "Title", "https://cdn.example/cover.jpg",
            author = "作者", artist = "画师", genres = listOf("动作", "奇幻"),
            description = "作品简介", publicationStatus = "连载中",
            alternativeTitles = listOf("别名一", "别名二")
        )
        assertEquals(plain.id, enriched.id)
        assertEquals("作者", enriched.author)
        assertEquals("画师", enriched.artist)
        assertEquals("动作、奇幻", enriched.genresText)
        assertEquals("作品简介", enriched.description)
        assertEquals("连载中", enriched.publicationStatus)
        assertEquals("别名一、别名二", enriched.alternativeTitlesText)
    }
}
