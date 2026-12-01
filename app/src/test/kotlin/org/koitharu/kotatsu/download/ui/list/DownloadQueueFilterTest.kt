package org.koitharu.kotatsu.download.ui.list

import androidx.work.WorkInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadQueueFilterTest {
    @Test fun everyStateHasExactlyOneSpecificFilter() {
        for (state in WorkInfo.State.values()) {
            for (paused in listOf(true, false)) {
                assertTrue(DownloadQueueFilter.ALL.accepts(state, paused))
                assertEquals(1, DownloadQueueFilter.entries.count {
                    it != DownloadQueueFilter.ALL && it.accepts(state, paused)
                })
            }
        }
    }

    @Test fun pausedTasksAreNotActiveDownloads() {
        assertEquals(false, DownloadQueueFilter.RUNNING.accepts(WorkInfo.State.RUNNING, true))
        assertEquals(true, DownloadQueueFilter.PAUSED.accepts(WorkInfo.State.RUNNING, true))
    }
}
