package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.data.SourceDao
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class RemoteNovelSourceCatalogTest {
    private class FakeDao : SourceDao {
        val rows = mutableListOf<SourceRecordEntity>()
        override fun observeAll(): Flow<List<SourceRecordEntity>> = error("unused")
        override fun observeNovelSources(): Flow<List<SourceRecordEntity>> = error("unused")
        override suspend fun updateVerificationState(id: String, state: String) = error("unused")
        override suspend fun setEnabled(id: String, enabled: Boolean): Int = error("unused")
        override suspend fun count(): Int = rows.size
        override suspend fun getAll(): List<SourceRecordEntity> = rows.toList()
        override suspend fun insertIfAbsent(records: List<SourceRecordEntity>): List<Long> =
            records.map { record ->
                if (rows.any { it.id == record.id }) -1L else {
                    rows += record
                    rows.size.toLong()
                }
            }
        override suspend fun updateRecords(records: List<SourceRecordEntity>) = error("unused")
        override suspend fun deleteById(id: String) { rows.removeAll { it.id == id } }
    }

    @Test fun catalogLinksAreHttpsAndUnique() {
        val entries = RemoteNovelSourceCatalog.entries
        assertEquals(entries.size, entries.map { it.id }.distinct().size)
        assertTrue(entries.all { it.sourcePackUrl.startsWith("https://raw.githubusercontent.com/") })
        assertTrue(entries.any { it.id == "wenku8" })
        assertTrue(entries.any { it.id == "lk-lightnovel" })
        assertTrue(entries.any { it.id == "esjzone" })
        assertTrue(entries.any { it.id == "bilinovel" })
        assertTrue(entries.any { it.id == "masiro" })
    }

    @Test fun importsOnlyTheNamedSourceAndKeepsItDisabled() = runBlocking {
        val preset = RemoteNovelSourceCatalog.entries.first()
        val source = """
            [{
              "bookSourceName":"轻小说文库",
              "bookSourceType":0,
              "bookSourceUrl":"https://example.org/",
              "searchUrl":"/search?q={{key}}",
              "ruleSearch":{"bookList":"div.book","name":"a@text","bookUrl":"a@href"},
              "ruleToc":{"chapterList":"a.chapter","chapterName":"a@text","chapterUrl":"a@href"},
              "ruleContent":{"content":"#content@html"}
            }]
        """.trimIndent().encodeToByteArray()
        val importer = RemoteNovelSourceImporter(RemoteSourcePackTransport { source })
        val dao = FakeDao()
        val report = importer.importPreset(preset, dao)
        assertEquals(1, report.inserted)
        assertEquals("BASIC_CSS_GET", report.compatibility)
        assertFalse(dao.rows.single().enabled)
        assertEquals("IMPORTED_UNVERIFIED", dao.rows.single().verificationState)
    }

    @Test fun refusesUnexpectedSourceNamesAndUnregisteredPresets() = runBlocking {
        val source = """[{"bookSourceName":"Other","bookSourceType":0,"bookSourceUrl":"https://example.org"}]"""
            .encodeToByteArray()
        val preset = RemoteNovelSourceCatalog.entries.first()
        val importer = RemoteNovelSourceImporter(RemoteSourcePackTransport { source })
        assertTrue(runCatching { runBlocking { importer.importPreset(preset, FakeDao()) } }.isFailure)
        val unregistered = preset.copy(id = "untrusted")
        assertTrue(runCatching { runBlocking { importer.importPreset(unregistered, FakeDao()) } }.isFailure)
    }
}
