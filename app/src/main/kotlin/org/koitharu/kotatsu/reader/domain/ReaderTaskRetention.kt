package org.koitharu.kotatsu.reader.domain

/** Only drop terminal tasks outside the current working set. This never removes disk files. */
internal fun shouldForgetPageTask(completed: Boolean, shown: Boolean, retained: Boolean): Boolean =
	completed && !shown && !retained
