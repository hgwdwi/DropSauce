package io.github.hgwdwi.tsubakireader.next.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MangaSourcePackImporterTest {

    private val validSource = """
        {
          "schema": "tsubaki-manga-source",
          "schemaVersion": "1",
          "name": "Fixture Manga",
          "baseUrl": "https://manga.example.test/",
          "search": {"url": "/search?q={{keyword}}&page={{page}}", "itemSelector": ".comic"},
          "detail": {"title": "h1@text"},
          "chapters": {"itemSelector": ".chapters a", "title": "@text", "url": "@href"},
          "pages": {"itemSelector": ".page img", "imageUrl": "@data-src"}
        }
    """.trimIndent()

    @Test
    fun importsNativeMangaSourcesIntoSeparateDisabledClassification() {
        val bytes = "[$validSource]".toByteArray()

        val (records, invalidUrls) = MangaSourcePackImporter.parse(bytes)

        assertEquals(1, records.size)
        assertEquals(0, invalidUrls)
        assertEquals("MANGA_NATIVE_JSON", records.single().classification)
        assertEquals("NATIVE_MANGA_CSS_V1", records.single().ruleCompatibility)
        assertEquals("Fixture Manga", records.single().name)
        assertFalse(records.single().enabled)
        assertFalse(records.single().originalEnabled)
        assertEquals("IMPORTED_UNVERIFIED", records.single().verificationState)
        assertTrue(records.single().rawJson.contains("tsubaki-manga-source"))
    }

    @Test
    fun rejectsLegadoSourceExportsInsteadOfMixingEngineFamilies() {
        val legado = """[{"bookSourceName":"Novel","bookSourceUrl":"https://novel.example.test/","bookSourceType":0}]"""

        val failure = runCatching {
            MangaSourcePackImporter.parse(legado.toByteArray())
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure?.message.orEmpty().contains("不会自动转换 Legado"))
    }

    @Test
    fun rejectsUnsupportedSchemaVersionAndOversizedPacks() {
        val wrongVersion = validSource.replace(
            """"schemaVersion": "1"""",
            """"schemaVersion": "2""""
        )
        val versionFailure = runCatching {
            MangaSourcePackImporter.parse("[$wrongVersion]".toByteArray())
        }.exceptionOrNull()
        assertTrue(versionFailure is IllegalArgumentException)

        val oversized = ByteArray(MangaSourcePackImporter.MAX_BYTES + 1) { ' '.code.toByte() }
        val sizeFailure = runCatching {
            MangaSourcePackImporter.parse(oversized)
        }.exceptionOrNull()
        assertTrue(sizeFailure is IllegalArgumentException)
    }
}
