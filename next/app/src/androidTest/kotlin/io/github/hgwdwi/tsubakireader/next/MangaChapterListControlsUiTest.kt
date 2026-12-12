package io.github.hgwdwi.tsubakireader.next

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaChapterListControlsUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun searchAndReadStateFiltersExposeCountsAndUpdateSelection() {
        var selected = MangaChapterReadFilter.ALL
        var query = ""
        val counts = mapOf(
            MangaChapterReadFilter.ALL to 8,
            MangaChapterReadFilter.UNREAD to 3,
            MangaChapterReadFilter.IN_PROGRESS to 2,
            MangaChapterReadFilter.COMPLETED to 3
        )
        composeRule.setContent {
            var currentFilter by remember { mutableStateOf(MangaChapterReadFilter.ALL) }
            var currentQuery by remember { mutableStateOf("") }
            MaterialTheme {
                MangaChapterListControls(
                    query = currentQuery,
                    onQueryChange = { currentQuery = it; query = it },
                    selectedFilter = currentFilter,
                    onFilterChange = { currentFilter = it; selected = it },
                    counts = counts,
                    totalCount = 8,
                    visibleCount = if (currentQuery.isBlank()) counts[currentFilter] ?: 0 else 1
                )
            }
        }

        composeRule.onNodeWithTag("manga-chapter-filter-completed").performClick()
        composeRule.onNodeWithTag("manga-chapter-filter-completed").assertIsSelected()
        composeRule.runOnIdle { assertEquals(MangaChapterReadFilter.COMPLETED, selected) }

        composeRule.onNodeWithTag("manga-chapter-search").performTextInput("第七话")
        composeRule.runOnIdle { assertEquals("第七话", query) }
        composeRule.onNodeWithTag("manga-chapter-visible-count").assertExists().assertTextContains("显示 1 / 8 章")
    }
}
