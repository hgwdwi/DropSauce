package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId

/** Bounded synthetic JVM baseline, not a device benchmark or timing pass/fail gate. */
class OnlineShelfPerformanceBaselineTest {
    private val zone = ZoneId.of("UTC")
    private val now = Instant.parse("2026-12-01T12:00:00Z").toEpochMilli()

    private fun fixture(size: Int) = List(size) { i ->
        val even = i % 2 == 0
        OnlineNovelShelfQuery.Metadata(
            OnlineNovelShelfStore.Entry(
                "https://example.invalid", "a".repeat(64),
                "https://example.invalid/book/$i", "Title $i", "Author ${i % 7}",
                now - i * 1000L, if (even) "Reading" else null,
                if (even) listOf("common", "fiction") else emptyList(),
            ),
            if (i % 5 != 0) "Fixture" else null,
            i % 3 != 0, now - i * 60_000L,
        )
    }

    @Test fun shelfQueryAndSmartCountsBaseline() {
        for (size in listOf(20, 200)) {
            val rows = fixture(size)
            fun query() = OnlineNovelShelfQuery.select(rows, "common",
                OnlineNovelShelfQuery.Status.ALL, OnlineNovelShelfQuery.Sort.TITLE,
                "Reading", "common") { it }
            fun counts() = OnlineSmartShelf.summarize(rows, now, zone).counts
            val expected = rows.filter { "common" in it.entry.labels }
                .sortedBy { it.entry.title.lowercase(java.util.Locale.ROOT) }
            assertEquals(expected, query())
            assertEquals(size, counts().getValue(OnlineSmartShelf.Collection.ALL))
            assertEquals(size / 2, counts().getValue(OnlineSmartShelf.Collection.UNGROUPED))
            assertEquals(size / 5, counts().getValue(OnlineSmartShelf.Collection.SOURCE_UNAVAILABLE))
            repeat(30) { query(); counts() }
            fun sample(block: () -> Any): List<Long> = List(50) {
                val start = System.nanoTime()
                val result = block()
                val elapsed = System.nanoTime() - start
                // Consume outputs outside the timing window.
                require(result is List<*> || result is Map<*, *>)
                elapsed
            }.sorted()
            fun report(name: String, values: List<Long>) {
                println("RC18_BASELINE size=$size operation=$name n=${values.size} median_ns=${(values[24] + values[25]) / 2} p90_ns=${values[44]}")
            }
            report("query", sample(::query))
            report("smart_counts", sample(::counts))
        }
    }
}
