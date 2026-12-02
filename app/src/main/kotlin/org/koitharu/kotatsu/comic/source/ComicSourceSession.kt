package org.koitharu.kotatsu.comic.source

import kotlinx.coroutines.sync.Mutex
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Keeps adapter instances alive while the user moves from cross-source search to details and reader.
 *
 * Mihon adapters retain native Manga/Chapter/Page references returned by extension calls. Rebuilding
 * the engine between screens would invalidate those references, so one process-local session owns
 * the engine until the user explicitly refreshes the source catalogue.
 */
@Singleton
internal class ComicSourceSession @Inject constructor(
    private val registry: ComicSourceRegistry,
) {
    private val mutex = Mutex()
    @Volatile
    private var cachedEngine: ComicSourceEngine? = null

    suspend fun currentEngine(): ComicSourceEngine {
        mutex.lock()
        try {
            return cachedEngine ?: buildEngine().also { cachedEngine = it }
        } finally {
            mutex.unlock()
        }
    }

    suspend fun refreshEngine(): ComicSourceEngine {
        mutex.lock()
        try {
            return buildEngine().also { cachedEngine = it }
        } finally {
            mutex.unlock()
        }
    }

    private suspend fun buildEngine(): ComicSourceEngine =
        registry.createEngine(
            // A custom CSS source must still be enabled in the persistent registry. The adapter
            // rechecks that state before and after each operation; this callback is the session gate.
            customSourceAllowed = { true },
        )
}
