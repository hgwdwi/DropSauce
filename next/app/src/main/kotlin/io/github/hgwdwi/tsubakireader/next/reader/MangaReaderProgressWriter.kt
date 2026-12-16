package io.github.hgwdwi.tsubakireader.next.reader

import io.github.hgwdwi.tsubakireader.next.data.LibraryDao
import io.github.hgwdwi.tsubakireader.next.data.LibraryWork
import io.github.hgwdwi.tsubakireader.next.data.MangaReaderResumeDao
import io.github.hgwdwi.tsubakireader.next.data.MangaReaderResumeEntity
import java.io.Closeable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/**
 * Serializes durable manga progress mutations and invalidates queued work from superseded
 * chapters or explicitly closed readers.
 *
 * Tickets are created synchronously on the UI thread and appended to one FIFO channel. A
 * chapter begin or close advances the generation immediately, so older queued page callbacks
 * cannot resurrect a closed reader or overwrite the next chapter when they eventually run.
 */
class MangaReaderProgressWriter(
    scope: CoroutineScope,
    private val resumeDao: MangaReaderResumeDao,
    private val libraryDao: LibraryDao,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Closeable {
    private val generation = java.util.concurrent.atomic.AtomicLong(0L)
    private val queue = Channel<Mutation>(Channel.UNLIMITED)

    private val worker = scope.launch(dispatcher) {
        var lastCommittedAt = 0L
        try {
            for (mutation in queue) {
                if (mutation.generation != generation.get()) {
                    mutation.completion.complete(Unit)
                    continue
                }
                try {
                    val previousResume = resumeDao.get()
                    val progress = mutation as? Mutation.Progress
                    val work = progress?.work
                    val previousWork = work?.let { libraryDao.get(it.id) }
                    val previousChapter = if (progress != null && work != null) {
                        libraryDao.getChapterProgress(work.id, progress.record.chapterUrl)
                    } else {
                        null
                    }
                    val timestamp = maxOf(
                        mutation.requestedAtEpochMs,
                        System.currentTimeMillis(),
                        lastCommittedAt + 1L,
                        (previousResume?.updatedAtEpochMs ?: 0L) + 1L,
                        (previousWork?.lastReadAt ?: 0L) + 1L,
                        (previousChapter?.lastReadAt ?: 0L) + 1L,
                    )
                    when (mutation) {
                        is Mutation.Begin -> {
                            resumeDao.begin(mutation.record.copy(updatedAtEpochMs = timestamp))
                        }
                        is Mutation.Progress -> {
                            val accepted = resumeDao.saveIfNewer(
                                mutation.record.copy(updatedAtEpochMs = timestamp)
                            )
                            if (accepted && mutation.work != null) {
                                libraryDao.recordMangaRead(
                                    mutation.work,
                                    mutation.record.chapterUrl,
                                    mutation.record.chapterTitle,
                                    mutation.record.page,
                                    mutation.pageCount,
                                    timestamp,
                                )
                            }
                        }
                        is Mutation.Close -> resumeDao.markInactive(timestamp)
                    }
                    lastCommittedAt = maxOf(timestamp, resumeDao.get()?.updatedAtEpochMs ?: 0L)
                    mutation.completion.complete(Unit)
                } catch (error: CancellationException) {
                    mutation.completion.cancel(error)
                    throw error
                } catch (error: Exception) {
                    mutation.completion.completeExceptionally(error)
                }
            }
        } finally {
            while (true) {
                val pending = queue.tryReceive().getOrNull() ?: break
                pending.completion.cancel()
            }
        }
    }

    suspend fun begin(record: MangaReaderResumeEntity) {
        enqueueBegin(record).await()
    }

    fun enqueueBegin(record: MangaReaderResumeEntity): kotlinx.coroutines.Deferred<Unit> =
        enqueue(Mutation.Begin(
            generation = generation.incrementAndGet(),
            requestedAtEpochMs = record.updatedAtEpochMs,
            record = record,
            completion = CompletableDeferred(),
        ))

    fun enqueueProgress(
        record: MangaReaderResumeEntity,
        work: LibraryWork?,
        pageCount: Int,
    ): kotlinx.coroutines.Deferred<Unit> =
        enqueue(Mutation.Progress(
            generation = generation.get(),
            requestedAtEpochMs = record.updatedAtEpochMs,
            record = record,
            work = work,
            pageCount = pageCount,
            completion = CompletableDeferred(),
        ))

    fun enqueueClose(atEpochMs: Long): kotlinx.coroutines.Deferred<Unit> =
        enqueue(Mutation.Close(
            generation = generation.incrementAndGet(),
            requestedAtEpochMs = atEpochMs,
            completion = CompletableDeferred(),
        ))

    private fun enqueue(mutation: Mutation): kotlinx.coroutines.Deferred<Unit> {
        val sent = queue.trySend(mutation)
        if (sent.isFailure) {
            mutation.completion.completeExceptionally(
                IllegalStateException("漫画进度写入队列已关闭")
            )
        }
        return mutation.completion
    }

    override fun close() {
        queue.close()
    }

    private sealed interface Mutation {
        val generation: Long
        val requestedAtEpochMs: Long
        val completion: CompletableDeferred<Unit>

        data class Begin(
            override val generation: Long,
            override val requestedAtEpochMs: Long,
            val record: MangaReaderResumeEntity,
            override val completion: CompletableDeferred<Unit>,
        ) : Mutation

        data class Progress(
            override val generation: Long,
            override val requestedAtEpochMs: Long,
            val record: MangaReaderResumeEntity,
            val work: LibraryWork?,
            val pageCount: Int,
            override val completion: CompletableDeferred<Unit>,
        ) : Mutation

        data class Close(
            override val generation: Long,
            override val requestedAtEpochMs: Long,
            override val completion: CompletableDeferred<Unit>,
        ) : Mutation
    }
}
