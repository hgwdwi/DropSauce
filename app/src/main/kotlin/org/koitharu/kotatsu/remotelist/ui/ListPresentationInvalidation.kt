package org.koitharu.kotatsu.remotelist.ui

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update

/** Emits a new presentation event even when the repository data and list mode are unchanged. */
internal class ListPresentationInvalidation {
    private val revision = MutableStateFlow(0L)

    fun invalidate() {
        revision.update { it + 1 }
    }

    fun <T> observe(source: Flow<T>): Flow<T> = combine(source, revision) { value, _ -> value }
}
