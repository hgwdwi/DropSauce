package io.github.hgwdwi.tsubakireader.next

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.hgwdwi.tsubakireader.next.source.LegadoJsonRuleEvaluator
import io.github.hgwdwi.tsubakireader.next.source.LegadoRuleCompatibilityAnalyzer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LegadoRuleAndroidCompatibilityTest {
    @Test
    fun templatePatternsCompileAndRunOnAndroidIcu() {
        val row = Json.parseToJsonElement("""{"id":42}""")
        assertEquals(
            "https://example.test/book/42",
            LegadoJsonRuleEvaluator.value(row, "https://example.test/book/{{$.id}}")
        )

        val source = Json.parseToJsonElement(
            """{
                "bookSourceType": 0,
                "bookSourceUrl": "https://example.test",
                "searchUrl": "https://example.test/search?q={{key}}",
                "ruleSearch": {
                    "bookList": "$.data",
                    "name": "$.title",
                    "bookUrl": "https://example.test/book/{{$.id}}"
                },
                "ruleToc": {
                    "chapterList": "$.chapters",
                    "chapterName": "$.title",
                    "chapterUrl": "$.url"
                },
                "ruleContent": {
                    "content": "$.content"
                }
            }"""
        ) as JsonObject
        assertNotNull(LegadoRuleCompatibilityAnalyzer.analyze(source))
    }
}
