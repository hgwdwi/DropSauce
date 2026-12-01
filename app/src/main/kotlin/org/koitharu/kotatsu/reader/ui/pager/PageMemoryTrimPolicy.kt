package org.koitharu.kotatsu.reader.ui.pager

import android.content.ComponentCallbacks2

/** Avoid evicting the active page while the reader is visible; release off-screen pages under pressure. */
internal object PageMemoryTrimPolicy {

	fun shouldRecycle(level: Int, isActivePage: Boolean): Boolean =
		level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW &&
			(!isActivePage || level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
}
