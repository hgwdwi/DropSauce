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
 * Serializes durable manga progress mutations and rejects callbacks for superseded or closed
 * reader targets before they enter the queue.
 *
 * The lock makes target changes and queue insertion one atomic ordering decision. Events already
 * queued before a chapter switch or close are allowed to commit in FIFO order; callbacks arriving
 * after the switch/close are rejected. This preserves the final page before a transition without
 * allowing a delayed callback to overwrite the new chapter or reactivate a closed reader.
 */
class MangaReaderProgressWriter(
    scope: CoroutineScope,
    private val resumeDao: MangaReaderResumeDao,
    private val libraryDao: LibraryDao,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Closeable {
    private val lock = Any()
    private var activeTarget: ResumeTarget? = null
    private var closed = true
    private val queue = Channel<Mutation>(Channel.UNLIMITED)

    private val worker = scope.launch(dispatcher) {
        var lastCommittedAt = 0L
        try {
            for (mutation in queue) {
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
        synchronized(lock) {
            activeTarget = ResumeTarget.from(record)
            closed = false
            enqueue(Mutation.Begin(
                requestedAtEpochMs = record.updatedAtEpochMs,
                record = record,
                completion = CompletableDeferred(),
            ))
        }

    fun enqueueProgress(
        record: MangaReaderResumeEntity,
        work: LibraryWork?,
        pageCount: Int,
    ): kotlinx.coroutines.Deferred<Unit> = synchronized(lock) {
        if (closed || activeTarget != ResumeTarget.from(record)) {
            CompletableDeferred(Unit)
        } else {
            enqueue(Mutation.Progress(
                requestedAtEpochMs = record.updatedAtEpochMs,
                record = record,
                work = work,
                pageCount = pageCount,
                completion = CompletableDeferred(),
            ))
        }
    }

    fun enqueueClose(atEpochMs: Long): kotlinx.coroutines.Deferred<Unit> =
        synchronized(lock) {
            closed = true
            enqueue(Mutation.Close(
                requestedAtEpochMs = atEpochMs,
                completion = CompletableDeferred(),
            ))
        }

    private fun enqueue(mutation: Mutation): kotlinx.coroutines.Deferred<Unit> {
        val sent = queue.trySend(mutation)
        if (sent.isFailure) {
            mutation.completion.completeExceptionally(
                IllegalStateException("漫画进度写入队列已关闭")
            )
            closed = true
            activeTarget = null
        }
        return mutation.completion
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            activeTarget = null
            queue.close()
        }
    }

    private data class ResumeTarget(
        val sourceId: String,
        val sourceRevision: String,
        val bookKey: String,
        val chapterUrl: String,
    ) {
        companion object {
            fun from(record: MangaReaderResumeEntity) = ResumeTarget(
                sourceId = record.sourceId,
                sourceRevision = record.sourceRevision,
                bookKey = record.bookKey,
                chapterUrl = record.chapterUrl,
            )
        }
    }

    private sealed interface Mutation {
        val requestedAtEpochMs: Long
        val completion: CompletableDeferred<Unit>

        data class Begin(
            override val requestedAtEpochMs: Long,
            val record: MangaReaderResumeEntity,
            override val completion: CompletableDeferred<Unit>,
        ) : Mutation

        data class Progress(
            override val requestedAtEpochMs: Long,
            val record: MangaReaderResumeEntity,
            val work: LibraryWork?,
            val pageCount: Int,
            override val completion: CompletableDeferred<Unit>,
        ) : Mutation

        data class Close(
            override val requestedAtEpochMs: Long,
            override val completion: CompletableDeferred<Unit>,
        ) : Mutation
    }
}
