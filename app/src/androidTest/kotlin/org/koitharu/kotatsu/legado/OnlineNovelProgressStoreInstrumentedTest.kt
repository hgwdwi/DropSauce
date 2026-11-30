package org.koitharu.kotatsu.legado

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class OnlineNovelProgressStoreInstrumentedTest {

    @Test fun roundTripAcrossStoreInstancesAndRemove() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = "https://example.com/" + UUID.randomUUID()
        val book = "https://example.com/book"
        val position = OnlineNovelSession.Position("https://example.com/chapter/2", 123, 7)
        val store = OnlineNovelProgressStore(context)
        try {
            assertNull(store.load(source, book))
            assertTrue(store.save(source, book, position))
            assertEquals(position, OnlineNovelProgressStore(context).load(source, book))
            assertTrue(store.remove(source, book))
            assertNull(store.load(source, book))
        } finally {
            store.remove(source, book)
        }
        Unit
    }

    @Test fun exposesCheckpointTimeWithoutChangingPosition() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = "https://example.com/" + UUID.randomUUID()
        val book = "https://example.com/book"
        val position = OnlineNovelSession.Position("https://example.com/chapter/3", 42, 2)
        val store = OnlineNovelProgressStore(context)
        try {
            assertNull(store.loadRecord(source, book))
            val before = System.currentTimeMillis()
            assertTrue(store.save(source, book, position))
            val after = System.currentTimeMillis()
            val record = requireNotNull(store.loadRecord(source, book))
            assertEquals(position, record.position)
            assertTrue(requireNotNull(record.updatedAt) in before..after)
            assertEquals(record, store.loadRecord(source, book))
        } finally {
            store.remove(source, book)
        }
        Unit
    }

    @Test fun booksAndSourcesHaveIndependentPositions() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val source = "https://example.com/" + UUID.randomUUID()
        val otherSource = "$source/other"
        val book = "https://example.com/book"
        val otherBook = "$book/other"
        val store = OnlineNovelProgressStore(context)
        val first = OnlineNovelSession.Position("https://example.com/chapter/1", 10)
        val second = OnlineNovelSession.Position("https://example.com/chapter/2", 20)
        try {
            assertTrue(store.save(source, book, first))
            assertTrue(store.save(source, otherBook, second))
            assertTrue(store.save(otherSource, book, second))
            assertEquals(first, store.load(source, book))
            assertEquals(second, store.load(source, otherBook))
            assertEquals(second, store.load(otherSource, book))
        } finally {
            store.remove(source, book)
            store.remove(source, otherBook)
            store.remove(otherSource, book)
        }
        Unit
    }
}
