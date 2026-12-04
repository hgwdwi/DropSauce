package org.koitharu.kotatsu.legado

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class LegadoSourcePreflightTest {

    private val source = """
        {
          "bookSourceName":"Example",
          "bookSourceUrl":"https://example.com",
          "searchUrl":"/search?q={{key}}",
          "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
          "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
          "ruleContent":{"content":"@css:#content@html"}
        }
    """.trimIndent()

    @Test fun acceptsExplicitCssSubset() {
        val result = LegadoSourcePreflight.inspect(source).single()
        assertTrue(result.issues.toString(), result.supportedSubset)
        assertEquals("Example", result.name)
    }

    @Test fun acceptsInternationalizedSourceHost() {
        val candidate = source.replace("https://example.com", "https://例え.テスト")
        val result = LegadoSourcePreflight.inspect(candidate).single()
        assertTrue(result.issues.toString(), result.supportedSubset)
        assertEquals("例え.テスト", result.url.removePrefix("https://"))
        assertEquals("xn--r8jz45g.xn--zckzah", LegadoUrl.parse(result.url).host)
    }

    @Test fun flagsScriptsAndDuplicates() {
        val unsafe = source.replace("\"bookSourceName\"", "\"jsLib\":\"alert(1)\",\"bookSourceName\"")
        val result = LegadoSourcePreflight.inspect("[$unsafe,$source]")
        assertFalse(result[0].supportedSubset)
        assertTrue(result[0].issues.contains("Unsupported jsLib"))
        assertTrue(result[1].issues.contains("Duplicate bookSourceUrl"))
    }

    @Test fun inactiveDiscoveryAndReviewRulesArePreservedButNotExecuted() {
        val candidate = source.replace("\"bookSourceName\"",
            "\"exploreUrl\":\"@js:eval('never run')\",\"ruleExplore\":{\"bookList\":\"@js:eval('never run')\"}," +
                "\"ruleReview\":{\"content\":\"@js:eval('never run')\"},\"bookSourceName\"")
        val inspection = LegadoSourcePreflight.inspect(candidate).single()
        assertTrue(inspection.issues.toString(), inspection.supportedSubset)
        assertEquals(setOf("exploreUrl", "ruleExplore", "ruleReview"), inspection.inactiveFeatures.toSet())
        assertNotNull(inspection.original["exploreUrl"])
        assertEquals(inspection, LegadoSourcePreflight.inspect(inspection.original.toString()).single())
    }

    @Test fun inactiveDiscoveryDoesNotWaiveRequestLoginOrContentRestrictions() {
        val variants = listOf(
            source.replace("\"bookSourceName\"", "\"loginUrl\":\"@js:neverExecute()\",\"exploreUrl\":\"/discover\",\"bookSourceName\""),
            source.replace("\"bookSourceName\"", "\"concurrentRate\":\"0/1200\",\"bookSourceName\""),
            source.replace("@css:#content@html", "@js:eval('not supported')"),
        )
        variants.forEach { assertFalse(LegadoSourcePreflight.inspect(it).single().supportedSubset) }
    }

    @Test fun bookUrlPatternIsInertAndDoesNotAuthorizeForeignLinks() {
        val candidate = source.replace("\"bookSourceName\"",
            "\"bookUrlPattern\":\"[\",\"bookSourceName\"")
        val inspection = LegadoSourcePreflight.inspect(candidate).single()
        assertTrue(inspection.issues.toString(), inspection.supportedSubset)
        assertTrue("bookUrlPattern" in inspection.inactiveFeatures)
        assertEquals(inspection, LegadoSourcePreflight.inspect(inspection.original.toString()).single())
        val reader = LegadoCssReader(inspection)
        val books = reader.searchResults(
            "<div class='book'><h2>Local</h2><a href='/book/1'>Book</a></div>" +
                "<div class='book'><h2>Foreign</h2><a href='https://other.example/book/2'>Book</a></div>" +
                "<div class='book'><h2>Invalid</h2><a href='javascript:alert(1)'>Book</a></div>",
            "https://example.com/search",
        )
        assertEquals(listOf("https://example.com/book/1"), books.map { it.url })
    }

    @Test fun inertOptionalMetadataIsPreservedAndDoesNotExecute() {
        val candidate = source
            .replace("\"bookList\":", "\"checkKeyWord\":\"@js:neverExecute()\",\"bookList\":")
            .replace("\"chapterList\":", "\"updateTime\":\"@js:neverExecute()\",\"chapterList\":")
            .replace("\"content\":", "\"imageStyle\":\"FULL\",\"content\":")
        val result = LegadoSourcePreflight.inspect(candidate).single()
        assertTrue(result.issues.toString(), result.supportedSubset)
        assertEquals(setOf("ruleSearch.checkKeyWord", "ruleToc.updateTime", "ruleContent.imageStyle"),
            result.inactiveFeatures.toSet())
        assertEquals(result, LegadoSourcePreflight.inspect(result.original.toString()).single())
        var ajaxCalls = 0
        val reader = LegadoCssReader(result) { _, _ -> ajaxCalls++; error("Unexpected network request") }
        val books = reader.searchResults("<div class='book'><h2>Fixture</h2><a href='/book'>Book</a></div>",
            "https://example.com/search")
        assertEquals("Fixture", books.single().title)
        val chapters = reader.chapters("<div class='chapter'><a href='/chapter'>Chapter</a></div>",
            "https://example.com/book")
        assertEquals("Chapter", chapters.single().title)
        assertTrue(reader.chapterHtml("<div id='content'>Readable text</div>",
            "https://example.com/chapter").contains("Readable text"))
        assertEquals(0, ajaxCalls)
    }

    @Test fun onlyRecognizedLiteralImageStylesAreInactive() {
        listOf("FULL", "full", "DEFAULT", "TEXT").forEach { style ->
            val candidate = source.replace("\"content\":", "\"imageStyle\":\"$style\",\"content\":")
            val inspection = LegadoSourcePreflight.inspect(candidate).single()
            assertTrue(inspection.issues.toString(), inspection.supportedSubset)
            assertTrue("ruleContent.imageStyle" in inspection.inactiveFeatures)
        }
        listOf("\"unknown\"", "\"@js:neverExecute()\"", "0", "\"0.0\"", "{\"mode\":\"full\"}").forEach { style ->
            val candidate = source.replace("\"content\":", "\"imageStyle\":$style,\"content\":")
            val inspection = LegadoSourcePreflight.inspect(candidate).single()
            assertFalse(inspection.supportedSubset)
            assertTrue("Optional rule not implemented: ruleContent.imageStyle" in inspection.issues)
        }
    }

    @Test fun inertMetadataDoesNotWaiveRuntimeOrAccessControlBlockers() {
        val metadata = source.replace("\"bookList\":", "\"checkKeyWord\":\"fixture\",\"bookList\":")
            .replace("\"chapterList\":", "\"updateTime\":\"time\",\"chapterList\":")
        val candidates = listOf(
            metadata.replace("\"bookSourceName\":", "\"loginUrl\":\"@js:neverExecute()\",\"bookSourceName\":"),
            metadata.replace("\"ruleToc\":{", "\"ruleBookInfo\":{\"init\":\"@js:neverExecute()\"},\"ruleToc\":{"),
            metadata.replace("\"chapterList\":", "\"isVip\":\"true\",\"chapterList\":"),
            metadata.replace("\"content\":", "\"payAction\":\"@js:neverExecute()\",\"content\":"),
            metadata.replace("\"chapterList\":", "\"preUpdateJs\":\"@js:neverExecute()\",\"chapterList\":"),
            metadata.replace("\"content\":", "\"unknownFeature\":\"ignored?\",\"content\":")
        )
        candidates.forEach {
            val result = LegadoSourcePreflight.inspect(it).single()
            assertFalse(result.supportedSubset)
            assertTrue("ruleSearch.checkKeyWord" in result.inactiveFeatures)
        }
    }

    @Test fun bookUrlPatternDoesNotWaiveBlockingFields() {
        val base = source.replace("\"bookSourceName\"", "\"bookUrlPattern\":\".*\",\"bookSourceName\"")
        listOf("loginUrl", "jsLib", "concurrentRate").forEach { field ->
            val candidate = base.replace("\"bookSourceName\"", "\"$field\":\"unsupported\",\"bookSourceName\"")
            val inspection = LegadoSourcePreflight.inspect(candidate).single()
            assertFalse(inspection.supportedSubset)
            assertTrue("Unsupported $field" in inspection.issues)
        }
    }

    @Test fun volumePredicateRejectsDynamicAndUrlExtractors() {
        listOf("@js:java.ajax('/x')", "@get:{v}", "class.volume@href", "@css:.v@text||text").forEach { marker ->
            val candidate = source.replace("\"chapterList\":", "\"isVolume\":\"$marker\",\"chapterList\":")
            val inspection = LegadoSourcePreflight.inspect(candidate).single()
            assertFalse(inspection.supportedSubset)
            assertTrue(inspection.issues.contains("Unsupported ruleToc.isVolume"))
        }
    }

    @Test fun extractsCssFromInertHtml() {
        val root = Jsoup.parse("<div class='book'><h2>中文书名</h2><a href='/book/1'>阅读</a></div>")
        val book = LegadoSourcePreflight.parseRule("@css:.book", true).elements(root).single()
        assertEquals(listOf("中文书名"), LegadoSourcePreflight.parseRule("@css:h2@text", false).values(book))
        assertEquals(listOf("/book/1"), LegadoSourcePreflight.parseRule("@css:a@href", false).values(book))
    }

    @Test fun rejectsUnsupportedRuleSyntax() {
        val invalid = source.replace("@css:#content@html", "@js:eval('1')")
        assertTrue(LegadoSourcePreflight.inspect(invalid).single().issues.contains("Unsupported ruleContent.content"))
    }

    @Test fun acceptsRestrictedAjaxForRuntimeEvaluation() {
        val candidate = source.replace("@css:#content@html", "@js:java.ajax('/chapter')")
        val inspection = LegadoSourcePreflight.inspect(candidate).single()
        assertTrue(inspection.issues.toString(), inspection.supportedSubset)
    }

    @Test fun rejectsNonHttpSource() {
        val invalid = source.replace("https://example.com", "file:///sdcard")
        assertFalse(LegadoSourcePreflight.inspect(invalid).single().supportedSubset)
    }

    @Test fun rejectsInvalidPortsAndCredentialBearingSourceUrls() {
        val invalidUrls = listOf(
            "https://example.com:99999",
            "https://example.com:0",
            "https://user:pass@example.com",
        )
        for (url in invalidUrls) {
            val result = LegadoSourcePreflight.inspect(
                source.replace("https://example.com", url),
            ).single()
            assertFalse("$url: ${result.issues}", result.supportedSubset)
            assertTrue(result.issues.contains("Invalid bookSourceUrl"))
        }
    }
}
