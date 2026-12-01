package org.koitharu.kotatsu.legado

import org.junit.Assert.*
import org.junit.Test

class LegadoCssReaderTest {

    private fun reader(bodyRule: String = "@css:#content@html"): LegadoCssReader {
        val json = """
            {
              "bookSourceName":"Fixture",
              "bookSourceUrl":"https://example.com",
              "searchUrl":"/search?q={{key}}&page={{page}}",
              "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
              "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
              "ruleContent":{"content":"$bodyRule"}
            }
        """.trimIndent()
        return LegadoCssReader(LegadoSourcePreflight.inspect(json).single())
    }

    @Test fun resolvesSeparateDirectoryAndMetadata() {
        val source = """
            {
              "bookSourceName":"Fixture",
              "bookSourceUrl":"https://example.com",
              "searchUrl":"/search?q={{key}}",
              "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href","author":"@css:.author @text"},
              "ruleBookInfo":{"tocUrl":"@css:.toc@href","intro":"@css:meta[name=description]@content"},
              "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
              "ruleContent":{"content":"@css:#content@html"}
            }
        """.trimIndent()
        val inspected = LegadoSourcePreflight.inspect(source).single()
        assertTrue(inspected.issues.toString(), inspected.supportedSubset)
        val engine = LegadoCssReader(inspected)
        val book = engine.searchResults(
            "<div class='book'><h2>小说</h2><a href='/book/1'>阅读</a><span class='author'>作者甲</span></div>",
            "https://example.com/search"
        ).single()
        assertEquals("作者甲", book.author)
        val details = engine.details(book,
            "<meta name='description' content='简介'><a class='toc' href='/toc/1'>目录</a>", book.url)
        assertEquals("简介", details.book.intro)
        assertEquals("https://example.com/toc/1", details.tocUrl)
        try {
            engine.details(book, "<a class='toc' href='https://other.example/toc'>目录</a>", book.url)
            fail("Cross-origin directory accepted")
        } catch (_: IllegalStateException) {}
    }

    @Test fun encodesChineseSearchAndPagination() {
        assertEquals("https://example.com/search?q=%E4%B9%A6%20%E5%90%8D&page=2", reader().searchUrl("书 名", 2))
    }

    @Test fun parsesBooksAndRejectsUnsafeOrForeignUrls() {
        val html = """
            <div class="book"><h2>第一本书</h2><a href="/book/1">阅读</a></div>
            <div class="book"><h2>重复</h2><a href="/book/1">阅读</a></div>
            <div class="book"><h2>外链</h2><a href="//outside.example/book">阅读</a></div>
            <div class="book"><h2>危险链接</h2><a href="javascript:alert(1)">阅读</a></div>
            <div class="book"><h2>缺失链接</h2></div>
        """.trimIndent()
        assertEquals(listOf(LegadoCssReader.Book("第一本书", "https://example.com/book/1")),
            reader().searchResults(html, "https://example.com/search"))
    }

    @Test fun preservesChapterOrderAndResolvesRelativeLinks() {
        val html = """<li class="chapter"><a href="1.html">第一章</a></li>
            <li class="chapter"><a href="2.html">第二章</a></li>"""
        assertEquals(listOf("第一章", "第二章"), reader().chapters(html, "https://example.com/book/").map { it.title })
        assertEquals("https://example.com/book/1.html", reader().chapters(html, "https://example.com/book/").first().url)
    }

    @Test fun staticVolumeMarkersAreNotReadableChapters() {
        val source = """
            {"bookSourceName":"Fixture","bookSourceUrl":"https://example.com",
             "searchUrl":"/search?q={{key}}",
             "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
             "ruleToc":{"chapterList":"@css:.row","chapterName":"@css:a@text","chapterUrl":"@css:a@href","isVolume":"@css:.volume@text"},
             "ruleContent":{"content":"@css:#content@html"}}
        """.trimIndent()
        val inspected = LegadoSourcePreflight.inspect(source).single()
        assertTrue(inspected.issues.toString(), inspected.supportedSubset)
        val engine = LegadoCssReader(inspected)
        val html = """
            <div class="row"><span class="volume">Volume 1</span><a href="/volume">Heading</a></div>
            <div class="row"><a href="/chapter/1">First</a></div>
            <div class="row"><span class="volume">false</span><a href="/chapter/2">Second</a></div>
            <div class="row"><span class="volume">0</span><a href="/chapter/3">Third</a></div>
        """.trimIndent()
        val context = LegadoCssReader.VolumeContext()
        val firstPage = engine.chapters(html, "https://example.com/toc", volumeContext = context)
        assertEquals(listOf("First", "Second", "Third"), firstPage.map { it.title })
        assertEquals(listOf("Volume 1", "Volume 1", "Volume 1"), firstPage.map { it.volumeTitle })
        val secondPage = engine.chapters(
            "<div class='row'><a href='/chapter/4'>Fourth</a></div>" +
                "<div class='row'><span class='volume'>true</span><a href='/heading'>Heading</a></div>" +
                "<div class='row'><a href='/chapter/5'>Fifth</a></div>",
            "https://example.com/toc/2", volumeContext = context)
        assertEquals(listOf("Fourth", "Fifth"), secondPage.map { it.title })
        assertEquals(listOf("Volume 1", null), secondPage.map { it.volumeTitle })
        val independent = engine.chapters("<div class='row'><a href='/chapter/6'>New</a></div>",
            "https://example.com/other")
        assertNull(independent.single().volumeTitle)
    }

