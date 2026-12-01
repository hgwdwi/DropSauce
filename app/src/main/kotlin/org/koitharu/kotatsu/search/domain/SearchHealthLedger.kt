package org.koitharu.kotatsu.search.domain

import kotlinx.serialization.Serializable
import java.security.MessageDigest

/** No queries, URLs, credentials, result titles or error messages are retained. */
internal class SearchHealthLedger {
    @Serializable
    data class Sample(val outcome: String, val durationMs: Long, val epochMs: Long, val failure: String? = null)
    @Serializable
    data class Entry(val key: String, val samples: List<Sample>)
    @Serializable
    data class Disk(val version: Int = 1, val entries: List<Entry> = emptyList())
    data class Summary(val health: SourceHealthSnapshot, val empty: Int, val failed: Int,
        val medianMs: Long?, val p95Ms: Long?, val lastObservedMs: Long?, val lastFailure: SearchFailure? = null)

    private val histories = linkedMapOf<String, MutableList<Sample>>()

    @Synchronized
    fun record(source: SearchSourceIdentity, outcome: SearchOutcome, duration: Long, now: Long, failure: SearchFailure? = null) {
        if (outcome == SearchOutcome.CANCELLED || failure == SearchFailure.CANCELLED || now < 0 || duration < 0) return
        prune(now)
        val key = key(source)
        val list = histories.remove(key) ?: mutableListOf()
        list.add(Sample(outcome.name, duration.coerceAtMost(600_000L), now,
            failure?.name?.takeIf { outcome == SearchOutcome.FAILED || outcome == SearchOutcome.TIMEOUT }))
        histories[key] = list.takeLast(WINDOW).toMutableList()
        while (histories.size > MAX_SOURCES) histories.remove(histories.keys.first())
    }

    @Synchronized
    fun summary(source: SearchSourceIdentity, now: Long): Summary {
        prune(now)
        val samples = histories[key(source)].orEmpty()
        val health = SearchSourceHealth(windowSize = WINDOW, maxSources = 1)
        samples.forEach { health.record(source, SearchOutcome.valueOf(it.outcome), it.durationMs, it.epochMs) }
        // Latency percentiles describe successful requests, not timeout durations.
        val times = samples.filter { it.outcome == "RESULTS" || it.outcome == "EMPTY" }
            .map { it.durationMs }.sorted()
        fun percentile(p: Double): Long? = if (times.isEmpty()) null
            else times[(kotlin.math.ceil(p * times.size).toInt() - 1).coerceIn(times.indices)]
        return Summary(health.snapshot(source), samples.count { it.outcome == "EMPTY" },
            samples.count { it.outcome == "FAILED" }, percentile(0.5), percentile(0.95), samples.lastOrNull()?.epochMs,
            samples.lastOrNull()?.failure?.let { SearchFailure.valueOf(it) })
    }

    @Synchronized
    fun export(now: Long): Disk {
        prune(now)
        return Disk(entries = histories.map { (key, values) -> Entry(key, values.toList()) })
    }

    @Synchronized
    fun restore(disk: Disk, now: Long) {
        require(disk.version == 1 && disk.entries.size <= MAX_SOURCES)
        require(disk.entries.map { it.key }.distinct().size == disk.entries.size)
        disk.entries.forEach { entry ->
            require(entry.key.matches(Regex("[0-9a-f]{64}")) && entry.samples.size <= WINDOW)
            require(entry.samples.all { it.outcome in OUTCOMES && it.durationMs in 0..600_000L && it.epochMs >= 0 &&
                (it.failure == null || (it.outcome in setOf("FAILED", "TIMEOUT") &&
                    SearchFailure.entries.any { kind -> kind.name == it.failure && kind != SearchFailure.CANCELLED })) })
        }
        histories.clear()
        disk.entries.forEach { histories[it.key] = it.samples.toMutableList() }
        prune(now)
    }

    @Synchronized
    fun clear() = histories.clear()

    private fun prune(now: Long) {
        val oldest = (now - RETENTION_MS).coerceAtLeast(0)
        val iterator = histories.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            entry.value.removeAll { it.epochMs < oldest || it.epochMs > now }
            if (entry.value.isEmpty()) iterator.remove()
        }
    }

    companion object {
        const val WINDOW = 20
        const val MAX_SOURCES = 256
        const val RETENTION_MS = 30L * 24 * 60 * 60 * 1000
        private val OUTCOMES = setOf("RESULTS", "EMPTY", "FAILED", "TIMEOUT")
        internal fun key(source: SearchSourceIdentity): String {
            val fields = listOf(source.engine.name, source.namespace, source.id)
            val encoded = fields.joinToString("") { "${it.length}:$it" }
            return MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        }
    }
}
