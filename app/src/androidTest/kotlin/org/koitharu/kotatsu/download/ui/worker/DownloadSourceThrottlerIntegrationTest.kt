package org.koitharu.kotatsu.download.ui.worker

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.core.model.LocalMangaSource

@RunWith(AndroidJUnit4::class)
class DownloadSourceThrottlerIntegrationTest {

	private val context
		get() = InstrumentationRegistry.getInstrumentation().targetContext

	@Test
	fun concurrentRequestsAreLimitedToFivePerSource() = runTest {
		val throttler = DownloadSourceThrottler(context)
		val active = java.util.concurrent.atomic.AtomicInteger(0)
		val peak = java.util.concurrent.atomic.AtomicInteger(0)
		val release = CompletableDeferred<Unit>()
		val fiveEntered = CompletableDeferred<Unit>()

		val requests = (0 until 12).map {
			async(Dispatchers.Default) {
				throttler.withRequestPermit(LocalMangaSource) {
					val count = active.incrementAndGet()
					peak.updateAndGet { previous -> maxOf(previous, count) }
					if (count >= 5) fiveEntered.complete(Unit)
					try {
						release.await()
					} finally {
						active.decrementAndGet()
					}
				}
			}
		}

		try {
			withContext(Dispatchers.Default) { withTimeout(5_000) { fiveEntered.await() } }
			// Give any incorrectly admitted sixth request a chance to enter while the first five hold the gate.
			withContext(Dispatchers.Default) { delay(100) }
			assertEquals("Only five requests for one source may be in flight", 5, active.get())
		} finally {
			release.complete(Unit)
			requests.awaitAll()
		}
		assertEquals("The observed peak must respect the per-source semaphore", 5, peak.get())
	}

	@Test
	fun cancellingARequestReleasesItsSourcePermit() = runTest {
		val throttler = DownloadSourceThrottler(context)
		val entered = CompletableDeferred<Unit>()
		val blockedRequest = launch(Dispatchers.Default) {
			throttler.withRequestPermit(LocalMangaSource) {
				entered.complete(Unit)
				awaitCancellation()
			}
		}

		withContext(Dispatchers.Default) { withTimeout(5_000) { entered.await() } }
		blockedRequest.cancelAndJoin()

		var nextRequestCompleted = false
		withContext(Dispatchers.Default) {
			withTimeout(5_000) {
				throttler.withRequestPermit(LocalMangaSource) {
					nextRequestCompleted = true
				}
			}
		}
		assertTrue("A cancelled request must not leak a semaphore permit", nextRequestCompleted)
	}
}
