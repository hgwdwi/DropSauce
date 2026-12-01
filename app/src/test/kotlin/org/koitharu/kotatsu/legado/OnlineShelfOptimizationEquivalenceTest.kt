package org.koitharu.kotatsu.legado

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class OnlineShelfOptimizationEquivalenceTest {
    private val now = Instant.parse("2026-03-10T12:00:00Z").toEpochMilli()
    private fun rows(zone: ZoneId): List<OnlineNovelShelfQuery.Metadata> {
        val edge = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().minusDays(6)
            .atStartOfDay(zone).toInstant().toEpochMilli()
        val times = listOf(null, 0L, edge - 1, edge, now, now + 1)
        val titles = listOf("İstanbul", "Straße", "Σίσυφος", "かな", "中文", "Mixed CASE")
        val authors = listOf(null, "", " ", "İ", "i", "Author")
        return List(200) { i ->
            val time = times[(i / 3) % times.size]
            OnlineNovelShelfQuery.Metadata(
                OnlineNovelShelfStore.Entry("https://example.invalid", "a".repeat(64),
                    "https://example.invalid/book/$i", titles[i % titles.size],
                    authors[(i / 2) % authors.size], time ?: 1L,
                    if (i % 2 == 0) "Reading" else null,
                    if (i % 4 == 0) listOf("Fantasy", "Σ") else emptyList()),
                if (i % 5 == 0) null else "Fixture", i % 3 != 0, time,
            )
        }
    }

    private fun referenceSmart(m: OnlineNovelShelfQuery.Metadata,
                               c: OnlineSmartShelf.Collection, zone: ZoneId): Boolean {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val from = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        fun recent(value: Long?) = value != null && value > 0 && value in from..now
        val available = m.sourceName != null
        return when (c) {
            OnlineSmartShelf.Collection.ALL -> true
            OnlineSmartShelf.Collection.CONTINUE -> available && m.hasPosition
            OnlineSmartShelf.Collection.NOT_STARTED -> available && !m.hasPosition
            OnlineSmartShelf.Collection.RECENT_7_DAYS -> available && m.hasPosition && recent(m.updatedAt)
            OnlineSmartShelf.Collection.ADDED_7_DAYS -> recent(m.entry.addedAt)
            OnlineSmartShelf.Collection.UNGROUPED -> m.entry.group == null
            OnlineSmartShelf.Collection.SOURCE_UNAVAILABLE -> !available
        }
    }

    @Test fun singlePassCountsAndSelectionMatchReferenceAcrossCivilDayBoundaries() {
        for (zone in listOf(ZoneId.of("UTC"), ZoneId.of("Asia/Tokyo"), ZoneId.of("America/New_York"))) {
            val rows = rows(zone)
            val summary = OnlineSmartShelf.summarize(rows, now, zone)
            for (collection in OnlineSmartShelf.Collection.entries) {
                val expected = rows.filter { referenceSmart(it, collection, zone) }
                assertEquals(expected.size, summary.counts.getValue(collection))
                assertEquals(expected, OnlineSmartShelf.select(rows, collection, now, zone) { it })
            }
        }
    }

    private fun referenceQuery(items: List<OnlineNovelShelfQuery.Metadata>, query: String,
        status: OnlineNovelShelfQuery.Status, sort: OnlineNovelShelfQuery.Sort,
        group: String?, label: String?): List<OnlineNovelShelfQuery.Metadata> {
        val term = query.trim()
        val matching = items.filter { m ->
            (term.isEmpty() || listOf(m.entry.title, m.entry.author, m.sourceName, m.entry.group)
                .any { it?.contains(term, ignoreCase = true) == true } ||
                m.entry.labels.any { it.contains(term, ignoreCase = true) }) &&
                (label == null || if (label.isEmpty()) m.entry.labels.isEmpty() else label in m.entry.labels) &&
                (group == null || m.entry.group.orEmpty() == group) &&
                when (status) {
                    OnlineNovelShelfQuery.Status.ALL -> true
                    OnlineNovelShelfQuery.Status.HAS_POSITION -> m.hasPosition
                    OnlineNovelShelfQuery.Status.NO_POSITION -> !m.hasPosition
                    OnlineNovelShelfQuery.Status.UNAVAILABLE -> m.sourceName == null
                }
        }
        val order: Comparator<OnlineNovelShelfQuery.Metadata> = when (sort) {
            OnlineNovelShelfQuery.Sort.RECENT -> compareByDescending { it.updatedAt ?: 0L }
            OnlineNovelShelfQuery.Sort.ADDED -> compareByDescending { it.entry.addedAt }
            OnlineNovelShelfQuery.Sort.TITLE -> compareBy { it.entry.title.lowercase(Locale.ROOT) }
            OnlineNovelShelfQuery.Sort.AUTHOR -> compareBy<OnlineNovelShelfQuery.Metadata> { it.entry.author.isNullOrBlank() }
                .thenBy { it.entry.author.orEmpty().lowercase(Locale.ROOT) }
        }
        return matching.sortedWith(order.thenByDescending { it.entry.addedAt }
            .thenBy { it.entry.title.lowercase(Locale.ROOT) }
            .thenBy { it.entry.sourceUrl }.thenBy { it.entry.bookUrl })
    }

    @Test fun optimizedQueryMatchesReferenceForUnicodeAndFilterCombinations() {
        val rows = rows(ZoneId.of("UTC"))
        for (term in listOf("", " i ", "σ", "ß", "かな", "中文", "FANTASY", "missing"))
            for (status in OnlineNovelShelfQuery.Status.entries)
                for (sort in OnlineNovelShelfQuery.Sort.entries)
                    for (group in listOf(null, "", "Reading"))
                        for (label in listOf(null, "", "Fantasy")) {
                            assertEquals(referenceQuery(rows, term, status, sort, group, label),
                                OnlineNovelShelfQuery.select(rows, term, status, sort, group, label) { it })
                        }
    }
}
