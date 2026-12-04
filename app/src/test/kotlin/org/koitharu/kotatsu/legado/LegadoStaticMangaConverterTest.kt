package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegadoStaticMangaConverterTest {
    private fun fixture(): JsonObject = Json.parseToJsonElement("""
        {
          "bookSourceName": "Synthetic manga",
          "bookSourceUrl": "https://comics.test/",
          "bookSourceType": 2,
          "searchUrl": "/search?q={{key}}",
          "ruleSearch": {"bookList":"@css:.book","name":"@css:a@text","bookUrl":"@css:a@href"},
          "ruleToc": {"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
          "ruleContent": {"content":"@css:.reader img@data-src"}
        }
    """.trimIndent()) as JsonObject

    private fun replaceGroup(group: String, key: String, value: String): JsonObject {
        val item = fixture()
        return JsonObject(item + (group to JsonObject((item[group] as JsonObject) +
            (key to JsonPrimitive(value)))))
    }

    @Test fun convertsAndPreviewsAllThreeStages() {
        val input = fixture()
        val raw = LegadoStaticMangaConverter.convert(input)
        val preview = MangaWorkshopSource.preview(raw,
            """<div class="book"><a href="/work/1">Work</a></div>""",
            """<div class="chapter"><a href="/chapter/1">One</a></div>""",
            """<div class="reader"><img data-src="/images/1.png"><img data-src="/images/2.png"></div>""")
        assertEquals("Work", preview.works.single().title)
        assertEquals("https://comics.test/chapter/1", preview.chapters.single().url)
        assertEquals(listOf("https://comics.test/images/1.png", "https://comics.test/images/2.png"), preview.pages)
        assertEquals(fixture(), input)
    }

    @Test fun rejectsAmbiguousMediaAndDynamicRequests() {
        val item = fixture()
        for (invalid in listOf(
            JsonObject(item + ("bookSourceType" to JsonPrimitive(0)) +
                ("bookSourceGroup" to JsonPrimitive("漫画"))),
            JsonObject(item + ("searchUrl" to JsonPrimitive("/search?q={{key}}&page={{page}}"))),
            JsonObject(item + ("searchUrl" to JsonPrimitive("//foreign.test/search?q={{key}}"))),
            JsonObject(item + ("header" to JsonPrimitive("dynamic header"))),
            JsonObject(item + ("loginUrl" to JsonPrimitive("/login")))
        )) assertTrue(runCatching { LegadoStaticMangaConverter.convert(invalid) }.isFailure)
    }

    @Test fun rejectsUnsupportedStageSemantics() {
        for (invalid in listOf(
            replaceGroup("ruleSearch", "name", "@js:dynamic"),
            replaceGroup("ruleSearch", "bookUrl", "@css:a@text"),
            replaceGroup("ruleToc", "chapterList", "-@css:.chapter"),
            replaceGroup("ruleToc", "nextTocUrl", "@css:a@href"),
            replaceGroup("ruleContent", "content", "@css:.reader img@html"),
            replaceGroup("ruleContent", "replaceRegex", "scripted"),
            replaceGroup("ruleContent", "content", "@css:img:nth-child(2)@src")
        )) assertTrue(runCatching { LegadoStaticMangaConverter.convert(invalid) }.isFailure)
    }

    @Test fun convertedSourceStillRejectsForeignImageOrigin() {
        val raw = LegadoStaticMangaConverter.convert(fixture())
        assertTrue(runCatching {
            MangaWorkshopSource.preview(raw,
                """<div class="book"><a href="/work/1">Work</a></div>""",
                """<div class="chapter"><a href="/chapter/1">One</a></div>""",
                """<div class="reader"><img data-src="https://foreign.test/1.png"></div>""")
        }.isFailure)
    }

    @Test fun convertedEntryIsSeparateDisabledAndRequiresExplicitEnable() {
        val directory = java.nio.file.Files.createTempDirectory("manga-conversion-test").toFile()
        try {
            val input = fixture()
            val raw = LegadoStaticMangaConverter.convert(input)
            val registry = MangaWorkshopRegistry(directory)
            val entry = registry.create(raw, "")
            assertEquals(false, entry.enabled)
            assertEquals(entry, MangaWorkshopRegistry(directory).list().single())
            assertTrue(runCatching { registry.requireEnabled(entry) }.isFailure)
            assertTrue(runCatching { registry.create(raw, "") }.isFailure)
            assertEquals(fixture(), input)
            val enabled = registry.setEnabled(entry, true)
            registry.requireEnabled(enabled)
            assertTrue(runCatching { registry.requireEnabled(entry) }.isFailure)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test fun batchSaveSkipsDuplicatesAndNeverEnablesOrOverwritesExistingEntries() {
        val dir = java.nio.file.Files.createTempDirectory("batch-manga").toFile()
        try {
            val registry = MangaWorkshopRegistry(dir)
            val raw = LegadoStaticMangaConverter.convert(fixture())
            val next = raw.replace("comics.test", "second.test")
            val existing = registry.setEnabled(registry.create(raw, ""), true)
            val result = registry.createDisabledBatch(listOf(raw, next, next))
            assertEquals(1, result.saved)
            assertEquals(2, result.duplicates)
            assertEquals(existing, registry.list().first())
            assertEquals(false, registry.list().last().enabled)
            assertEquals(2, MangaWorkshopRegistry(dir).list().size)
        } finally { dir.deleteRecursively() }
    }

    @Test fun invalidBatchDoesNotPartiallyWrite() {
        val dir = java.nio.file.Files.createTempDirectory("batch-manga-invalid").toFile()
        try {
            val registry = MangaWorkshopRegistry(dir)
            val raw = LegadoStaticMangaConverter.convert(fixture())
            assertTrue(runCatching { registry.createDisabledBatch(listOf(raw, "{}")) }.isFailure)
            assertTrue(registry.list().isEmpty())
        } finally { dir.deleteRecursively() }
    }

    @Test fun batchReviewRejectsStaleSourceSnapshot() {
        val original = fixture()
        val source = LegadoSourcePreflight.inspect(original.toString()).single()
        val reviewed = MangaBatchConversionReview.inspect(listOf(source))
        assertEquals(1, reviewed.size)
        assertEquals(listOf(LegadoStaticMangaConverter.convert(original)),
            MangaBatchConversionReview.selectedRaw(reviewed, listOf(source)))
        val changed = source.copy(original = JsonObject(original +
            ("bookSourceName" to JsonPrimitive("Changed"))))
        assertTrue(runCatching { MangaBatchConversionReview.selectedRaw(reviewed, listOf(changed)) }.isFailure)
        assertTrue(runCatching { MangaBatchConversionReview.selectedRaw(reviewed, emptyList()) }.isFailure)
    }
}
