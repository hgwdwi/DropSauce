package org.koitharu.kotatsu.reader.ui.pager.vm

import okio.IOException

/** Resume retries are reserved for transient page-download I/O failures, never source or decode errors. */
internal object PageRetryPolicy {

	fun canRetryOnResume(error: Throwable, isResolvable: Boolean): Boolean =
		error is IOException && !isResolvable
}
