package io.github.hgwdwi.tsubakireader.next

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.platform.testTag
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import io.github.hgwdwi.tsubakireader.next.source.MangaDiscoveryMode
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceFilterDescriptor
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceFilterKind

@RunWith(AndroidJUnit4::class)
class MangaDiscoveryControlsUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun discoveryModeSelectorSwitchesBetweenSearchPopularAndLatest() {
        composeRule.setContent {
            var mode by remember { mutableStateOf(MangaDiscoveryMode.SEARCH) }
            MaterialTheme {
                Column {
                    MangaDiscoveryModeSelector(mode = mode, onModeChange = { mode = it })
                    androidx.compose.material3.Text(mode.name, modifier = androidx.compose.ui.Modifier.testTag("selected-mode"))
                }
            }
        }

        composeRule.onNodeWithTag("manga-discovery-popular").performClick()
        composeRule.onNodeWithText("POPULAR").assertIsDisplayed()
        composeRule.onNodeWithTag("manga-discovery-latest").performClick()
        composeRule.onNodeWithText("LATEST").assertIsDisplayed()
        composeRule.onNodeWithTag("manga-discovery-search").performClick()
        composeRule.onNodeWithText("SEARCH").assertIsDisplayed()
    }

    @Test
    fun mangaDetailPanelShowsMetadataAndFavoriteAction() {
        var favoriteChanged = false
        composeRule.setContent {
            MaterialTheme {
                MangaDetailPanel(
                    detail = io.github.hgwdwi.tsubakireader.next.source.MangaDetail(
                        sourceId = "fixture", title = "测试漫画",
                        description = "一部测试作品", coverUrl = null,
                        chapterIndexUrl = "https://example.invalid/manga/1",
                        author = "作者甲", artist = "画师乙",
                        genres = listOf("动作", "奇幻"), status = "连载中",
                        alternativeTitles = listOf("别名甲")
                    ),
                    isFavorite = false,
                    onFavorite = { favoriteChanged = true }
                )
            }
        }
        composeRule.onNodeWithTag("manga-detail-title").assertIsDisplayed()
        composeRule.onNodeWithTag("manga-detail-author").assertIsDisplayed()
        composeRule.onNodeWithTag("manga-detail-artist").assertIsDisplayed()
        composeRule.onNodeWithTag("manga-detail-status").assertIsDisplayed()
        composeRule.onNodeWithTag("manga-detail-genres").assertIsDisplayed()
        composeRule.onNodeWithTag("manga-detail-alternative-titles").assertIsDisplayed()
        composeRule.onNodeWithText("测试漫画").assertIsDisplayed()
        composeRule.onNodeWithTag("manga-detail-favorite").performClick()
        assertEquals(true, favoriteChanged)
    }

    @Test
    fun filterDialogUpdatesSelectCheckboxAndTriStateValues() {
        val filters = listOf(
            MangaSourceFilterDescriptor(0, "分类", MangaSourceFilterKind.SELECT, listOf("全部", "动作"), "0"),
            MangaSourceFilterDescriptor(1, "已完结", MangaSourceFilterKind.CHECKBOX, initialValue = "false"),
            MangaSourceFilterDescriptor(2, "标签", MangaSourceFilterKind.TRISTATE, listOf("不限", "包含", "排除"), "0")
        )
        composeRule.setContent {
            var values by remember { mutableStateOf(filters.associate { it.index to it.initialValue }) }
            MaterialTheme {
                MangaSourceFilterDialog(
                    filters = filters,
                    values = values,
                    onValueChange = { index, value -> values = values + (index to value) },
                    onReset = { values = filters.associate { it.index to it.initialValue } },
                    onDismiss = {},
                    onApply = {}
                )
                androidx.compose.material3.Text(
                    values.toSortedMap().values.joinToString("|"),
                    modifier = androidx.compose.ui.Modifier.testTag("filter-values")
                )
            }
        }

        composeRule.onNodeWithTag("manga-filter-select-0").performClick()
        composeRule.onNodeWithText("动作").performClick()
        composeRule.onNodeWithTag("manga-filter-checkbox-1").performClick()
        composeRule.onNodeWithTag("manga-filter-tristate-2").performClick()
        composeRule.onNodeWithText("1|true|1").assertIsDisplayed()
    }
}
