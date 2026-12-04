package org.koitharu.kotatsu.legado

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class LegadoChapterTitleTest {
    private fun source(titleField: String): String = """
        {
          "bookSourceName":"Fixture",
          "bookSourceUrl":"https://example.com",
          "searchUrl":"/search?q={{key}}",
          "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
          "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
          "ruleContent":{"content":"@css:#content@html","title":$titleField}
        }
    """.trimIndent()

    @Test fun observedStaticFormsExtractPlainTitle() {
        val html = "<h1>Wrong</h1><div id='main'><h1>Title &amp; &lt;chapter&gt;</h1><p>Body</p></div><h2 id='atitle'>Another</h2>"
        for ((rule, expected) in listOf("id.main@h1@text" to "Title & <chapter>", "id.atitle@text" to "Another")) {
            val inspection = LegadoSourcePreflight.inspect(source("\"$rule\"")).single()
            assertTrue(inspection.issues.toString(), inspection.supportedSubset)
            val reader = LegadoCssReader(inspection) { _, _ -> error("Unexpected AJAX") }
            assertEquals(expected, reader.chapterTitle(html, "https://example.com/chapter"))
        }
    }

    @Test fun missingDuplicateWrongCaseOrNonHtmlTitleDoesNotReplaceDirectoryTitle() {
        val reader = LegadoCssReader(LegadoSourcePreflight.inspect(source("\"id.atitle@text\"")).single())
        val pages = listOf("<h1>Missing</h1>", "<h1 id='atitle'>A</h1><h2 id='atitle'>B</h2>",
            "<h1 id='ATITLE'>Wrong case</h1>", """{"atitle":"JSON"}""", "<h1 id='atitle'> </h1>")
        pages.forEach { assertNull(reader.chapterTitle(it, "https://example.com/chapter")) }
        assertNull(LegadoChapterTitle.extract(Jsoup.parse("<h1 id='atitle'>"+ "a".repeat(2001) +"</h1>"), "id.atitle@text"))
    }

    @Test fun dynamicAndUnsupportedTitleRulesRemainBlocked() {
        listOf("\"id.atitle@text\\n@js:java.t2s(result)\"", "\"id.atitle@html\"",
            "\"id.atitle@text||text\"", "\"@js:neverExecute()\"", "true", "{}").forEach { raw ->
            val inspection = LegadoSourcePreflight.inspect(source(raw)).single()
            assertFalse(inspection.supportedSubset)
            assertTrue("Unsupported ruleContent.title" in inspection.issues)
        }
    }

    @Test fun duplicateRemovalIsLimitedToLeadingMatchingHeading() {
        val original = "<div><h1>Chapter</h1><p>Body</p><h2>Chapter</h2></div>"
        val result = LegadoChapterTitle.stripLeadingDuplicate(original, "Chapter")
        val body = Jsoup.parseBodyFragment(result).body()
        assertEquals(0, body.select("h1").size)
        assertEquals("Chapter", body.select("h2").single().text())
        listOf("<p>Chapter</p><h1>Chapter</h1>", "<img src='/a.png'><h1>Chapter</h1>",
            "<h1>Part 2</h1><p>Body</p>", "<h1>Chapter<img src='/a.png'></h1>").forEach {
            assertEquals(it, LegadoChapterTitle.stripLeadingDuplicate(it, "Chapter"))
        }
    }

    @Test fun decorationEscapesTitleAndDoesNotRepeatMatchingDirectoryTitle() {
        val body = "<p>Body</p>"
        val title = "Title <script> & chapter"
        val decorated = LegadoChapterTitle.decorate(body, title, "Directory")
        val document = Jsoup.parseBodyFragment(decorated)
        assertEquals(title, document.select("h1").single().text())
        assertTrue(document.select("script").isEmpty())
        assertEquals(body, LegadoChapterTitle.decorate(body, "Directory", "Directory"))
        assertEquals(body, LegadoChapterTitle.decorate(body, null, "Directory"))
        assertFalse(LegadoChapterTitle.hasReadableBody("<div></div>", false))
        assertTrue(LegadoChapterTitle.hasReadableBody("<img src='https://example.com/a.png'>", true))
    }
}
