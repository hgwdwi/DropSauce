package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelVolumeDirectoryTest {
    private val chapters = listOf(null, "第一卷", "第一卷", "第二卷", "第一卷", null)
        .mapIndexed { index, title -> LegadoCssReader.Chapter("Chapter $index",
            "https://example.com/$index", volumeTitle = title) }
    private val groups = OnlineNovelVolumeDirectory.groups(chapters)
    private fun rows(collapsed: Set<Int> = emptySet(), searching: Boolean = false,
                     matches: List<Int> = chapters.indices.toList()) =
        OnlineNovelVolumeDirectory.rows(groups, matches, collapsed, searching)
    private fun indices(rows: List<OnlineNovelVolumeDirectory.Row>) =
        rows.filterIsInstance<OnlineNovelVolumeDirectory.Row.Chapter>().map { it.index }

    @Test fun repeatedVolumeNamesRemainDistinctAndUnlabeledChaptersRemainVisible() {
        assertEquals(listOf(0, 1, 3, 4, 5), groups.map { it.start })
        val result = rows(setOf(1))
        assertEquals(listOf(0, 3, 4, 5), indices(result))
        assertEquals(result.size, result.map { it.key }.toSet().size)
    }

    @Test fun searchTemporarilyExpandsMatchesWithoutRenumbering() {
        assertEquals(listOf(2, 4), indices(rows(setOf(1, 4), true, listOf(2, 4))))
        assertTrue(rows(setOf(1, 4), false, listOf(2, 4)).all {
            it is OnlineNovelVolumeDirectory.Row.Header && !it.expanded && it.count == 1
        })
    }

    @Test fun currentChapterScrollUsesRealIndexOrCollapsedHeader() {
        val expanded = rows()
        val collapsed = rows(setOf(1))
        assertEquals(OnlineNovelVolumeDirectory.Row.Chapter(2),
            expanded[OnlineNovelVolumeDirectory.initialIndex(expanded, 2)])
        assertEquals(1, (collapsed[OnlineNovelVolumeDirectory.initialIndex(collapsed, 2)]
            as OnlineNovelVolumeDirectory.Row.Header).start)
        assertEquals(0, OnlineNovelVolumeDirectory.initialIndex(emptyList(), 2))
    }

    @Test fun oldCacheWithoutVolumeRemainsFlat() {
        val flat = OnlineNovelVolumeDirectory.groups(chapters.map { it.copy(volumeTitle = null) })
        assertEquals(chapters.indices.toList(), indices(OnlineNovelVolumeDirectory.rows(flat,
            chapters.indices.toList(), setOf(0), false)))
    }
}
