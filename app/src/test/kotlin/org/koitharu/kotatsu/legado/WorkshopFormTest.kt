package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class WorkshopFormTest {
    @Test fun templateMatchesExistingWorkshop() {
        val form = WorkshopForm()
        assertEquals(Json.parseToJsonElement(SourceWorkshop.template), Json.parseToJsonElement(form.json()))
        assertEquals(form, WorkshopForm.fromJson(form.json()))
    }

    @Test fun generatedRulesUseFixedExtractionTypes() {
        val form = WorkshopForm(url = "https://library.example/", bookList = "article.result",
            bookName = "h2", bookUrl = "a.details", content = "main .text")
        val raw = form.json()
        assertTrue(raw.contains("@css:article.result"))
        assertTrue(raw.contains("@css:h2@text"))
        assertTrue(raw.contains("@css:a.details@href"))
        assertTrue(raw.contains("@css:main .text@html"))
        assertTrue(SourceWorkshop.validate(raw).supportedSubset)
        assertEquals(form, WorkshopForm.fromJson(raw))
    }

    @Test fun optionalAuthorCanBeOmitted() {
        val form = WorkshopForm(author = "")
        assertFalse(form.json().contains("\"author\""))
        assertEquals(form, WorkshopForm.fromJson(form.json()))
    }

    @Test fun invalidOrUnrepresentableJsonCannotReplaceForm() {
        val raw = WorkshopForm().json()
        for (invalid in listOf(raw.replace("@css:a@href", "@css:a@text"),
            raw.replace("\"enabled\": true,", ""),
            raw.replace("@css:.book", "@js:alert(1)"))) {
            assertTrue(runCatching { WorkshopForm.fromJson(invalid) }.isFailure)
        }
    }

    @Test fun jsonEscapesUserSuppliedValues() {
        val form = WorkshopForm(name = "Novel \"A\"")
        assertEquals(form, WorkshopForm.fromJson(form.json()))
    }
}
