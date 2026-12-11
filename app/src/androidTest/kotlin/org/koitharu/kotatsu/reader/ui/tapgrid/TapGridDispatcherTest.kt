package org.koitharu.kotatsu.reader.ui.tapgrid

import android.os.SystemClock
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.reader.domain.TapGridArea

@RunWith(AndroidJUnit4::class)
class TapGridDispatcherTest {

	private val instrumentation
		get() = InstrumentationRegistry.getInstrumentation()

	private val context
		get() = instrumentation.targetContext

	@Test
	fun tapCoordinatesMapToAllNineReaderZones() {
		instrumentation.runOnMainSync {
			val cases = listOf(
				Triple(30f, 30f, TapGridArea.TOP_LEFT),
				Triple(150f, 30f, TapGridArea.TOP_CENTER),
				Triple(270f, 30f, TapGridArea.TOP_RIGHT),
				Triple(30f, 300f, TapGridArea.CENTER_LEFT),
				Triple(150f, 300f, TapGridArea.CENTER),
				Triple(270f, 300f, TapGridArea.CENTER_RIGHT),
				Triple(30f, 570f, TapGridArea.BOTTOM_LEFT),
				Triple(150f, 570f, TapGridArea.BOTTOM_CENTER),
				Triple(270f, 570f, TapGridArea.BOTTOM_RIGHT),
			)

			cases.forEach { (x, y, expectedArea) ->
				val root = View(context).apply { layout(0, 0, 300, 600) }
				val listener = RecordingListener()
				val dispatcher = TapGridDispatcher(root, listener)

				val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, x, y, 0)
				val tap = MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_UP, x, y, 0)
				try {
					dispatcher.dispatchTouchEvent(down)
					assertTrue(dispatcher.onSingleTapConfirmed(tap))
				} finally {
					down.recycle()
					tap.recycle()
				}

				assertEquals("Wrong reader tap zone for ($x, $y)", expectedArea, listener.lastArea)
				assertEquals(1, listener.gridTapCount)
				assertEquals(x / 300f, listener.lastHorizontalFraction, 0.001f)
			}
		}
	}

	@Test
	fun pageContentTapTakesPriorityOverReaderTapZones() {
		instrumentation.runOnMainSync {
			val root = View(context).apply { layout(0, 0, 300, 600) }
			val listener = RecordingListener(contentTap = true)
			val dispatcher = TapGridDispatcher(root, listener)
			val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 150f, 300f, 0)
			val tap = MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_UP, 150f, 300f, 0)
			try {
				dispatcher.dispatchTouchEvent(down)
				assertTrue(dispatcher.onSingleTapConfirmed(tap))
			} finally {
				down.recycle()
				tap.recycle()
			}

			assertEquals(1, listener.contentTapCount)
			assertEquals(0, listener.gridTapCount)
		}
	}

	@Test
	fun touchRejectedByReaderIsNotDispatchedToTapZones() {
		instrumentation.runOnMainSync {
			val root = View(context).apply { layout(0, 0, 300, 600) }
			val listener = RecordingListener(processTouch = false)
			val dispatcher = TapGridDispatcher(root, listener)
			val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 150f, 300f, 0)
			val tap = MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_UP, 150f, 300f, 0)
			try {
				dispatcher.dispatchTouchEvent(down)
				assertTrue(dispatcher.onSingleTapConfirmed(tap))
			} finally {
				down.recycle()
				tap.recycle()
			}

			assertEquals(0, listener.gridTapCount)
		}
	}

	@Test
	fun zeroSizedReaderViewDoesNotDispatchAnInvalidTapZone() {
		instrumentation.runOnMainSync {
			val root = View(context)
			val listener = RecordingListener()
			val dispatcher = TapGridDispatcher(root, listener)
			val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 10f, 10f, 0)
			val tap = MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_UP, 10f, 10f, 0)
			try {
				dispatcher.dispatchTouchEvent(down)
				assertFalse(dispatcher.onSingleTapConfirmed(tap))
			} finally {
				down.recycle()
				tap.recycle()
			}

			assertEquals(0, listener.gridTapCount)
		}
	}

	@Test
	fun longPressOnReaderZoneIsForwardedToGridListener() {
		instrumentation.runOnMainSync {
			val root = View(context).apply { layout(0, 0, 300, 600) }
			val listener = RecordingListener()
			val dispatcher = TapGridDispatcher(root, listener)
			val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 270f, 30f, 0)
			val press = MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_MOVE, 270f, 30f, 0)
			try {
				dispatcher.dispatchTouchEvent(down)
				dispatcher.onLongPress(press)
			} finally {
				down.recycle()
				press.recycle()
			}

			assertEquals(TapGridArea.TOP_RIGHT, listener.lastLongArea)
			assertEquals(1, listener.gridLongTouchCount)
			// The page callback is queried first and returns false, so the grid receives the long press.
			assertEquals(1, listener.contentLongPressCount)
		}
	}

	@Test
	fun pageContentLongPressTakesPriorityOverReaderTapZones() {
		instrumentation.runOnMainSync {
			val root = View(context).apply { layout(0, 0, 300, 600) }
			val listener = RecordingListener(contentLongPress = true)
			val dispatcher = TapGridDispatcher(root, listener)
			val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 150f, 300f, 0)
			val press = MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_MOVE, 150f, 300f, 0)
			try {
				dispatcher.dispatchTouchEvent(down)
				dispatcher.onLongPress(press)
			} finally {
				down.recycle()
				press.recycle()
			}

			assertEquals(1, listener.contentLongPressCount)
			assertEquals(0, listener.gridLongTouchCount)
		}
	}

	@Test
	fun doubleTapCallbackSuppressesFollowingSingleTapDispatch() {
		instrumentation.runOnMainSync {
			val root = View(context).apply { layout(0, 0, 300, 600) }
			val listener = RecordingListener()
			val dispatcher = TapGridDispatcher(root, listener)
			val down = MotionEvent.obtain(0L, 0L, MotionEvent.ACTION_DOWN, 150f, 300f, 0)
			val tap = MotionEvent.obtain(0L, 1L, MotionEvent.ACTION_UP, 150f, 300f, 0)
			try {
				dispatcher.dispatchTouchEvent(down)
				dispatcher.onDoubleTapEvent(tap)
				assertTrue(dispatcher.onSingleTapConfirmed(tap))
			} finally {
				down.recycle()
				tap.recycle()
			}

			assertEquals(0, listener.gridTapCount)
			assertEquals(0, listener.contentTapCount)
		}
	}



	@Test
	fun gestureDetectorConfirmsSingleTapFromRealMotionEvents() {
		val listener = RecordingListener()
		lateinit var dispatcher: TapGridDispatcher
		instrumentation.runOnMainSync {
			val root = View(context).apply { layout(0, 0, 300, 600) }
			dispatcher = TapGridDispatcher(root, listener)
		}
		dispatchTap(dispatcher, 30f, 30f)
		SystemClock.sleep((ViewConfiguration.getDoubleTapTimeout() + 100).toLong())
		instrumentation.waitForIdleSync()
		assertEquals(TapGridArea.TOP_LEFT, listener.lastArea)
		assertEquals(1, listener.gridTapCount)
	}

	@Test
	fun gestureDetectorSuppressesSingleTapWhenTwoRealTapsFormDoubleTap() {
		val listener = RecordingListener()
		lateinit var dispatcher: TapGridDispatcher
		instrumentation.runOnMainSync {
			val root = View(context).apply { layout(0, 0, 300, 600) }
			dispatcher = TapGridDispatcher(root, listener)
		}
		dispatchTap(dispatcher, 150f, 300f)
		SystemClock.sleep(60)
		dispatchTap(dispatcher, 150f, 300f)
		SystemClock.sleep((ViewConfiguration.getDoubleTapTimeout() + 100).toLong())
		instrumentation.waitForIdleSync()
		assertEquals(0, listener.gridTapCount)
		assertEquals(0, listener.contentTapCount)
	}

	@Test
	fun gestureDetectorRecognizesRealLongPressWithoutDispatchingTap() {
		val listener = RecordingListener()
		lateinit var dispatcher: TapGridDispatcher
		val downTime = SystemClock.uptimeMillis()
		instrumentation.runOnMainSync {
			val root = View(context).apply { layout(0, 0, 300, 600) }
			dispatcher = TapGridDispatcher(root, listener)
			dispatchMotionEvent(dispatcher, MotionEvent.ACTION_DOWN, downTime, 270f, 30f)
		}
		SystemClock.sleep((ViewConfiguration.getTapTimeout() + ViewConfiguration.getLongPressTimeout() + 150).toLong())
		instrumentation.waitForIdleSync()
		assertEquals(TapGridArea.TOP_RIGHT, listener.lastLongArea)
		assertEquals(1, listener.gridLongTouchCount)
		instrumentation.runOnMainSync {
			dispatchMotionEvent(dispatcher, MotionEvent.ACTION_UP, downTime, 270f, 30f)
		}
		assertEquals(0, listener.gridTapCount)
	}

	private fun dispatchTap(dispatcher: TapGridDispatcher, x: Float, y: Float) {
		val downTime = SystemClock.uptimeMillis()
		instrumentation.runOnMainSync {
			dispatchMotionEvent(dispatcher, MotionEvent.ACTION_DOWN, downTime, x, y)
		}
		SystemClock.sleep(40)
		instrumentation.runOnMainSync {
			dispatchMotionEvent(dispatcher, MotionEvent.ACTION_UP, downTime, x, y)
		}
	}

	private fun dispatchMotionEvent(
		dispatcher: TapGridDispatcher,
		action: Int,
		downTime: Long,
		x: Float,
		y: Float,
	) {
		val event = MotionEvent.obtain(
			downTime,
			SystemClock.uptimeMillis(),
			action,
			x,
			y,
			0,
		)
		try {
			dispatcher.dispatchTouchEvent(event)
		} finally {
			event.recycle()
		}
	}

	private class RecordingListener(
		private val processTouch: Boolean = true,
		private val contentTap: Boolean = false,
		private val contentLongPress: Boolean = false,
		private val gridLongTouchHandled: Boolean = false,
	) : TapGridDispatcher.OnGridTouchListener {

		var lastArea: TapGridArea? = null
		var lastHorizontalFraction = -1f
		var gridTapCount = 0
		var contentTapCount = 0
		var lastLongArea: TapGridArea? = null
		var gridLongTouchCount = 0
		var contentLongPressCount = 0

		override fun onGridTouch(area: TapGridArea, horizontalFraction: Float): Boolean {
			lastArea = area
			lastHorizontalFraction = horizontalFraction
			gridTapCount++
			return true
		}

		override fun onGridLongTouch(area: TapGridArea): Boolean {
			lastLongArea = area
			gridLongTouchCount++
			return gridLongTouchHandled
		}

		override fun onProcessTouch(rawX: Int, rawY: Int): Boolean = processTouch

		override fun onContentTap(rawX: Float, rawY: Float): Boolean {
			contentTapCount++
			return contentTap
		}

		override fun onContentLongPress(rawX: Float, rawY: Float): Boolean {
			contentLongPressCount++
			return contentLongPress
		}
	}
}
