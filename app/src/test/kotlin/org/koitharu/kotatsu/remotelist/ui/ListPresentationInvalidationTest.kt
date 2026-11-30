package org.koitharu.kotatsu.remotelist.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ListPresentationInvalidationTest {
    @Test
    fun shelfChangeRemapsUnchangedSource() = runTest {
        val source = MutableStateFlow("same list")
        val invalidation = ListPresentationInvalidation()
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            invalidation.observe(source).collect { events.add(it) }
        }
        runCurrent()
        assertEquals(listOf("same list"), events)
        source.value = "same list"
        runCurrent()
        assertEquals(1, events.size)
        invalidation.invalidate()
        runCurrent()
        assertEquals(listOf("same list", "same list"), events)
    }

    @Test
    fun normalSourceChangesStillEmitAfterInvalidation() = runTest {
        val source = MutableStateFlow("all")
        val invalidation = ListPresentationInvalidation()
        val events = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            invalidation.observe(source).collect { events.add(it) }
        }
        runCurrent()
        invalidation.invalidate()
        runCurrent()
        source.value = "new data"
        runCurrent()
        assertEquals(listOf("all", "all", "new data"), events)
    }
}
