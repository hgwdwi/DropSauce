package org.koitharu.kotatsu.reader.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderTaskRetentionTest {
	@Test
	fun onlyCompletedUnshownTasksOutsideWorkingSetAreForgotten() {
		for (completed in listOf(false, true)) {
			for (shown in listOf(false, true)) {
				for (retained in listOf(false, true)) {
					val forget = shouldForgetPageTask(completed, shown, retained)
					if (completed && !shown && !retained) {
						assertTrue(forget)
					} else {
						assertFalse(forget)
					}
				}
			}
		}
	}
}
