package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class WorkshopDomPickerTest {
    @Test fun repeatedRowsReportSharedSelectorAndMatchCount() {
        val raw = """<ul id="books"><li class="book"><a href="/a">Alpha</a></li>
            <li class="book"><a href="/b">Beta</a></li></ul>"""
        val rows = WorkshopDomPicker.inspect(raw, WorkshopDomPicker.Target.ROW).nodes
        val node = rows.first { it.tag == "li" && it.text == "Alpha" }
        assertTrue(node.choices.any { it.selector == "#books > li.book" && it.matches == 2 })
        assertTrue(node.depth > 0)
    }

    @Test fun bodyChoicesAreUniqueAndExcludeHiddenOrScriptNodes() {
        val raw = """<main><div id="content"><p>Visible chapter</p></div>
            <div hidden id="hidden">Secret</div><script>secret()</script>
            <p>Another paragraph</p></main>"""
        val nodes = WorkshopDomPicker.inspect(raw, WorkshopDomPicker.Target.BODY).nodes
        assertTrue(nodes.any { it.choices.any { choice -> choice.selector == "#content" } })
        assertTrue(nodes.flatMap { it.choices }.all { it.matches == 1 })
        assertFalse(nodes.any { it.text.contains("Secret") || it.text.contains("secret()") })
    }

    @Test fun imageAttributesAreListedWithoutExposingUrls() {
        val raw = """<div id="reader"><img data-src="/private/1.png" alt="One">
            <img data-src="/private/2.png" alt="Two"><img alt="Empty"></div>"""
        val nodes = WorkshopDomPicker.inspect(raw, WorkshopDomPicker.Target.IMAGE).nodes
        assertEquals(2, nodes.size)
        assertEquals(listOf("data-src"), nodes.first().imageAttributes)
        assertFalse(nodes.toString().contains("/private/"))
        assertTrue(nodes.first().choices.any { it.selector == "#reader > img" && it.matches == 3 })
    }

    @Test fun limitsRejectOversizedSamplesAndBoundVisibleNodes() {
        assertTrue(runCatching { WorkshopDomPicker.inspect("a".repeat(SourceWorkshop.MAX_SAMPLE_CHARS + 1),
            WorkshopDomPicker.Target.BODY) }.isFailure)
        val raw = "<div>" + (1..61).joinToString("") { """<img src="/$it.png">""" } + "</div>"
        val result = WorkshopDomPicker.inspect(raw, WorkshopDomPicker.Target.IMAGE)
        assertTrue(result.truncated)
        assertEquals(60, result.nodes.size)
    }
}
