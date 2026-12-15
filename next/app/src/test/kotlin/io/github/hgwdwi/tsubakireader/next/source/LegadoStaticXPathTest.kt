package io.github.hgwdwi.tsubakireader.next.source

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class LegadoStaticXPathTest {
    private val document = Jsoup.parse("""
        <div id="content"><table>
        <tr><td><div><div>Cover</div><div><b><a href="/a" title="Book A">A</a></b><p>作者:甲 /分类:奇幻</p></div></div></td></tr>
        <tr><td><div><div>Cover</div><div><b><a href="/b" title="Book B">B</a></b><p>作者:乙 /分类:冒险</p></div></div></td></tr>
        </table></div>
    """.trimIndent())

    @Test fun selectsRowsAndScopesPositionalQueriesToEachRow() {
        val rows = LegadoCssRuleEvaluator.selectElements(document, "//div[@id='content']//td/div")
        assertEquals(2, rows.size)
        assertEquals("Book A", LegadoCssRuleEvaluator.value(rows[0], "//div[2]/b/a/@title"))
        assertEquals("/b", LegadoCssRuleEvaluator.value(rows[1], "//div[2]/b/a/@href"))
        assertEquals("B", LegadoCssRuleEvaluator.value(rows[1], "@xpath://div[2]/b/a/text()"))
        assertEquals("甲 ", LegadoCssRuleEvaluator.value(rows[0], "//div[2]/p[1]##作者:|/分类:.*"))
    }

    @Test fun rejectsUnsupportedFunctionsAxesAndUnboundedExpressions() {
        listOf("//a[contains(@href,'book')]", "//a/parent::div", "//a | //b",
            "//a/@href/next", "//a[0]", "//a[1][2]", "//a/" + "div/".repeat(12) + "p",
            "//a[@href='https://example.test/']"
        ).forEach { assertFalse(it, LegadoStaticXPath.supports(it)) }
        assertTrue(LegadoStaticXPath.supports("//div[@id='content']//td/div"))
    }

    @Test fun supportsSimpleAttributeExistenceAndXPathFallback() {
        assertEquals(listOf("Book A", "Book B"),
            LegadoCssRuleEvaluator.values(document, "//a[@title]/@title"))
        assertEquals("Book A\nBook B",
            LegadoCssRuleEvaluator.value(document, "//span/@title || //a/@title"))
    }
}
