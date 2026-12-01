package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class OnlineProgressEvictionTest {
    @Test fun belowCapAndReplacementDoNotParseTimestamps() {
        val rows = linkedMapOf("a" to 2L, "b" to 1L)
        assertTrue(OnlineProgressEviction.keys(rows, "a", 2) { error("Unexpected parse") }.isEmpty())
        assertTrue(OnlineProgressEviction.keys(rows, "c", 3) { error("Unexpected parse") }.isEmpty())
    }

    @Test fun evictionParsesEachOtherRecordOnceAndPreservesTieOrder() {
        val rows = linkedMapOf("b" to 1L, "a" to 1L, "current" to 0L, "c" to 9L)
        var parsed = 0
        assertEquals(listOf("b", "a"), OnlineProgressEviction.keys(rows, "current", 2) { parsed++; it })
        assertEquals(3, parsed)
    }

    @Test fun evictionMatchesPreviousPolicyForInsertionAndReplacement() {
        val rows = linkedMapOf("a" to 7L, "b" to 0L, "c" to 7L, "d" to -1L)
        for (limit in 1..6) for (key in rows.keys + "new") {
            val older = rows.entries.filter { it.key != key }.sortedBy { it.value }
            val expected = older.take((older.size + 1 - limit).coerceAtLeast(0)).map { it.key }
            assertEquals(expected, OnlineProgressEviction.keys(rows, key, limit) { it })
        }
    }
}
