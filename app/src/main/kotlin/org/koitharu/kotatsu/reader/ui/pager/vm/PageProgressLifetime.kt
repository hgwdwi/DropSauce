package org.koitharu.kotatsu.reader.ui.pager.vm

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withContext

/** The progress flow can outlive the result. Stop its collector on success, failure and cancellation. */
internal suspend fun <T> Deferred<T>.awaitAndStopProgress(observer: Job): T = try {
	await()
} finally {
	withContext(NonCancellable) {
		observer.cancelAndJoin()
	}
}
