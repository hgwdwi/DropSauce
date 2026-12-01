package org.koitharu.kotatsu.reader.ui.pager

import android.content.ComponentCallbacks2
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PageMemoryTrimPolicyTest {

	@Test
	fun ignoresLevelsBelowRunningLow() {
		assertFalse(PageMemoryTrimPolicy.shouldRecycle(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, false))
		assertFalse(PageMemoryTrimPolicy.shouldRecycle(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW - 1, true))
	}

	@Test
	fun releasesOffScreenPagesWhenMemoryIsLow() {
		assertTrue(PageMemoryTrimPolicy.shouldRecycle(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, false))
		assertTrue(PageMemoryTrimPolicy.shouldRecycle(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, false))
	}

	@Test
	fun keepsActivePageWhileReaderIsVisible() {
		assertFalse(PageMemoryTrimPolicy.shouldRecycle(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, true))
		assertFalse(PageMemoryTrimPolicy.shouldRecycle(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, true))
	}

	@Test
	fun releasesActivePageWhenUiIsHidden() {
		assertTrue(PageMemoryTrimPolicy.shouldRecycle(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, true))
		assertTrue(PageMemoryTrimPolicy.shouldRecycle(ComponentCallbacks2.TRIM_MEMORY_COMPLETE, true))
	}
}
