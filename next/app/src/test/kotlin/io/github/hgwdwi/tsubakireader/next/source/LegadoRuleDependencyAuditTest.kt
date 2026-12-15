package io.github.hgwdwi.tsubakireader.next.source

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class LegadoRuleDependencyAuditTest {
    @Test fun inventoriesSessionAndEveryReadingStageWithoutLoggingRuleValues() {
        val source = Json.parseToJsonElement("""
            {
              "enabledCookieJar": true,
              "loginUrl": "https://example.test/login",
              "jsLib": "privateScriptMarker",
              "searchUrl": "@js: privateSearchMarker()",
              "ruleSearch": {"name": "@xpath://h2"},
              "ruleBookInfo": {"init": "@js: privateDetailMarker()"},
              "ruleToc": {"chapterList": "$.chapters"},
              "ruleContent": {"nextContentUrl": "{{dynamicNext}}", "replaceRegex": "privateRegexMarker"}
            }
        """.trimIndent()) as JsonObject
        val summary = LegadoRuleDependencyAudit.summary(source)
        listOf(
            "SESSION=", "SEARCH=", "DETAIL=", "TOC=", "CONTENT=",
            "enabledCookieJar:SESSION_CONFIG", "jsLib:SCRIPT", "searchUrl:SCRIPT",
            "ruleSearch.name:XPATH", "ruleBookInfo.init:UNSUPPORTED_HOOK",
            "ruleToc.chapterList:JSON_PATH", "ruleContent.nextContentUrl:DYNAMIC_TEMPLATE",
            "ruleContent.replaceRegex:UNSUPPORTED_HOOK"
        ).forEach { assertTrue(it, summary.contains(it)) }
        assertFalse(summary.contains("private"))
        assertFalse(summary.contains("example.test"))
        assertFalse(summary.contains("dynamicNext"))
    }

    @Test fun simpleStaticRulesDoNotProduceAdvancedDependencies() {
        val source = Json.parseToJsonElement("""
            {"searchUrl":"/search?q={{key}}&page={{page}}",
             "ruleSearch":{"name":"h2@text"},
             "ruleToc":{"chapterList":"ul li"},
             "ruleContent":{"content":"#content@text"}}
        """.trimIndent()) as JsonObject
        assertTrue(LegadoRuleDependencyAudit.inspect(source).isEmpty())
    }
}