    @Test fun cleansActiveContentAndKeepsParagraphs() {
        val html = """<div id="content"><p onclick="bad()">第一段</p>
            <script>bad()</script><p>第二段<br>下一行</p><iframe src="https://outside.example"></iframe></div>"""
        val result = reader().chapterHtml(html, "https://example.com/book/1.html")
        assertTrue(result.contains("<p>第一段</p>"))
        assertTrue(result.contains("第二段"))
        assertFalse(result.contains("bad()"))
        assertFalse(result.contains("iframe"))
    }

    @Test fun textModePreservesExplicitLineBreaks() {
        val result = reader("@css:#content@text").chapterHtml(
            """<div id="content">第一行<br>第二行</div>""", "https://example.com/book/1.html")
        val body = org.jsoup.Jsoup.parseBodyFragment(result).body()
        assertEquals(1, body.select("br").size)
        assertEquals("第一行\n第二行", LegadoTextExtractor.extract(body))
    }

    @Test fun extractsBlockBoundariesWithoutDuplicatingExplicitBreaks() {
        val body = org.jsoup.Jsoup.parseBodyFragment(
            "<div><p>第一段<br>第二行</p><p>第二段<br><br>尾声</p></div>"
        ).body()
        assertEquals("第一段\n第二行\n第二段\n\n尾声", LegadoTextExtractor.extract(body))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsEmptyChapter() {
        reader().chapterHtml("<div id='content'><script>bad()</script></div>", "https://example.com/book/1.html")
    }

    @Test fun variablesFlowThroughBookAndChapterWithoutLeakage() {
        val source = """
            {
              "bookSourceName":"Fixture",
              "bookSourceUrl":"https://example.com",
              "searchUrl":"/search?q={{key}}",
              "ruleSearch":{
                "bookList":"@css:.book",
                "name":"@put:{\"url\":\"@css:a@href\",\"body\":\"@css:h2@text\"}@css:h2@text",
                "bookUrl":"@get:{url}"
              },
              "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@get:{body}","chapterUrl":"@css:a@href"},
              "ruleContent":{"content":"@get:{body}"}
            }
        """.trimIndent()
        val inspection = LegadoSourcePreflight.inspect(source).single()
        assertTrue(inspection.issues.toString(), inspection.supportedSubset)
        val reader = LegadoCssReader(inspection)
        val books = reader.searchResults(
            "<div class='book'><h2>甲</h2><a href='/a'>A</a></div>" +
                "<div class='book'><h2>乙</h2><a href='/b'>B</a></div>",
            "https://example.com/search"
        )
        assertEquals(listOf("甲", "乙"), books.map { it.title })
        val chapters = books.map { book ->
            reader.chapters("<div class='chapter'><a href='/chapter'>章</a></div>", book.url, book.variables).single()
        }
        assertEquals(listOf("甲", "乙"), chapters.map { it.title })
        assertEquals(listOf("甲", "乙"), chapters.map {
            org.jsoup.Jsoup.parseBodyFragment(reader.chapterHtml("<p>正文</p>", it.url, it.variables)).text()
        })
    }
    @Test fun paginationRulesReceiveBookAndChapterVariables() {
        val source = """
            {
              "bookSourceName":"Fixture",
              "bookSourceUrl":"https://example.com",
              "searchUrl":"/search?q={{key}}",
              "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
              "ruleToc":{
                "chapterList":"@css:.chapter",
                "chapterName":"@css:a@text",
                "chapterUrl":"@css:a@href",
                "nextTocUrl":"@js:java.get('nextToc')"
              },
              "ruleContent":{
                "content":"@css:#content@html",
                "nextContentUrl":"@js:java.get('nextContent')"
              }
            }
        """.trimIndent()
        val inspection = LegadoSourcePreflight.inspect(source).single()
        assertTrue(inspection.issues.toString(), inspection.supportedSubset)
        val engine = LegadoCssReader(inspection)

        assertEquals(
            listOf("https://example.com/toc?page=2"),
            engine.nextDirectoryUrls(
                "<div class='chapter'>第一章</div>",
                "https://example.com/toc",
                mapOf("nextToc" to "/toc?page=2"),
            ),
        )
        assertEquals(
            listOf("https://example.com/chapter?page=2"),
            engine.nextContentUrls(
                "<div id='content'>第二页</div>",
                "https://example.com/chapter",
                mapOf("nextContent" to "/chapter?page=2"),
            ),
        )
    }

    @Test fun resolvesInternationalizedBookAndChapterLinks() {
        val source = """
            {
              "bookSourceName":"IDN fixture",
              "bookSourceUrl":"https://例え.テスト",
              "searchUrl":"/search?q={{key}}",
              "ruleSearch":{"bookList":"@css:.book","name":"@css:h2@text","bookUrl":"@css:a@href"},
              "ruleToc":{"chapterList":"@css:.chapter","chapterName":"@css:a@text","chapterUrl":"@css:a@href"},
              "ruleContent":{"content":"@css:#content@html"}
            }
        """.trimIndent()
        val inspection = LegadoSourcePreflight.inspect(source).single()
        assertTrue(inspection.issues.toString(), inspection.supportedSubset)
        val engine = LegadoCssReader(inspection)
        val base = LegadoUrl.parse("https://例え.テスト")
        val book = engine.searchResults(
            "<div class='book'><h2>小説</h2><a href='https://例え.テスト/book/1'>読む</a></div>",
            "https://例え.テスト/search",
        ).single()
        assertEquals(base.resolve("/book/1").toString(), book.url)
        val chapter = engine.chapters(
            "<div class='chapter'><a href='chapter/1'>第一話</a></div>",
            book.url,
        ).single()
        assertEquals(base.resolve("/book/chapter/1").toString(), chapter.url)
    }

}
