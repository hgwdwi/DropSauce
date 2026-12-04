package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class WorkshopRelativeFieldsTest {
    private val base = "https://books.example/"
    private val sample = """<ul>
        <li class="book"><a class="name" href="/a">Alpha</a><span class="author">Writer A</span></li>
        <li class="book"><a class="name" href="/b">Beta</a><span class="author">Writer B</span></li>
        </ul>"""

    @Test fun titleLinkAndAuthorMatchEveryRow() {
        val title = WorkshopRelativeFields.inspect(sample, ".book", base, WorkshopRelativeFields.Kind.TITLE, false)
        assertEquals(2, title.rows)
        assertTrue(title.choices.any { it.selector == "a.name" && it.examples == listOf("Alpha", "Beta") })
        val links = WorkshopRelativeFields.inspect(sample, ".book", base, WorkshopRelativeFields.Kind.LINK, false)
        assertTrue(links.choices.any { it.selector == "a.name" && it.attribute == "href" })
        assertTrue(links.choices.all { it.examples.isEmpty() })
        val authors = WorkshopRelativeFields.inspect(sample, ".book", base, WorkshopRelativeFields.Kind.AUTHOR, false)
        assertEquals("span.author", authors.choices.first().selector)
    }

    @Test fun missingOrAmbiguousFieldsAreExcluded() {
        val raw = """<div class="book"><a class="name" href="/a">A</a></div>
            <div class="book"><a class="name" href="/b">B</a><a class="name" href="/c">C</a></div>"""
        val result = WorkshopRelativeFields.inspect(raw, ".book", base, WorkshopRelativeFields.Kind.LINK, true)
        assertTrue(result.choices.isEmpty())
    }

    @Test fun foreignAndDuplicateLinksAreRejected() {
        for (raw in listOf(sample.replace("href=\"/b\"", "href=\"https://foreign.example/b\""),
            sample.replace("href=\"/b\"", "href=\"/a\""))) {
            val result = WorkshopRelativeFields.inspect(raw, ".book", base, WorkshopRelativeFields.Kind.LINK, true)
            assertTrue(result.choices.isEmpty())
        }
    }

    @Test fun imageAltIsOnlyOfferedForMangaTitles() {
        val raw = """<div class="book"><a href="/a"><img class="cover" alt="Alpha"></a></div>
            <div class="book"><a href="/b"><img class="cover" alt="Beta"></a></div>"""
        val manga = WorkshopRelativeFields.inspect(raw, ".book", base, WorkshopRelativeFields.Kind.TITLE, true)
        assertTrue(manga.choices.any { it.selector == "img.cover" && it.attribute == "alt" &&
            it.examples == listOf("Alpha", "Beta") })
        val novel = WorkshopRelativeFields.inspect(raw, ".book", base, WorkshopRelativeFields.Kind.TITLE, false)
        assertTrue(novel.choices.isEmpty())
    }

    @Test fun nestedRowsAndUnsupportedSelectorsAreRejected() {
        val raw = """<div class="book"><div class="book"><a href="/a">A</a></div></div>"""
        assertTrue(runCatching {
            WorkshopRelativeFields.inspect(raw, ".book", base, WorkshopRelativeFields.Kind.LINK, false)
        }.isFailure)
        assertTrue(runCatching {
            WorkshopRelativeFields.inspect(sample, "legado:class.book", base, WorkshopRelativeFields.Kind.TITLE, false)
        }.isFailure)
    }
}
