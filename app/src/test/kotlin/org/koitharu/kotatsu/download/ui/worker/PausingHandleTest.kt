package org.koitharu.kotatsu.download.ui.worker

import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PausingHandleTest {

	@Test
	fun `await resumed remains suspended while paused and continues after resume`() = runTest {
		val handle = PausingHandle()
		handle.pause()
		var continued = false

		val waiter = launch {
			handle.awaitResumed()
			continued = true
		}

		runCurrent()
		assertFalse(continued)
		assertTrue(handle.isPaused)

		handle.resume()
		advanceUntilIdle()
		assertTrue(continued)
		assertFalse(handle.isPaused)
		waiter.join()
	}

	@Test
	fun `skip resumes a paused task and exposes the skip marker exactly once`() = runTest {
		val handle = PausingHandle()
		handle.pause()
		val result = async {
			handle.awaitResumed()
			handle.skipCurrentError()
		}

		runCurrent()
		assertFalse(result.isCompleted)

		handle.skip()
		assertTrue(result.await())
		assertFalse(handle.skipCurrentError())
		assertFalse(handle.isPaused)
	}

	@Test
	fun `resume clears a pending skip marker`() = runTest {
		val handle = PausingHandle()
		handle.pause()
		handle.skip()
		assertTrue(handle.skipCurrentError())

		handle.pause()
		handle.skip()
		handle.resume()

		assertFalse(handle.skipCurrentError())
		assertFalse(handle.isPaused)
	}

	@Test
	fun `skip all marks the current error and keeps skip all policy enabled`() = runTest {
		val handle = PausingHandle()
		handle.pause()
		handle.skipAll()

		assertTrue(handle.skipAllErrors())
		assertTrue(handle.skipCurrentError())
		assertFalse(handle.skipCurrentError())
		assertFalse(handle.isPaused)

		handle.resume()
		assertTrue(handle.skipAllErrors())
		assertFalse(handle.skipCurrentError())
	}
}
