package org.koitharu.kotatsu.download.domain

/** A skipped or missing page must not turn a partially saved chapter into a completed chapter. */
internal object DownloadChapterIntegrity {
    fun isComplete(expectedPages: Int, savedPages: Int): Boolean =
        expectedPages > 0 && savedPages == expectedPages
}
