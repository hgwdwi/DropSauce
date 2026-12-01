package org.koitharu.kotatsu.reader.ui.pager.vm

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

class PageProgressLifetimeTest {

	@Test
	fun successStopsProgressCollector() = runTest {
		val progress = MutableStateFlow(0)
		val observer = launch(start = CoroutineStart.UNDISPATCHED) { progress.collect {} }
		val task = CompletableDeferred("image")
		assertEquals("image", task.awaitAndStopProgress(observer))
		assertTrue(observer.isCompleted)
	}

	@Test
	fun failureStopsProgressCollectorAndPreservesError() = runTest {
		val progress = MutableStateFlow(0)
		val observer = launch(start = CoroutineStart.UNDISPATCHED) { progress.collect {} }
		val error = IOException("page download failed")
		val task = CompletableDeferred<String>().apply { completeExceptionally(error) }
		try {
			task.awaitAndStopProgress(observer)
			fail("Expected original download error")
		} catch (actual: IOException) {
			assertEquals(error.message, actual.message)
		}
		assertTrue(observer.isCompleted)
	}

	@Test
	fun cancelledWaiterStopsObserverWithoutCancellingSharedDownload() = runTest {
		val progress = MutableStateFlow(0)
		val observer = launch(start = CoroutineStart.UNDISPATCHED) { progress.collect {} }
		val task = CompletableDeferred<String>()
		val waiter = launch(start = CoroutineStart.UNDISPATCHED) {
			task.awaitAndStopProgress(observer)
		}
		waiter.cancelAndJoin()
		assertTrue(observer.isCompleted)
		assertFalse(task.isCancelled)
		task.complete("image")
	}
}
