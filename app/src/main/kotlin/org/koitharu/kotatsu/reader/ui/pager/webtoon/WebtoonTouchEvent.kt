package org.koitharu.kotatsu.reader.ui.pager.webtoon

import android.view.MotionEvent

/** Dispatch a translated copy so gesture detectors and upstream parents retain original coordinates. */
internal fun MotionEvent.dispatchOffsetCopy(
	offsetX: Float,
	offsetY: Float,
	dispatch: (MotionEvent) -> Boolean,
): Boolean {
	val copy = MotionEvent.obtain(this)
	return try {
		copy.offsetLocation(offsetX, offsetY)
		dispatch(copy)
	} finally {
		copy.recycle()
	}
}
