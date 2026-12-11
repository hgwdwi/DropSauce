package io.github.hgwdwi.tsubakireader.next

import io.github.hgwdwi.tsubakireader.next.data.MangaChapterProgress
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import org.junit.Assert.assertEquals
import org.junit.Test

class MangaChapterListFilterTest {
    @Test
    fun searchMatchesChapterTitleNumberAndScanlator() {
        val chapters = listOf(
            MangaChapter("序章", "/0", 0),
            MangaChapter("第七话 雨夜", "/7", 1, chapterNumber = 7f, scanlator = "青空汉化组"),
            MangaChapter("番外", "/x", 2, locked = true)
        )
        val empty = emptyMap<String, MangaChapterProgress>()
        assertEquals(listOf(chapters[1]), filterMangaChapters(chapters, empty, "第七话", MangaChapterReadFilter.ALL))
        assertEquals(listOf(chapters[1]), filterMangaChapters(chapters, empty, "7.0", MangaChapterReadFilter.ALL))
        assertEquals(listOf(chapters[1]), filterMangaChapters(chapters, empty, "青空汉化组", MangaChapterReadFilter.ALL))
        assertEquals(listOf(chapters[2]), filterMangaChapters(chapters, empty, "锁定", MangaChapterReadFilter.ALL))
    }

    @Test
    fun filtersByUnreadInProgressAndCompletedStates() {
        val chapters = listOf(
            MangaChapter("未读", "/unread", 0),
            MangaChapter("阅读中", "/reading", 1),
            MangaChapter("已读", "/done", 2),
            MangaChapter("手动重置", "/reset", 3)
        )
        val progress = mapOf(
            "/reading" to MangaChapterProgress("work", "/reading", "阅读中", 2, 8, 200L, false),
            "/done" to MangaChapterProgress("work", "/done", "已读", 7, 8, 300L, true),
            "/reset" to MangaChapterProgress("work", "/reset", "手动重置", 0, 0, 400L, false)
        )
        assertEquals(
            listOf(chapters[0], chapters[3]),
            filterMangaChapters(chapters, progress, "", MangaChapterReadFilter.UNREAD)
        )
        assertEquals(listOf(chapters[1]), filterMangaChapters(chapters, progress, "", MangaChapterReadFilter.IN_PROGRESS))
        assertEquals(listOf(chapters[2]), filterMangaChapters(chapters, progress, "", MangaChapterReadFilter.COMPLETED))
        assertEquals(
            mapOf(
                MangaChapterReadFilter.ALL to 4,
                MangaChapterReadFilter.UNREAD to 2,
                MangaChapterReadFilter.IN_PROGRESS to 1,
                MangaChapterReadFilter.COMPLETED to 1
            ),
            countMangaChapterReadFilters(chapters, progress)
        )
    }
}
