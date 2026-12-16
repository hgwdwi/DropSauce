package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.reader.*
import io.github.hgwdwi.tsubakireader.next.source.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaReaderStoreTest {
    @Test fun visibleImageRequestsOvertakeQueuedPrefetchRequests() = runBlocking {
        val scheduler = ReaderImageRequestScheduler(maxConcurrentRequests = 1)
        val activeStarted = CompletableDeferred<Unit>()
        val releaseActive = CompletableDeferred<Unit>()
        val visibleStarted = CompletableDeferred<Unit>()
        val prefetchStarted = CompletableDeferred<Unit>()
        val order = mutableListOf<String>()

        val active = launch(Dispatchers.Default) {
            scheduler.withPermit(ReaderImageRequestPriority.VISIBLE) {
                order += "active"
                activeStarted.complete(Unit)
                releaseActive.await()
            }
        }
        withTimeout(3_000) { activeStarted.await() }

        val prefetch = launch(Dispatchers.Default) {
            scheduler.withPermit(ReaderImageRequestPriority.PREFETCH) {
                order += "prefetch"
                prefetchStarted.complete(Unit)
            }
        }
        withTimeout(3_000) {
            while (scheduler.queuedPrefetchRequests != 1) delay(5)
        }

        val visible = launch(Dispatchers.Default) {
            scheduler.withPermit(ReaderImageRequestPriority.VISIBLE) {
                order += "visible"
                visibleStarted.complete(Unit)
            }
        }
        withTimeout(3_000) {
            while (scheduler.queuedVisibleRequests != 1) delay(5)
        }

        releaseActive.complete(Unit)
        withTimeout(3_000) { visibleStarted.await() }
        withTimeout(3_000) { prefetchStarted.await() }
        active.join()
        visible.join()
        prefetch.join()

        assertEquals(
            "A queued visible page must be admitted before older speculative work",
            listOf("active", "visible", "prefetch"),
            order,
        )
        assertEquals(0, scheduler.activeRequestCount)
    }

    @Test fun cancelledQueuedPrefetchReleasesItsPlaceForVisiblePage() = runBlocking {
        val scheduler = ReaderImageRequestScheduler(maxConcurrentRequests = 1)
        val activeStarted = CompletableDeferred<Unit>()
        val releaseActive = CompletableDeferred<Unit>()
        val visibleStarted = CompletableDeferred<Unit>()
        val prefetchStarted = CompletableDeferred<Unit>()

        val active = launch(Dispatchers.Default) {
            scheduler.withPermit(ReaderImageRequestPriority.VISIBLE) {
                activeStarted.complete(Unit)
                releaseActive.await()
            }
        }
        withTimeout(3_000) { activeStarted.await() }

        val prefetch = launch(Dispatchers.Default) {
            scheduler.withPermit(ReaderImageRequestPriority.PREFETCH) {
                prefetchStarted.complete(Unit)
            }
        }
        withTimeout(3_000) {
            while (scheduler.queuedPrefetchRequests != 1) delay(5)
        }

        prefetch.cancelAndJoin()
        assertEquals("Cancellation must remove a queued speculative request", 0,
            scheduler.queuedPrefetchRequests)

        val visible = launch(Dispatchers.Default) {
            scheduler.withPermit(ReaderImageRequestPriority.VISIBLE) {
                visibleStarted.complete(Unit)
            }
        }
        withTimeout(3_000) {
            while (scheduler.queuedVisibleRequests != 1) delay(5)
        }

        releaseActive.complete(Unit)
        withTimeout(3_000) { visibleStarted.await() }
        active.join()
        visible.join()
        assertFalse("Cancelled prefetch must never start", prefetchStarted.isCompleted)
        assertEquals(0, scheduler.activeRequestCount)
    }

    @Test fun speculativeRequestsReserveOneDownloadSlotForVisiblePages() = runBlocking {
        val scheduler = ReaderImageRequestScheduler(maxConcurrentRequests = 2)
        val firstStarted = CompletableDeferred<Unit>()
        val holdFirst = CompletableDeferred<Unit>()
        val nextStarted = CompletableDeferred<Unit>()
        val visibleStarted = CompletableDeferred<Unit>()
        val holdVisible = CompletableDeferred<Unit>()

        val first = launch(Dispatchers.Default) {
            scheduler.withPermit(ReaderImageRequestPriority.PREFETCH) {
                firstStarted.complete(Unit)
                holdFirst.await()
            }
        }
        try {
            withTimeout(3_000) { firstStarted.await() }
            val next = launch(Dispatchers.Default) {
                scheduler.withPermit(ReaderImageRequestPriority.PREFETCH) {
                    nextStarted.complete(Unit)
                }
            }
            try {
                withTimeout(3_000) {
                    while (scheduler.queuedPrefetchRequests != 1) delay(5)
                }
                assertFalse(nextStarted.isCompleted)
                val visible = launch(Dispatchers.Default) {
                    scheduler.withPermit(ReaderImageRequestPriority.VISIBLE) {
                        visibleStarted.complete(Unit)
                        holdVisible.await()
                    }
                }
                try {
                    withTimeout(3_000) { visibleStarted.await() }
                    assertEquals(2, scheduler.activeRequestCount)
                    assertFalse("Background work may not consume the reserved slot", nextStarted.isCompleted)
                    // Cancellation of an active speculative owner must free its accounting.
                    first.cancelAndJoin()
                    withTimeout(3_000) { nextStarted.await() }
                    next.join()
                    assertEquals(1, scheduler.activeRequestCount)
                } finally {
                    holdVisible.complete(Unit)
                    visible.cancelAndJoin()
                }
            } finally {
                next.cancelAndJoin()
            }
        } finally {
            holdFirst.complete(Unit)
            first.cancelAndJoin()
        }
        assertEquals(0, scheduler.activeRequestCount)
        assertEquals(0, scheduler.queuedPrefetchRequests)
    }

    @Test fun speculativeReaderPagesDoNotAllocateBitmapsUntilVisible() = runBlocking {
        val scheduler = ReaderImageDecodeScheduler(maxConcurrentDecodes = 2, maxPixelUnits = 4)
        val speculative = decodeReaderBitmapForPriority(
            priority = ReaderImageRequestPriority.PREFETCH,
            expectedPixels = 4_000_000L,
            retainedPixels = 4_000_000L,
            scheduler = scheduler,
        ) {
            throw AssertionError("A speculative page must not start native Bitmap decoding")
        }

        assertNull("Offscreen pages should warm encoded bytes without retaining a Bitmap", speculative)
        assertEquals("Offscreen pages must not reserve native bitmap memory", 0,
            scheduler.reservedPixelUnits)

        val visible = decodeReaderBitmapForPriority(
            priority = ReaderImageRequestPriority.VISIBLE,
            expectedPixels = 4_000_000L,
            retainedPixels = 1_000_000L,
            scheduler = scheduler,
        ) {
            Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        }

        assertNotNull("A visible page must proceed with bitmap decoding", visible)
        assertEquals("Only the retained visible bitmap should remain reserved", 1,
            scheduler.reservedPixelUnits)
        visible!!.close()
        assertEquals("Disposing the visible page must release its reservation", 0,
            scheduler.reservedPixelUnits)
    }

    @Test fun readerImageDecodeSchedulerCapsConcurrentBitmapAllocations() = runBlocking {
        val scheduler = ReaderImageDecodeScheduler(maxConcurrentDecodes = 2)
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val completed = AtomicInteger()

        coroutineScope {
            (0 until 8).map {
                async(Dispatchers.Default) {
                    scheduler.withPermit {
                        val now = active.incrementAndGet()
                        peak.updateAndGet { previous -> maxOf(previous, now) }
                        try {
                            delay(40)
                            completed.incrementAndGet()
                        } finally {
                            active.decrementAndGet()
                        }
                    }
                }
            }.awaitAll()
        }

        assertEquals(8, completed.get())
        assertEquals("The two-permit budget should be fully utilized", 2, peak.get())
        assertEquals(0, active.get())
    }

    @Test fun pixelBudgetPreventsLargeAndSmallBitmapDecodesFromExceedingMemoryBudget() = runBlocking {
        val scheduler = ReaderImageDecodeScheduler(maxConcurrentDecodes = 2, maxPixelUnits = 8)
        val largeStarted = CompletableDeferred<Unit>()
        val releaseLarge = CompletableDeferred<Unit>()
        val smallStarted = CompletableDeferred<Unit>()

        val large = launch(Dispatchers.Default) {
            scheduler.withPermit(expectedPixels = 8_000_000L) {
                largeStarted.complete(Unit)
                releaseLarge.await()
            }
        }
        withTimeout(3_000) { largeStarted.await() }

        val small = launch(Dispatchers.Default) {
            scheduler.withPermit(expectedPixels = 1_000_000L) {
                smallStarted.complete(Unit)
            }
        }
        delay(100)
        assertFalse(
            "An 8 MP decode reserves the complete 8 MP budget until its bitmap is ready",
            smallStarted.isCompleted,
        )

        releaseLarge.complete(Unit)
        withTimeout(3_000) { smallStarted.await() }
        large.join()
        small.join()
        assertTrue(smallStarted.isCompleted)
    }

    @Test fun cancelledLargeReservationDoesNotBlockSmallerQueuedDecode() = runBlocking {
        val scheduler = ReaderImageDecodeScheduler(maxConcurrentDecodes = 3, maxPixelUnits = 8)
        val largeStarted = CompletableDeferred<Unit>()
        val releaseLarge = CompletableDeferred<Unit>()
        val blockedStarted = CompletableDeferred<Unit>()
        val smallStarted = CompletableDeferred<Unit>()

        val large = launch(Dispatchers.Default) {
            scheduler.withPermit(expectedPixels = 6_000_000L) {
                largeStarted.complete(Unit)
                releaseLarge.await()
            }
        }
        withTimeout(3_000) { largeStarted.await() }

        val blocked = launch(Dispatchers.Default) {
            scheduler.withPermit(expectedPixels = 4_000_000L) {
                blockedStarted.complete(Unit)
            }
        }
        delay(100)
        assertFalse("A 4 MP request must wait while only 2 MP units remain",
            blockedStarted.isCompleted)

        val small = launch(Dispatchers.Default) {
            scheduler.withPermit(expectedPixels = 2_000_000L) {
                smallStarted.complete(Unit)
            }
        }
        delay(100)
        assertFalse("The smaller request must preserve FIFO order behind the queued large request",
            smallStarted.isCompleted)

        blocked.cancelAndJoin()
        withTimeout(3_000) { smallStarted.await() }

        releaseLarge.complete(Unit)
        large.join()
        small.join()
        assertTrue("Removing a cancelled waiter must wake the next request", smallStarted.isCompleted)
    }

    @Test fun readerCacheEvictsOldestImageFilesAndLeavesPartialWritesUntouched() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "reader-cache-lru-fixture")
        directory.deleteRecursively()
        assertTrue(directory.mkdirs())

        fun sparseFile(name: String, size: Long, modifiedAt: Long): File {
            val file = File(directory, name)
            RandomAccessFile(file, "rw").use { it.setLength(size) }
            assertTrue(file.setLastModified(modifiedAt))
            return file
        }

        val oldest = sparseFile("oldest.img", 60L, 1_000L)
        val middle = sparseFile("middle.img", 60L, 2_000L)
        val newest = sparseFile("newest.img", 60L, 3_000L)
        val partial = sparseFile("pending.part", 500L, 4_000L)
        val unrelated = sparseFile("notes.txt", 500L, 5_000L)

        try {
            val evicted = pruneReaderCacheFiles(
                directory,
                maxBytes = 100L,
                nowMillis = 5_000L,
                stalePartAgeMillis = 2_000L,
            )

            assertEquals(listOf("oldest.img", "middle.img"), evicted)
            assertFalse(oldest.exists())
            assertFalse(middle.exists())
            assertTrue("The newest image should remain in the LRU cache", newest.exists())
            assertTrue("An in-progress cache write must not be pruned", partial.exists())
            assertTrue("Unrelated files must not be pruned", unrelated.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun readerStoreStartupRemovesOrphanedPartialWritesButKeepsActiveWrites() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val now = System.currentTimeMillis()
        val fixtureDirectory = File(context.cacheDir, "reader-cache-partial-fixture")
        fixtureDirectory.deleteRecursively()
        assertTrue(fixtureDirectory.mkdirs())

        val orphaned = File(fixtureDirectory, "orphaned.part").apply {
            writeBytes(byteArrayOf(1, 2, 3))
            assertTrue(setLastModified(now - DEFAULT_STALE_PART_AGE_MILLIS - 1_000L))
        }
        val active = File(fixtureDirectory, "active.part").apply {
            writeBytes(byteArrayOf(4, 5, 6))
            assertTrue(setLastModified(now))
        }

        val readerCache = File(context.cacheDir, "manga-reader-v1")
        assertTrue(readerCache.mkdirs() || readerCache.isDirectory)
        val suffix = System.nanoTime().toString()
        val startupOrphan = File(readerCache, "startup-orphan-$suffix.part").apply {
            writeBytes(byteArrayOf(7, 8, 9))
            assertTrue(setLastModified(now - DEFAULT_STALE_PART_AGE_MILLIS - 1_000L))
        }
        val startupActive = File(readerCache, "startup-active-$suffix.part").apply {
            writeBytes(byteArrayOf(10, 11, 12))
            assertTrue(setLastModified(now))
        }

        var store: MangaReaderStore? = null
        try {
            pruneReaderCacheFiles(
                fixtureDirectory,
                maxBytes = 1024L,
                nowMillis = now,
                stalePartAgeMillis = DEFAULT_STALE_PART_AGE_MILLIS,
            )
            assertFalse("An abandoned partial write must be removed", orphaned.exists())
            assertTrue("A recent partial write may still be active", active.exists())

            store = MangaReaderStore(context)
            withTimeout(5_000) {
                while (startupOrphan.exists()) delay(20)
            }
            assertTrue("Startup cleanup must not remove a recent active write", startupActive.exists())
        } finally {
            store?.dispose()
            fixtureDirectory.deleteRecursively()
            startupOrphan.delete()
            startupActive.delete()
        }
    }

    @Test fun readerTileScrollPositionPersistsIndexAndOffsetAndRejectsStaleTileGeometry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(context)
        val key = "tile-position-regression-fixture-20261212"

        val geometry = "1200x10000:sample=1:tile=2048:count=5"
        store.saveTileScrollPosition(key, geometry, 4, 125, 5)
        assertEquals(4 to 125, store.restoreTileScrollPosition(key, geometry, 5))
        store.saveTileScrollPosition(key, geometry, 99, -10, 5)
        assertEquals("Index and offset must be clamped", 4 to 0,
            store.restoreTileScrollPosition(key, geometry, 5))
        store.saveTileScrollPosition(key, "1200x10000:sample=1:tile=2048:count=4", 2, 80, 4)
        assertEquals("A changed tile count invalidates the saved geometry", 0 to 0,
            store.restoreTileScrollPosition(key, geometry, 5))
        store.saveTileScrollPosition(key, "1200x12001:sample=1:tile=2048:count=5", 3, 90, 5)
        assertEquals("A geometry change with the same tile count also invalidates the old position", 0 to 0,
            store.restoreTileScrollPosition(key, geometry, 5))
    }

    @Test fun cancelledBitmapDecodeRecyclesNativeBitmapAndReleasesItsReservation() = runBlocking {
        val scheduler = ReaderImageDecodeScheduler(maxConcurrentDecodes = 1, maxPixelUnits = 2)
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val decoded = java.util.concurrent.atomic.AtomicReference<Bitmap?>()
        val pending = launch(Dispatchers.Default) {
            decodeReaderBitmap(
                expectedPixels = 2_000_000L,
                retainedPixels = 2_000_000L,
                scheduler = scheduler,
            ) {
                started.countDown()
                check(release.await(5, TimeUnit.SECONDS))
                Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888).also { decoded.set(it) }
            }
        }

        assertTrue("Decode fixture did not start", started.await(3, TimeUnit.SECONDS))
        pending.cancel()
        release.countDown()
        pending.join()

        val bitmap = decoded.get()
        assertNotNull("The blocking fixture should have completed allocation", bitmap)
        assertTrue("A bitmap discarded by cancellation must be recycled", bitmap!!.isRecycled)

        val nextLease = withTimeout(3_000) {
            decodeReaderBitmap(
                expectedPixels = 2_000_000L,
                retainedPixels = 2_000_000L,
                scheduler = scheduler,
            ) { Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888) }
        }
        nextLease.close()
    }

    @Test fun readerBitmapLeaseRecyclesNativeBitmapExactlyOnce() {
        val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        val lease = ReaderBitmapLease(bitmap)

        assertFalse("The bitmap must remain available while its page is composed", bitmap.isRecycled)
        assertEquals(16, lease.imageBitmap.width)
        assertEquals(16, lease.imageBitmap.height)

        lease.close()
        assertTrue("Disposing the page must release native bitmap memory", bitmap.isRecycled)
        lease.close()
        assertTrue("Repeated disposal must be safe", bitmap.isRecycled)
    }

    @Test fun decodedBitmapRetainsPixelBudgetUntilItsLeaseCloses() = runBlocking {
        val scheduler = ReaderImageDecodeScheduler(maxConcurrentDecodes = 2, maxPixelUnits = 2)
        val firstBitmap = java.util.concurrent.atomic.AtomicReference<Bitmap?>()
        val firstLease = decodeReaderBitmap(
            expectedPixels = 2_000_000L,
            retainedPixels = 2_000_000L,
            scheduler = scheduler,
        ) {
            Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).also { firstBitmap.set(it) }
        }
        val secondStarted = CompletableDeferred<Unit>()
        val second = async(Dispatchers.Default) {
            val lease = decodeReaderBitmap(
                expectedPixels = 1_000_000L,
                retainedPixels = 1_000_000L,
                scheduler = scheduler,
            ) {
                secondStarted.complete(Unit)
                Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            }
            lease.close()
        }

        try {
            delay(100)
            assertFalse(
                "A retained 2 MP bitmap must reserve the full two-unit budget",
                secondStarted.isCompleted,
            )
            firstLease.close()
            withTimeout(3_000) { secondStarted.await() }
            second.await()
            assertTrue(firstBitmap.get()!!.isRecycled)
        } finally {
            firstLease.close()
            second.cancelAndJoin()
        }
    }

    @Test fun decodePeakReservationShrinksToRetainedBitmapPixels() = runBlocking {
        val scheduler = ReaderImageDecodeScheduler(maxConcurrentDecodes = 2, maxPixelUnits = 4)
        val lease = decodeReaderBitmap(
            expectedPixels = 4_000_000L,
            retainedPixels = 1_000_000L,
            scheduler = scheduler,
        ) { Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888) }

        try {
            // Three of the four units are codec-only peak memory and become available
            // as soon as the smaller output Bitmap has been returned.
            val extraReservation = withTimeout(3_000) {
                scheduler.reservePixels(3_000_000L)
            }
            extraReservation.close()
        } finally {
            lease.close()
        }
    }

    @Test fun decoderPreservesNativeWidthForTallWebtoonPanelsWithinBudget() {
        val source = Bitmap.createBitmap(800, 8000, Bitmap.Config.ARGB_8888)
        val bytes = try {
            source.eraseColor(Color.CYAN)
            ByteArrayOutputStream().use { output ->
                check(source.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            source.recycle()
        }

        val decoded = MangaImageDecoder.decode(bytes)
        try {
            assertEquals("A tall panel under the pixel budget must keep its full width", 800, decoded.width)
            assertEquals(8000, decoded.height)
        } finally {
            decoded.recycle()
        }
    }

    @Test fun regionTilesJoinAtExactSourceRowsWithoutDuplicatingOrDroppingPixels() {
        val width = 1000
        val height = 9000
        fun rowColor(row: Int): Int =
            Color.rgb(row and 0xff, (row shr 8) and 0xff, (row shr 16) and 0xff)

        val source = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val bytes = try {
            val row = IntArray(width)
            for (y in 0 until height) {
                row.fill(rowColor(y))
                source.setPixels(row, 0, width, 0, y, width, 1)
            }
            ByteArrayOutputStream().use { output ->
                check(source.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            source.recycle()
        }

        val info = MangaImageDecoder.inspect(bytes)
        assertTrue(info.requiresTiling)
        assertEquals("This fixture keeps native source rows for exact boundary checks", 1, info.sampleSize)
        assertTrue(info.tileCount > 1)

        for (tileIndex in 0 until info.tileCount) {
            val tile = MangaImageDecoder.decodeRegion(bytes, info, tileIndex)
            try {
                val sourceTop = tileIndex * info.sourceTileHeight
                val expectedHeight = info.sourceHeightForTile(tileIndex)
                assertEquals("Each tile must contain only its own source rows", expectedHeight, tile.height)
                assertEquals(rowColor(sourceTop), tile.getPixel(0, 0))
                assertEquals(rowColor(sourceTop + expectedHeight - 1), tile.getPixel(0, tile.height - 1))
            } finally {
                tile.recycle()
            }
        }
    }

    @Test fun decoderBuildsBoundedRegionsForTallWebtoonStrips() {
        val source = Bitmap.createBitmap(1200, 8000, Bitmap.Config.ARGB_8888)
        val bytes = try {
            source.eraseColor(Color.CYAN)
            ByteArrayOutputStream().use { output ->
                check(source.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            source.recycle()
        }

        val info = MangaImageDecoder.inspect(bytes)
        assertTrue("Tall strips above the full-decode budget must use region tiles", info.requiresTiling)
        assertEquals(1200, info.sourceWidth)
        assertEquals(8000, info.sourceHeight)
        assertTrue("The strip must be split into multiple independently decoded regions", info.tileCount > 1)

        for (index in listOf(0, info.tileCount / 2, info.tileCount - 1).distinct()) {
            val tile = MangaImageDecoder.decodeRegion(bytes, info, index)
            try {
                assertEquals("Region decoding must preserve the source width", 1200, tile.width)
                assertTrue("Each decoded region must stay within the tile pixel budget plus overlap",
                    tile.width.toLong() * tile.height.toLong() <= 2_100_000L)
                assertTrue("No tile may exceed the configured decoded height",
                    tile.height <= 2050)
            } finally {
                tile.recycle()
            }
        }
    }

    @Test fun storeCachesEncodedTallPageBytesForIndependentTileReads() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(ctx)
        store.clearCache()
        val source = Bitmap.createBitmap(900, 10_000, Bitmap.Config.ARGB_8888)
        val bytes = try {
            source.eraseColor(Color.YELLOW)
            ByteArrayOutputStream().use { output ->
                check(source.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            source.recycle()
        }
        val requests = AtomicInteger()
        val engine = fixtureEngine {
            requests.incrementAndGet()
            bytes
        }
        val session = fixtureSession(engine, "encoded-tile-cache", pageCount = 1)

        try {
            val first = store.imageBytes(session, 0)
            val info = MangaImageDecoder.inspect(first)
            assertTrue(info.requiresTiling)
            val firstTile = MangaImageDecoder.decodeRegion(first, info, 0)
            firstTile.recycle()

            val second = store.imageBytes(session, 0)
            assertEquals("Repeated tile requests must reuse the encoded cache", 1, requests.get())
            assertEquals(first.size, second.size)
            val lastTile = MangaImageDecoder.decodeRegion(second, info, info.tileCount - 1)
            lastTile.recycle()
        } finally {
            store.clearCache()
        }
    }

    @Test fun decoderDownsamplesByPixelBudgetRatherThanStripHeightAlone() {
        val source = Bitmap.createBitmap(1200, 8000, Bitmap.Config.ARGB_8888)
        val bytes = try {
            source.eraseColor(Color.MAGENTA)
            ByteArrayOutputStream().use { output ->
                check(source.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            }
        } finally {
            source.recycle()
        }

        val info = MangaImageDecoder.inspect(bytes)
        assertTrue("The tall source uses region geometry in continuous mode", info.requiresTiling)
        assertEquals(
            "The full-page memory estimate must follow BitmapFactory's actual downsampling policy",
            2_400_000L,
            MangaImageDecoder.estimatedPeakDecodePixels(info),
        )

        val decoded = MangaImageDecoder.decode(bytes)
        try {
            assertEquals("The 9.6 MP source should be downsampled once", 600, decoded.width)
            assertEquals(4000, decoded.height)
            assertTrue(
                "Decoded bitmap must stay within the 8 MP memory budget",
                decoded.width.toLong() * decoded.height.toLong() <= 8_000_000L,
            )
        } finally {
            decoded.recycle()
        }
    }

    @Test fun cacheAndRetryAndProgressAreIndependentOfNetwork() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(ctx)
        store.clearCache()
        val bitmap = Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val png = ByteArrayOutputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
        bitmap.recycle()
        var requests = 0
        val engine = object : MangaSourceEngine {
            override val engineId = "fixture"
            override suspend fun test(source: SourceDescriptor): SourceTestReport = error("unused")
            override suspend fun search(source: SourceDescriptor, request: MangaSearchRequest): List<MangaSearchHit> = error("unused")
            override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail = error("unused")
            override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail): List<MangaChapter> = error("unused")
            override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter): List<MangaPageRef> = error("unused")
            override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray {
                requests++
                return png
            }
        }
        val source = SourceDescriptor("fixture-reader", "Fixture", "https://example.org", "{}", false)
        val session = MangaReaderSession(source, "r1", engine, "Fixture", "book",
            listOf(MangaChapter("Ch1", "/1", 0)), 0,
            (0..2).map { MangaPageRef(it, "https://example.org/$it.png") })
        try {
            store.image(session, 0).recycle()
            store.image(session, 0).recycle()
            assertEquals(1, requests)
            store.image(session, 0, refresh = true).recycle()
            assertEquals(2, requests)
            store.prefetch(session, 0)
            assertEquals(4, requests)
            store.image(session, 2).recycle()
            assertEquals(4, requests)
            store.image(session.copy(revision = "r2"), 0).recycle()
            assertEquals(5, requests)
            store.save(session, 2)
            assertEquals(2, MangaReaderStore(ctx).restore(session))
            assertEquals(2, MangaReaderStore(ctx).restore(session.copy(revision = "r2")))
        } finally {
            store.save(session, 0)
            store.clearCache()
        }
    }
    @Test fun concurrentRequestsForSamePageShareOneNetworkFetch() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(ctx)
        store.clearCache()
        val bytes = fixturePng()
        val requests = AtomicInteger()
        val engine = fixtureEngine {
            requests.incrementAndGet()
            delay(120)
            bytes
        }
        val session = fixtureSession(engine, "same-page-concurrency")

        try {
            val first = async(Dispatchers.IO) { store.image(session, 0).recycle() }
            val second = async(Dispatchers.IO) { store.image(session, 0).recycle() }
            first.await()
            second.await()
            assertEquals("Concurrent reads of one page must share the in-flight result", 1, requests.get())
        } finally {
            store.clearCache()
        }
    }

    @Test fun differentPagesLoadInParallelWithAtMostTwoConcurrentDownloads() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(ctx)
        store.clearCache()
        val bytes = fixturePng()
        val started = CountDownLatch(2)
        val release = CountDownLatch(1)
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val requests = AtomicInteger()
        val engine = fixtureEngine {
            requests.incrementAndGet()
            val now = active.incrementAndGet()
            peak.updateAndGet { previous -> maxOf(previous, now) }
            started.countDown()
            try {
                check(release.await(10, TimeUnit.SECONDS)) { "Timed out waiting for parallel image release" }
            } finally {
                active.decrementAndGet()
            }
            bytes
        }
        val session = fixtureSession(engine, "bounded-parallel-pages", pageCount = 16)
        val selected = mutableListOf<Int>()
        val stripes = mutableSetOf<Int>()
        for (index in session.pages.indices) {
            val stripe = (session.cacheKey(index).hashCode() and Int.MAX_VALUE) % 64
            if (stripes.add(stripe)) selected += index
            if (selected.size == 3) break
        }
        assertEquals("Fixture must contain three distinct page-lock stripes", 3, selected.size)

        try {
            val jobs = selected.map { index ->
                async(Dispatchers.IO) { store.image(session, index).recycle() }
            }
            val twoStarted = withContext(Dispatchers.IO) { started.await(3, TimeUnit.SECONDS) }
            release.countDown()
            jobs.forEach { it.await() }

            assertTrue("Two unrelated pages should start concurrently", twoStarted)
            assertEquals(3, requests.get())
            assertEquals("The shared download semaphore must cap concurrency at two", 2, peak.get())
        } finally {
            release.countDown()
            store.clearCache()
        }
    }

    @Test fun clearCachePreventsOlderInflightFetchFromRepopulatingCache() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(ctx)
        store.clearCache()
        val bytes = fixturePng()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val requests = AtomicInteger()
        val engine = fixtureEngine {
            if (requests.incrementAndGet() == 1) {
                started.complete(Unit)
                release.await()
            }
            bytes
        }
        val session = fixtureSession(engine, "cache-clear-race")

        try {
            val pending = async(Dispatchers.IO) { store.image(session, 0).recycle() }
            started.await()
            store.clearCache()
            release.complete(Unit)
            pending.await()

            // The first request began before clearCache(); it must not recreate the file.
            store.image(session, 0).recycle()
            assertEquals("A post-clear read must fetch again instead of seeing a stale cache write", 2, requests.get())
        } finally {
            release.complete(Unit)
            store.clearCache()
        }
    }

    private fun fixtureSession(engine: MangaSourceEngine, sourceId: String, pageCount: Int = 3): MangaReaderSession {
        val source = SourceDescriptor(sourceId, "Fixture", "https://example.org", "{}", false)
        val chapter = MangaChapter("Chapter 1", "https://example.org/chapter/1", 0)
        return MangaReaderSession(
            source, "revision-1", engine, "Fixture Book", "https://example.org/book",
            listOf(chapter), 0,
            (0 until pageCount).map { MangaPageRef(it, "https://example.org/page/$it.png") }
        )
    }

    private fun fixtureEngine(fetch: suspend (MangaPageRef) -> ByteArray): MangaSourceEngine =
        object : MangaSourceEngine {
            override val engineId = "fixture-parallel"
            override suspend fun test(source: SourceDescriptor): SourceTestReport = error("unused")
            override suspend fun search(source: SourceDescriptor, request: MangaSearchRequest): List<MangaSearchHit> = error("unused")
            override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail = error("unused")
            override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail): List<MangaChapter> = error("unused")
            override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter): List<MangaPageRef> = error("unused")
            override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray = fetch(page)
        }

    private fun fixturePng(): ByteArray {
        val bitmap = Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        return ByteArrayOutputStream().use { output ->
            try {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                output.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }
    }


    @Test fun repeatedBitmapLeaseChurnNeverExceedsOrLeaksTheWeightedPixelBudget() = runBlocking {
        val scheduler = ReaderImageDecodeScheduler(maxConcurrentDecodes = 3, maxPixelUnits = 8)
        val observedPeak = AtomicInteger()
        coroutineScope {
            val workers = (0 until 24).map { worker ->
                async(Dispatchers.Default) {
                    repeat(16) { iteration ->
                        val retainedPixels = ((worker + iteration) % 3 + 1) * 1_000_000L
                        val expectedPixels = retainedPixels +
                            if ((worker + iteration) % 2 == 0) 1_000_000L else 0L
                        val lease = decodeReaderBitmap(
                            expectedPixels = expectedPixels,
                            retainedPixels = retainedPixels,
                            scheduler = scheduler,
                        ) {
                            Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
                        }
                        delay(2)
                        lease.close()
                    }
                }
            }
            val monitor = launch {
                while (workers.any { !it.isCompleted }) {
                    observedPeak.updateAndGet { previous ->
                        maxOf(previous, scheduler.reservedPixelUnits)
                    }
                    delay(1)
                }
            }
            workers.awaitAll()
            monitor.cancelAndJoin()
        }

        assertTrue("The stress run must exercise actual reservations", observedPeak.get() > 0)
        assertTrue(
            "Concurrent and retained bitmaps must never exceed the configured weighted budget",
            observedPeak.get() <= scheduler.maxPixelUnits,
        )
        assertEquals(
            "All bitmap leases must return their memory reservation after churn",
            0,
            scheduler.reservedPixelUnits,
        )
    }

    @Test fun prefetchesTheNextTwoPagesSequentiallyAndCachesBoth() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(ctx)
        store.clearCache()
        val bytes = fixturePng()
        val active = AtomicInteger()
        val peak = AtomicInteger()
        val requests = AtomicInteger()
        val engine = fixtureEngine {
            requests.incrementAndGet()
            val now = active.incrementAndGet()
            peak.updateAndGet { previous -> maxOf(previous, now) }
            try {
                delay(25)
            } finally {
                active.decrementAndGet()
            }
            bytes
        }
        val session = fixtureSession(engine, "sequential-prefetch")

        try {
            store.prefetch(session, 0)

            assertEquals(2, requests.get())
            assertEquals("Speculative fetches must run one at a time", 1, peak.get())

            // Prefetched pages must be available from the encoded cache without new requests.
            store.image(session, 1).recycle()
            store.image(session, 2).recycle()
            assertEquals(2, requests.get())
        } finally {
            store.clearCache()
        }
    }


}
