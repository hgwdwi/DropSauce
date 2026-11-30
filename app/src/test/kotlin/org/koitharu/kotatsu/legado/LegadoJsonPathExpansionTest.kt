package org.koitharu.kotatsu.legado

import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class LegadoJsonPathExpansionTest {
    private val root = Json.parseToJsonElement("""
        {"books":[
          {"title":"A","active":true,"score":3,"meta":{"kind":"novel"}},
          {"title":"B","active":false,"score":10,"meta":{"kind":"comic"}},
          {"title":"C","active":true,"score":"10","meta":{"kind":"novel"}},
          {"title":"D","active":null,"score":2},
          {"title":"E","score":10.0}
        ],"a,b":"comma","x]y":"bracket","title":"Root"}
    """.trimIndent())

    private fun values(path: String, input: JsonElement = root): List<String> =
        LegadoJsonPath.parse(path).select(input).map { it.jsonPrimitive.content }

    @Test fun literalFiltersKeepTypesAndSupportNestedProperties() {
        assertEquals(listOf("A", "C"), values("$.books[?(@.active == true)].title"))
        assertEquals(listOf("A", "C"), values("$.books[?(@.meta.kind == 'novel')].title"))
        assertEquals(listOf("D"), values("$.books[?(@.active == null)].title"))
        assertEquals(listOf("B", "E"), values("$.books[?(@.score == 10)].title"))
        assertEquals(listOf("C"), values("$.books[?(@.score == '10')].title"))
        assertEquals(listOf("B", "D"), values("$.books[?(@.active != true)].title"))
    }

    @Test fun numericComparisonsDoNotCoerceStrings() {
        assertEquals(listOf("B", "E"), values("$.books[?(@.score >= 10)].title"))
        assertEquals(listOf("D"), values("$.books[?(@.score < 3)].title"))
        assertEquals(listOf("A", "B", "E"), values("$.books[?(@.score > 2)].title"))
        assertEquals(listOf("A", "D"), values("$.books[?(@.score <= 3)].title"))
    }

    @Test fun propertyUnionPreservesRequestedOrderAndQuotedDelimiters() {
        assertEquals(listOf("bracket", "Root", "comma"), values("$['x]y','title','a,b']"))
        assertEquals(listOf("Root", "comma"), values("$[\"title\", 'a,b', 'missing']"))
    }

    @Test fun reverseSlicesHaveDistinctOmittedAndExplicitEnd() {
        assertEquals(listOf("E", "D", "C", "B", "A"), values("$.books[::-1].title"))
        assertEquals(listOf("E", "C", "A"), values("$.books[4::-2].title"))
        assertEquals(listOf("D", "C", "B"), values("$.books[-2:0:-1].title"))
        assertTrue(values("$.books[:-1:-1].title").isEmpty())
        assertTrue(values("$[::-1]", JsonArray(emptyList())).isEmpty())
    }

    @Test fun unsupportedPredicatesAndMalformedPathsFailClosed() {
        for (path in listOf(
            "$.books[?(@.active)]",
            "$.books[?(@.score > 0 && @.active == true)]",
            "$.books[?(@.title =~ /A/)]",
            "$.books[?(@.title > 'A')]",
            "$.books[?(@.score == @.other)]",
            "$.books[?(@.score == 1+2)]",
            "$.books[::0]", "$.books[::10001]", "$['title',0]",
            "$.books[?(@.score == 1)]garbage",
        )) {
            assertTrue(path, runCatching { LegadoJsonPath.parse(path) }.isFailure)
        }
    }

    @Test fun aggregateWorkBudgetSpansRecursiveInputNodes() {
        val child = JsonObject((1..20).associate { "field$it" to JsonPrimitive(it) })
        val wide = JsonArray(List(6000) { child })
        val result = runCatching { LegadoJsonPath.parse("$[*]..missing").select(wide) }
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("aggregate work limit"))
    }

    @Test fun staticRuleAndPreflightCanUseComparisonFilter() {
        assertEquals(listOf("A", "C"),
            LegadoStaticRule.parse("$.books[?(@.active == true)].title", false).values(root))
        val source = buildJsonObject {
            put("bookSourceName", "JSON fixture")
            put("bookSourceUrl", "https://example.com")
            put("searchUrl", "/search?q={{key}}")
            putJsonObject("ruleSearch") {
                put("bookList", "$.books[?(@.active == true)]")
                put("name", "$.title")
                put("bookUrl", "$.url")
            }
            putJsonObject("ruleToc") {
                put("chapterList", "$.chapters[*]")
                put("chapterName", "$.title")
                put("chapterUrl", "$.url")
            }
            putJsonObject("ruleContent") { put("content", "$.body") }
        }
        val inspection = LegadoSourcePreflight.inspect(source.toString()).single()
        assertTrue(inspection.issues.toString(), inspection.supportedSubset)
        val books = LegadoCssReader(inspection).searchResults(
            """{"books":[{"active":true,"title":"A","url":"/a"},{"active":false,"title":"B","url":"/b"}]}""",
            "https://example.com/search",
        )
        assertEquals(listOf("A"), books.map { it.title })
    }
}
