package org.koitharu.kotatsu.reader.ui.pager.vm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okio.IOException

/** Retry at most once after an observed offline I/O failure, in the original caller's job. */
internal suspend fun loadWithOneReconnect(
	initialForce: Boolean,
	isOffline: () -> Boolean,
	awaitConnection: suspend () -> Unit,
	onFailure: (Throwable) -> Unit,
	load: suspend (force: Boolean) -> Unit,
) {
	var force = initialForce
	var reconnected = false
	while (true) {
		currentCoroutineContext().ensureActive()
		try {
			load(force)
			return
		} catch (e: CancellationException) {
			throw e
		} catch (e: Throwable) {
			currentCoroutineContext().ensureActive()
			onFailure(e)
			if (reconnected || e !is IOException || !isOffline()) return
			reconnected = true
			awaitConnection()
			// A failed task is already invalid; reuse a valid shared load or disk cache if available.
			force = false
		}
	}
}
