package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineNovelChapterMatchTest {
    private val rows = listOf(
        LegadoCssReader.Chapter("序章", "https://example.com/a", volumeTitle = "第一卷"),
        LegadoCssReader.Chapter("ＡＢＣ 第一章", "https://example.com/b", volumeTitle = "第一卷"),
        LegadoCssReader.Chapter("序章", "https://example.com/c", volumeTitle = "第二卷")
    )
    @Test fun uniqueTitleNormalizesWithoutRenumbering() {
        assertEquals(OnlineNovelChapterMatch.Result.Unique(1, 3, rows[1].title),
            OnlineNovelChapterMatch.match("abc 第一章", null, rows))
    }
    @Test fun repeatedTitlesRequireVolumeEvidence() {
        assertEquals(OnlineNovelChapterMatch.Result.Ambiguous, OnlineNovelChapterMatch.match("序章", null, rows))
        assertEquals(OnlineNovelChapterMatch.Result.Unique(2, 3, "序章"),
            OnlineNovelChapterMatch.match("序章", "第二卷", rows))
        assertEquals(OnlineNovelChapterMatch.Result.NoMatch, OnlineNovelChapterMatch.match("序章", "第三卷", rows))
    }
    @Test fun noOrdinalFallbackOrFabricatedMatch() {
        assertEquals(OnlineNovelChapterMatch.Result.NoMatch, OnlineNovelChapterMatch.match("第三章", null, rows))
        assertEquals(OnlineNovelChapterMatch.Result.NoMatch, OnlineNovelChapterMatch.match("", null, rows))
    }
}
