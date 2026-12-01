package org.koitharu.kotatsu.reader.ui.pager.webtoon

import android.content.Context
import android.view.MotionEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WebtoonTouchEventTest {

	@Test
	fun offsetDispatchDoesNotMutateOriginalEventCoordinates() {
		val event = MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_MOVE, 12f, 34f, 0)
		try {
			var childX = 0f
			var childY = 0f
			assertTrue(event.dispatchOffsetCopy(5f, -3f) { copy ->
				childX = copy.x
				childY = copy.y
				true
			})
			assertEquals(17f, childX, 0f)
			assertEquals(31f, childY, 0f)
			assertEquals(12f, event.x, 0f)
			assertEquals(34f, event.y, 0f)
		} finally {
			event.recycle()
		}
	}

	@Test
	fun nestedPreScrollClearsReusedWindowOffsetWhenNoPagesAreAttached() {
		val context = ApplicationProvider.getApplicationContext<Context>()
		val recyclerView = WebtoonRecyclerView(context)
		val consumed = intArrayOf(9, 9)
		val offsetInWindow = intArrayOf(17, 23)

		recyclerView.dispatchNestedPreScroll(0, 0, consumed, offsetInWindow)

		assertEquals(0, consumed[0])
		assertEquals(0, consumed[1])
		assertEquals(0, offsetInWindow[0])
		assertEquals(0, offsetInWindow[1])
	}

	@Test
	fun originalEventRemainsUnchangedWhenChildDispatchThrows() {
		val event = MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_DOWN, 7f, 9f, 0)
		try {
			try {
				event.dispatchOffsetCopy(20f, 30f) { throw IllegalStateException("dispatch failed") }
			} catch (_: IllegalStateException) {
				// expected
			}
			assertEquals(7f, event.x, 0f)
			assertEquals(9f, event.y, 0f)
		} finally {
			event.recycle()
		}
	}
}
