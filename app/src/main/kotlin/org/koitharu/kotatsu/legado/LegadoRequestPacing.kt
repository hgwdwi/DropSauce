package org.koitharu.kotatsu.legado

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl

/**
 * Conservative pacing subset, not Legado's full concurrency scheduler.
 * "1000" is a minimum inter-admission interval in ms; "6/1200" is
 * evenly paced with ceil(1200 / 6) ms instead of permitting a burst.
 */
internal object LegadoRequestRate {
    private val pattern = Regex("""([1-9][0-9]{0,4})(?:/([1-9][0-9]{0,4}))?""")

    fun parse(value: JsonElement?): Long? {
        if (value == null || value is JsonNull) return null
        require(value is JsonPrimitive) { "Expected literal request rate" }
        val raw = value.content.trim()
        if (value.isString && raw.isEmpty()) return null
        val match = requireNotNull(pattern.matchEntire(raw)) { "Unsupported request rate format" }
        val first = match.groupValues[1].toLong()
        val second = match.groupValues[2]
        if (second.isEmpty()) {
            require(first in 1..60_000) { "Request interval out of bounds" }
            return first
        }
        val window = second.toLong()
        require(first in 1..100 && window in 1..60_000) { "Request rate window out of bounds" }
        return (window + first - 1) / first
    }
}

/** A monotonic, coroutine-cancellable request admission gate; does not hold the network call. */
internal class LegadoRequestPacer(
    intervalMs: Long,
    private val nowNanos: () -> Long = System::nanoTime,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
) {
    private val mutex = Mutex()
    @Volatile private var interval = intervalMs
    private var lastAdmission: Long? = null

    init { require(intervalMs in 1..60_000) }

    @Synchronized fun tighten(intervalMs: Long) {
        require(intervalMs in 1..60_000)
        interval = maxOf(interval, intervalMs)
    }

    suspend fun awaitTurn() = mutex.withLock {
        while (true) {
            val now = nowNanos()
            val last = lastAdmission
            val remaining = if (last == null) 0L else interval * 1_000_000L - (now - last)
            if (remaining <= 0) {
                lastAdmission = now
                return@withLock
            }
            sleep((remaining + 999_999L) / 1_000_000L)
        }
    }
}

/**
 * Configured sources share a gate by canonical HTTP origin, including readers
 * created before a rate was registered. The strictest registered interval is
 * retained for the process lifetime. A bounded registry never evicts active gates.
 */
internal object LegadoRequestPacingRegistry {
    private data class Origin(val scheme: String, val host: String, val port: Int)
    private val gates = HashMap<Origin, LegadoRequestPacer>()
    private const val MAX_ORIGINS = 2048

    private fun key(url: HttpUrl) = Origin(url.scheme, url.host, url.port)

    @Synchronized fun register(url: HttpUrl, intervalMs: Long?) {
        if (intervalMs == null) return
        val key = key(url)
        val current = gates[key]
        if (current != null) {
            current.tighten(intervalMs)
        } else {
            require(gates.size < MAX_ORIGINS) { "Request pacing registry capacity exceeded" }
            gates[key] = LegadoRequestPacer(intervalMs)
        }
    }

    @Synchronized private fun gate(url: HttpUrl): LegadoRequestPacer? = gates[key(url)]

    suspend fun awaitTurn(url: HttpUrl) {
        gate(url)?.awaitTurn()
    }
}
