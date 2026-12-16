package io.github.hgwdwi.tsubakireader.next.reader

import io.github.hgwdwi.tsubakireader.next.data.LibraryWork
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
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
 * A reader token distinguishes separate opens of the same source, work, and chapter. This matters
 * when an old screen callback arrives after the user has closed and reopened that exact chapter.
 * Chapter changes retain the token; a new reader open receives a new one.
 *
 * The lock makes token/target changes and queue insertion one atomic ordering decision. Events
 * already queued before a chapter switch or close commit in FIFO order; callbacks arriving after
 * that boundary are rejected.
 */
class MangaReaderProgressWriter(
    scope: CoroutineScope,
    private val database: ReaderDatabase,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Closeable {
    class ReaderToken internal constructor()

    private val lock = Any()
    private var activeTarget: ResumeTarget? = null
    private var activeReaderToken: ReaderToken? = null
    private var closed = true
    private val queue = Channel<Mutation>(Channel.UNLIMITED)
    private val resumeDao get() = database.mangaReaderResumeDao()
    private val libraryDao get() = database.libraryDao()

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
                            database.recordMangaReaderProgress(
                                mutation.record.copy(updatedAtEpochMs = timestamp),
                                mutation.work,
                                mutation.pageCount,
                            )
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

    /**
     * Starts a distinct reader lifetime, even if it targets the same chapter as the previous one.
     * The returned token must accompany every later progress, chapter-change, and close callback.
     */
    fun enqueueOpen(record: MangaReaderResumeEntity): Pair<ReaderToken, kotlinx.coroutines.Deferred<Unit>> =
        synchronized(lock) {
            val token = ReaderToken()
            activeReaderToken = token
            activeTarget = ResumeTarget.from(record)
            closed = false
            token to enqueue(Mutation.Begin(
                requestedAtEpochMs = record.updatedAtEpochMs,
                record = record,
                completion = CompletableDeferred(),
            ))
        }

    suspend fun beginReader(
        record: MangaReaderResumeEntity,
        onTokenEnqueued: (ReaderToken) -> Unit = {},
    ): ReaderToken {
        val (token, completion) = enqueueOpen(record)
        try {
            // Publish the identity before the first suspension. A newer open can therefore
            // supersede this one without an older completion overwriting the UI's active token.
            onTokenEnqueued(token)
            completion.await()
        } catch (error: Exception) {
            synchronized(lock) {
                if (activeReaderToken === token) {
                    activeReaderToken = null
                    activeTarget = null
                    closed = true
                }
            }
            throw error
        }
        return token
    }

    /** Moves the current reader's durable target to another chapter without changing its token. */
    fun enqueueBegin(
        record: MangaReaderResumeEntity,
        token: ReaderToken,
    ): kotlinx.coroutines.Deferred<Unit> = synchronized(lock) {
        if (closed || activeReaderToken !== token) {
            CompletableDeferred(Unit)
        } else {
            activeTarget = ResumeTarget.from(record)
            enqueue(Mutation.Begin(
                requestedAtEpochMs = record.updatedAtEpochMs,
                record = record,
                completion = CompletableDeferred(),
            ))
        }
    }

    fun enqueueProgress(
        record: MangaReaderResumeEntity,
        token: ReaderToken,
        work: LibraryWork?,
        pageCount: Int,
    ): kotlinx.coroutines.Deferred<Unit> = synchronized(lock) {
        if (closed || activeReaderToken !== token || activeTarget != ResumeTarget.from(record)) {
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

    fun enqueueClose(
        token: ReaderToken,
        atEpochMs: Long,
    ): kotlinx.coroutines.Deferred<Unit> = synchronized(lock) {
        if (closed || activeReaderToken !== token) {
            CompletableDeferred(Unit)
        } else {
            closed = true
            activeTarget = null
            activeReaderToken = null
            enqueue(Mutation.Close(
                requestedAtEpochMs = atEpochMs,
                completion = CompletableDeferred(),
            ))
        }
    }

    private fun enqueue(mutation: Mutation): kotlinx.coroutines.Deferred<Unit> {
        val sent = queue.trySend(mutation)
        if (sent.isFailure) {
            mutation.completion.completeExceptionally(
                IllegalStateException("漫画进度写入队列已关闭")
            )
            closed = true
            activeTarget = null
            activeReaderToken = null
        }
        return mutation.completion
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            activeTarget = null
            activeReaderToken = null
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
