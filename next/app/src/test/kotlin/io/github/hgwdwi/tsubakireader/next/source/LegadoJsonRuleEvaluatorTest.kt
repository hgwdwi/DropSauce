package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class LegadoJsonRuleEvaluatorTest {
    @Test
    fun supportsPropertyUnionWildcardNegativeIndexAndRecursiveDescent() {
        val root = Json.parseToJsonElement(
            """{"data":{"collections":[{"title":"Collection"}],"articles":[{"title":"Article"}]},"items":[{"name":"first"},{"name":"last"}]}"""
        )
        val union = LegadoJsonRuleEvaluator.select(
            root, "$.data['collections','articles'][*]"
        )
        assertEquals(listOf("Collection", "Article"), union.map {
            LegadoJsonRuleEvaluator.value(it, "$.title")
        })
        assertEquals("last", LegadoJsonRuleEvaluator.value(root, "$.items[-1].name"))
        assertEquals(listOf("Collection", "Article"),
            LegadoJsonRuleEvaluator.values(root, "$..title"))
    }

    @Test
    fun interpolatesJsonValuesIntoDetailUrls() {
        val row = Json.parseToJsonElement("""{"id":42,"title":"Book"}""")
        assertEquals(
            "https://example.test/book/42",
            LegadoJsonRuleEvaluator.value(row, "https://example.test/book/{{$.id}}")
        )
    }

    @Test
    fun rejectsScriptFiltersAndMissingTemplateValues() {
        val root = Json.parseToJsonElement("""{"items":[{"name":"Book"}]}""")
        listOf("@js:result", "$.items[?(@.name == 'Book')]", "/book/{{$.missing}}").forEach { rule ->
            org.junit.Assert.assertTrue(rule, runCatching {
                LegadoJsonRuleEvaluator.value(root, rule)
            }.isFailure)
        }
    }
}
