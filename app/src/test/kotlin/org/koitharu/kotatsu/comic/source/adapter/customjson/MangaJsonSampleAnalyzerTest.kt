package org.koitharu.kotatsu.comic.source.adapter.customjson

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class MangaJsonSampleAnalyzerTest {

    @Test fun suggestsNestedWorkArrayAndFields() {
        val sample = """
            {"code":0,"data":{"items":[
              {"name":"Book A","url":"/book/a"},
              {"name":"Book B","url":"/book/b"}
            ]}}
        """.trimIndent()
        val result = MangaJsonSampleAnalyzer.analyze(sample, MangaJsonSampleAnalyzer.Mode.WORKS)
        val best = result.first()
        assertEquals("data.items", best.rowsPath)
        assertEquals("name", best.titlePath)
        assertEquals("url", best.linkPath)
        assertTrue(best.confidence >= 80)
    }

    @Test fun suggestsChapterArrayAndPageUrlArray() {
        val chapters = """{"data":{"chapters":[{"chapterName":"01","chapterUrl":"/c/1"}]}}"""
        val chapter = MangaJsonSampleAnalyzer.analyze(chapters, MangaJsonSampleAnalyzer.Mode.CHAPTERS).first()
        assertEquals("data.chapters", chapter.rowsPath)
        assertEquals("chapterName", chapter.titlePath)
        assertEquals("chapterUrl", chapter.linkPath)

        val pages = """{"images":["https://cdn.example/1.jpg","https://cdn.example/2.jpg"]}"""
        val page = MangaJsonSampleAnalyzer.analyze(pages, MangaJsonSampleAnalyzer.Mode.PAGES).first()
        assertEquals("images", page.rowsPath)
        assertNull(page.linkPath)
    }

    @Test fun suggestsObjectImageUrlFields() {
        val pages = """{"data":{"images":[{"src":"https://cdn.example/1.jpg"}]}}"""
        val result = MangaJsonSampleAnalyzer.analyze(pages, MangaJsonSampleAnalyzer.Mode.PAGES).first()
        assertEquals("data.images", result.rowsPath)
        assertEquals("src", result.linkPath)
    }

    @Test fun boundsSampleSizeAndIgnoresUnsafePropertyNames() {
        assertTrue(runCatching {
            MangaJsonSampleAnalyzer.analyze("x".repeat(300 * 1024), MangaJsonSampleAnalyzer.Mode.WORKS)
        }.isFailure)
        val sample = """{"data":{"items":[{"title":"A","url":"/a"}]},"bad.key":{"items":[{"title":"B","url":"/b"}]}}"""
        val result = MangaJsonSampleAnalyzer.analyze(sample, MangaJsonSampleAnalyzer.Mode.WORKS)
        assertTrue(result.any { it.rowsPath == "data.items" })
        assertTrue(result.none { it.rowsPath.contains("bad.key") })
    }

    @Test fun rejectsUnsafeSchemesAndProtocolRelativeLinks() {
        val samples = listOf(
            """{"items":[{"title":"A","url":"javascript:alert(1)"}]}""",
            """{"items":[{"title":"A","url":"//evil.example/a"}]}""",
            """{"items":[{"title":"A","url":"http://evil.example/a"}]}""",
        )
        samples.forEach { raw ->
            assertTrue(MangaJsonSampleAnalyzer.analyze(raw, MangaJsonSampleAnalyzer.Mode.WORKS).isEmpty())
        }
    }

    @Test fun returnsNoSuggestionForUnrelatedPayload() {
        val result = MangaJsonSampleAnalyzer.analyze(
            """{"status":"ok","data":{"count":3,"message":"nothing to map"}}""",
            MangaJsonSampleAnalyzer.Mode.WORKS,
        )
        assertTrue(result.isEmpty())
    }
}
