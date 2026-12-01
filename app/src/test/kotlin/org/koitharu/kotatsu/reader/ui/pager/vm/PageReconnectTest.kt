package org.koitharu.kotatsu.reader.ui.pager.vm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PageReconnectTest {
	@Test
	fun offlineFailureRetriesOnceWithoutForcingCacheBypass() = runTest {
		val calls = mutableListOf<Boolean>()
		var waits = 0
		var errors = 0
		loadWithOneReconnect(true, { true }, { waits++ }, { errors++ }) { force ->
			calls.add(force)
			if (calls.size == 1) throw IOException("offline")
		}
		assertEquals(listOf(true, false), calls)
		assertEquals(1, waits)
		assertEquals(1, errors)
	}

	@Test
	fun persistentOfflineFailureDoesNotLoop() = runTest {
		var calls = 0
		var waits = 0
		var errors = 0
		loadWithOneReconnect(false, { true }, { waits++ }, { errors++ }) {
			calls++
			throw IOException("offline")
		}
		assertEquals(2, calls)
		assertEquals(1, waits)
		assertEquals(2, errors)
	}

	@Test
	fun onlineIoFailureDoesNotRetry() = runTest {
		var calls = 0
		var errors = 0
		loadWithOneReconnect(false, { false }, { error("unexpected wait") }, { errors++ }) {
			calls++
			throw IOException("server unavailable")
		}
		assertEquals(1, calls)
		assertEquals(1, errors)
	}

	@Test
	fun nonIoFailureDoesNotRetryEvenWhenOffline() = runTest {
		var errors = 0
		loadWithOneReconnect(false, { true }, { error("unexpected wait") }, { errors++ }) {
			throw IllegalStateException("invalid image")
		}
		assertEquals(1, errors)
	}

	@Test
	fun cancellingWhileOfflinePreventsLateRetry() = runTest {
		val connected = CompletableDeferred<Unit>()
		var calls = 0
		val job = launch(start = CoroutineStart.UNDISPATCHED) {
			loadWithOneReconnect(false, { true }, { connected.await() }, {}) {
				calls++
				throw IOException("offline")
			}
		}
		job.cancelAndJoin()
		connected.complete(Unit)
		assertTrue(job.isCancelled)
		assertEquals(1, calls)
	}
}
