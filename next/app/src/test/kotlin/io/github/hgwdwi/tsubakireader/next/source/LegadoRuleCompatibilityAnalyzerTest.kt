package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LegadoRuleCompatibilityAnalyzerTest {

    @Test
    fun marksSimpleCssGetSourceAsCandidateNotVerified() {
        val report = analyze(
            """
            {
              "bookSourceType": 0,
              "bookSourceUrl": "https://example.test/",
              "searchUrl": "/search?q={{key}}&page={{page}}",
              "ruleSearch": {
                "bookList": "class.results@tag.li",
                "name": "h2 a@text##\\\\(.*?\\\\)",
                "bookUrl": "a@href"
              },
              "ruleToc": {
                "chapterList": "class.chapters@tag.li",
                "chapterName": "a@text",
                "chapterUrl": "a@href"
              },
              "ruleContent": {"content": "id.content@html"}
            }
            """.trimIndent()
        )

        assertEquals(LegadoRuleCompatibility.BASIC_CSS_GET, report.level)
    }

    @Test
    fun flagsJavascriptXpathJsonPathAndPostAsAdvanced() {
        val report = analyze(
            """
            {
              "bookSourceType": 0,
              "bookSourceUrl": "https://example.test/",
              "searchUrl": "@js: buildSearchUrl(key, page)",
              "ruleSearch": {
                "bookList": "//div[@class='book']",
                "name": "$.data.name",
                "bookUrl": "a@href"
              },
              "ruleToc": {
                "chapterList": "ul li",
                "chapterName": "a@text",
                "chapterUrl": "a@href"
              },
              "ruleContent": {"content": "id.content@html"}
            }
            """.trimIndent()
        )

        assertEquals(LegadoRuleCompatibility.ADVANCED_RULES_REQUIRED, report.level)
        assertTrue(report.reasons.any { it.contains("JavaScript") })
        assertTrue(report.reasons.any { it.contains("XPath") })
        assertTrue(report.reasons.any { it.contains("JSONPath") })
    }

    @Test
    fun flagsMissingCoreRules() {
        val report = analyze(
            """
            {
              "bookSourceType": 0,
              "bookSourceUrl": "https://example.test/",
              "searchUrl": "/search?q={{key}}",
              "ruleSearch": {"bookList": "div.book"},
              "ruleToc": {},
              "ruleContent": {}
            }
            """.trimIndent()
        )

        assertEquals(LegadoRuleCompatibility.MISSING_CORE_RULES, report.level)
    }

    @Test
    fun distinguishesInvalidBaseAndNonTextSources() {
        val invalid = analyze(
            """{"bookSourceType":0,"bookSourceUrl":"专栏"}"""
        )
        val nonText = analyze(
            """{"bookSourceType":2,"bookSourceUrl":"https://example.test/"}"""
        )

        assertEquals(LegadoRuleCompatibility.INVALID_BASE_URL, invalid.level)
        assertEquals(LegadoRuleCompatibility.NON_TEXT_SOURCE, nonText.level)
    }

    private fun analyze(raw: String) =
        LegadoRuleCompatibilityAnalyzer.analyze(
            Json.parseToJsonElement(raw) as JsonObject
        )
}
