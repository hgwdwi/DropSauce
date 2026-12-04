package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SourceWorkshopTest {
    @get:Rule val directory = TemporaryFolder()

    private val raw = SourceWorkshop.template.replace("example.invalid", "library.example")

    @Test fun validatesTemplateButCannotSaveExampleHost() {
        assertTrue(SourceWorkshop.validate(SourceWorkshop.template).supportedSubset)
        assertFalse(SourceWorkshop.canSave(SourceWorkshop.validate(SourceWorkshop.template)))
        assertTrue(SourceWorkshop.canSave(SourceWorkshop.validate(raw)))
    }

    @Test fun validatesAllThreeOfflineStages() {
        val result = SourceWorkshop.test(raw,
            """<div class="book"><a href="/book">Novel</a><span class="author">Writer</span></div>""",
            """<div class="chapter"><a href="/chapter">Chapter 1</a></div>""",
            """<div id="content"><p>Readable text.</p><script>alert(1)</script></div>""")
        assertEquals(1, result.books)
        assertEquals(1, result.chapters)
        assertEquals("Novel", result.title)
        assertEquals("Readable text.", result.preview)
    }

    @Test fun rejectsExternalSearchAndUnsupportedRules() {
        for (invalid in listOf(raw.replace("/search?q=", "https://other.example/search?q="),
            raw.replace("https://library.example", "http://library.example"),
            raw.replace("@css:.book", "@js:script"),
            raw.replace("@css:a@href", "@css:a@text"),
            raw.replace("@css:#content@html", "@css:#content@text"))) {
            assertTrue(runCatching { SourceWorkshop.validate(invalid) }.isFailure)
        }
    }

    @Test fun rejectsMissingOrCrossOriginFixtureResults() {
        val result = runCatching {
            SourceWorkshop.test(raw, """<div class="book"><a href="https://other.example/book">Book</a></div>""",
                """<div class="chapter"><a href="/chapter">Chapter</a></div>""", "<div id='content'>Text</div>")
        }
        assertTrue(result.isFailure)
    }

    @Test fun newSourceCannotReplaceExistingCanonicalEndpoint() {
        val store = LegadoSourceStore(directory.root)
        store.createFromWorkshop(raw)
        assertEquals(1, store.list().size)
        assertTrue(runCatching {
            store.createFromWorkshop(raw.replace("My novel source", "Replacement").replace("library.example/", "library.example"))
        }.isFailure)
        assertEquals("My novel source", store.list().single().name)
    }

    @Test fun exportedDraftRoundTripsThroughProductionImportDisabled() {
        val original = SourceWorkshop.validate(raw)
        val exported = SourceWorkshop.exportDraft(raw)
        val imported = LegadoSourcePreflight.inspect(exported).single()
        assertFalse(imported.enabled)
        assertTrue(imported.supportedSubset)
        assertEquals(original.name, imported.name)
        assertEquals(original.url, imported.url)
        assertEquals(original.original - "enabled", imported.original - "enabled")
        assertTrue(SourceWorkshop.validate(raw).enabled)
    }

    @Test fun exportRejectsExampleHostAndInvalidDraft() {
        assertTrue(runCatching { SourceWorkshop.exportDraft(SourceWorkshop.template) }.isFailure)
        assertTrue(runCatching { SourceWorkshop.exportDraft(raw.replace("@css:.book", "@js:script")) }.isFailure)
    }
}
