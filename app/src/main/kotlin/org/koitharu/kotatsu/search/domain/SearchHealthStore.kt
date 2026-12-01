package org.koitharu.kotatsu.search.domain

import android.content.Context
import android.util.AtomicFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Call disk-mutating methods on IO. Opt-in is represented by the presence of the ledger file. */
@Singleton
class SearchHealthStore @Inject constructor(@ApplicationContext context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "search-health-v1.json"))
    private val ledger = SearchHealthLedger()
    private var initialized = false
    @Volatile internal var persistent = false
        private set
    @Volatile internal var storageFailed = false
        private set

    @Synchronized
    internal fun initialize() {
        if (initialized) return
        initialized = true
        if (!file.baseFile.exists() && !File(file.baseFile.path + ".bak").exists()) return
        try {
            val bytes = file.openRead().use { input ->
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val size = input.read(buffer)
                    if (size < 0) break
                    require(output.size() <= MAX_BYTES - size)
                    output.write(buffer, 0, size)
                }
                output.toByteArray()
            }
            ledger.restore(Json.decodeFromString<SearchHealthLedger.Disk>(bytes.toString(Charsets.UTF_8)),
                System.currentTimeMillis())
            persistent = true
        } catch (_: Exception) {
            ledger.clear()
            storageFailed = true
        }
    }

    @Synchronized
    internal fun record(source: SearchSourceIdentity, outcome: SearchOutcome, duration: Long, now: Long, failure: SearchFailure? = null) {
        initialize()
        ledger.record(source, outcome, duration, now, failure)
        if (persistent && outcome != SearchOutcome.CANCELLED) write(now)
    }

    internal fun summary(source: SearchSourceIdentity, now: Long) = ledger.summary(source, now)

    @Synchronized
    internal fun setPersistence(enabled: Boolean) {
        initialize()
        if (enabled) {
            persistent = true
            write(System.currentTimeMillis())
        } else {
            persistent = false
            file.delete()
            storageFailed = file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()
            ledger.clear()
        }
    }

    @Synchronized
    internal fun clear() {
        initialize()
        ledger.clear()
        if (persistent) write(System.currentTimeMillis())
        else {
            file.delete()
            storageFailed = file.baseFile.exists() || File(file.baseFile.path + ".bak").exists()
        }
    }

    private fun write(now: Long) {
        var stream: java.io.FileOutputStream? = null
        try {
            val bytes = Json.encodeToString(ledger.export(now)).toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_BYTES)
            val output = file.startWrite()
            stream = output
            output.write(bytes)
            file.finishWrite(output)
            storageFailed = false
        } catch (_: Exception) {
            stream?.let(file::failWrite)
            storageFailed = true
        }
    }

    private companion object {
        const val MAX_BYTES = 1024 * 1024
    }
}
