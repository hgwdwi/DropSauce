package org.koitharu.kotatsu.download.ui.list

import androidx.annotation.StringRes
import androidx.work.WorkInfo
import org.koitharu.kotatsu.R

internal enum class DownloadQueueFilter(@StringRes val label: Int) {
    ALL(R.string.rc31_queue_all),
    WAITING(R.string.rc31_queue_waiting),
    RUNNING(R.string.rc31_queue_running),
    PAUSED(R.string.rc31_queue_paused),
    FAILED(R.string.rc31_queue_failed),
    COMPLETED(R.string.rc31_queue_completed),
    CANCELLED(R.string.rc31_queue_cancelled);

    fun accepts(state: WorkInfo.State, paused: Boolean): Boolean = when (this) {
        ALL -> true
        WAITING -> state == WorkInfo.State.ENQUEUED || state == WorkInfo.State.BLOCKED
        RUNNING -> state == WorkInfo.State.RUNNING && !paused
        PAUSED -> state == WorkInfo.State.RUNNING && paused
        FAILED -> state == WorkInfo.State.FAILED
        COMPLETED -> state == WorkInfo.State.SUCCEEDED
        CANCELLED -> state == WorkInfo.State.CANCELLED
    }
}
