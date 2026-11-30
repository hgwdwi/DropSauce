package org.koitharu.kotatsu.local.ui

import android.content.res.Configuration
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.R
import java.util.Locale

/** Widget-level instrumentation; does not launch the library or assert imported data. */
@RunWith(AndroidJUnit4::class)
class LocalShelfSelectorTest {

    @Test
    fun userClicksSelectExactlyOneShelf() = withSelector(Locale.ENGLISH) { group ->
        group.check(R.id.shelfAll) // Same initial selection as LocalListFragment.
        assertEquals(listOf(R.id.shelfAll), group.checkedButtonIds)
        button(group, R.id.shelfComics).performClick()
        assertEquals(listOf(R.id.shelfComics), group.checkedButtonIds)
        button(group, R.id.shelfNovels).performClick()
        assertEquals(listOf(R.id.shelfNovels), group.checkedButtonIds)
        button(group, R.id.shelfAll).performClick()
        assertEquals(listOf(R.id.shelfAll), group.checkedButtonIds)
    }

    @Test
    fun clickingSelectedShelfCannotClearSelection() = withSelector(Locale.ENGLISH) { group ->
        group.check(R.id.shelfNovels)
        button(group, R.id.shelfNovels).performClick()
        assertEquals(listOf(R.id.shelfNovels), group.checkedButtonIds)
        assertTrue(button(group, R.id.shelfNovels).isChecked)
    }

    @Test
    fun switchingShelvesNotifiesOnlyNewCheckedIdWhenFiltered() = withSelector(Locale.ENGLISH) { group ->
        group.check(R.id.shelfAll)
        val selected = mutableListOf<Int>()
        group.addOnButtonCheckedListener { _, id, isChecked ->
            if (isChecked) selected.add(id)
        }
        button(group, R.id.shelfComics).performClick()
        button(group, R.id.shelfNovels).performClick()
        button(group, R.id.shelfAll).performClick()
        assertEquals(listOf(R.id.shelfComics, R.id.shelfNovels, R.id.shelfAll), selected)
    }

    @Test
    fun englishLabels() = withSelector(Locale.ENGLISH) { group ->
        assertLabels(group, listOf("All", "Comics", "Novels"))
    }

    @Test
    fun simplifiedChineseLabels() = withSelector(Locale.SIMPLIFIED_CHINESE) { group ->
        assertLabels(group, listOf("全部", "漫画", "小说"))
    }

    private fun assertLabels(group: MaterialButtonToggleGroup, expected: List<String>) {
        assertEquals(3, group.childCount)
        assertEquals(expected, listOf(R.id.shelfAll, R.id.shelfComics, R.id.shelfNovels)
            .map { button(group, it).text.toString() })
    }

    private fun button(group: MaterialButtonToggleGroup, id: Int): MaterialButton =
        checkNotNull(group.findViewById<MaterialButton>(id))

    private fun withSelector(locale: Locale, block: (MaterialButtonToggleGroup) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var result: Result<Unit>? = null
        instrumentation.runOnMainSync {
            result = runCatching {
                val target = instrumentation.targetContext
                val config = Configuration(target.resources.configuration).apply { setLocale(locale) }
                val localized = target.createConfigurationContext(config)
                val themed = ContextThemeWrapper(localized, R.style.Theme_Kotatsu)
                val group = LayoutInflater.from(themed)
                    .inflate(R.layout.view_local_shelf_selector, null, false) as MaterialButtonToggleGroup
                block(group)
            }
        }
        checkNotNull(result).getOrThrow()
    }
}
