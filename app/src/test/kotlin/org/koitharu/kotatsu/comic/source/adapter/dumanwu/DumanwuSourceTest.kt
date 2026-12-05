package org.koitharu.kotatsu.comic.source.adapter.dumanwu

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.legado.LegadoUrl

class DumanwuSourceTest {
    private val base = DumanwuSource.defaultBase
    private val searchUrl = DumanwuSource.searchUrl(base)

    @Test fun acceptsOnlyHttpsDumanwuMirrorRoots() {
        assertEquals("https://xn--ogt125bh6u.luoyacheng.ip-ddns.com/", DumanwuSource.parseBase("https://www.dumanwu1.com").toString())
        assertEquals("https://dumanwu.com/", DumanwuSource.parseBase("https://dumanwu.com/").toString())
        assertTrue(runCatching { DumanwuSource.parseBase("http://www.dumanwu1.com/") }.isFailure)
        assertTrue(runCatching { DumanwuSource.parseBase("https://outside.example/") }.isFailure)
        assertTrue(runCatching { DumanwuSource.parseBase("https://www.dumanwu1.com/unsafe/") }.isFailure)
        assertTrue(runCatching { DumanwuSource.parseBase("https://user@www.dumanwu1.com/") }.isFailure)
    }

    @Test fun acceptsExactImportedSourceHostAndDumanwuMirrorSuffixes() {
        assertEquals(
            "https://xn--ogt125bh6u.luoyacheng.ip-ddns.com/",
            DumanwuSource.parseBase("https://读漫屋.luoyacheng.ip-ddns.com").toString(),
        )
        assertEquals(
            "https://xn--ogt125bh6u.luoyacheng.ip-ddns.com/",
            DumanwuSource.defaultBase.toString(),
        )
        assertTrue(DumanwuSource.isAllowedHost("xn--ogt125bh6u.luoyacheng.ip-ddns.com"))
        assertFalse(DumanwuSource.isAllowedHost("sub.xn--ogt125bh6u.luoyacheng.ip-ddns.com"))
        assertTrue(DumanwuSource.isAllowedHost("www.dumanwu1.com"))
        assertTrue(DumanwuSource.isAllowedHost("dumanwu.com"))
        assertTrue(DumanwuSource.isAllowedHost("img.cdn.dumanwu2.com"))
        assertFalse(DumanwuSource.isAllowedHost("www.dumanwu1.com.evil.example"))
        assertFalse(DumanwuSource.isAllowedHost("evil-dumanwu1.com"))
        assertFalse(DumanwuSource.isAllowedHost("dumanwu1.com.evil"))
    }

    @Test fun parsesSearchCardsAndResolvesCoverAndDetailUrls() {
        val html = """
            <div class="item-data">
              <div class="itemnar">
                <a href="/OMssxtS/"><img alt="作品甲" data-src="/cover/a.jpg"></a>
                <span>第十二话</span>
              </div>
              <div class="itemnar">
                <a href="/QxYz123/"><img alt="作品乙" src="/cover/b.jpg"></a>
              </div>
            </div>
        """.trimIndent()
        val items = DumanwuSource.searchItems(html, searchUrl, base)
        assertEquals(listOf("作品甲", "作品乙"), items.map { it.title })
        assertEquals("https://www.dumanwu1.com/OMssxtS/", items.first().url)
        assertEquals("https://www.dumanwu1.com/cover/a.jpg", items.first().coverUrl)
        assertEquals("第十二话", items.first().lastChapter)
    }

    @Test fun parsesWorkMetadataAndExtractsStablePathId() {
        val detail = base.newBuilder().addPathSegment("OMssxtS").build()
        val html = """
            <meta property="og:url" content="https://www.dumanwu1.com/OMssxtS/">
            <div class="himg"><img title="作品甲" data-src="/cover.jpg"></div>
            <span>作者：作者甲</span>
            <div class="detinfo"><div class="content">作品简介</div></div>
            <span>标签：动作 科幻</span>
        """.trimIndent()
        val info = DumanwuSource.workInfo(html, detail, base)
        assertEquals("OMssxtS", info.id)
        assertEquals("作品甲", info.title)
        assertEquals("作者甲", info.author)
        assertEquals("https://www.dumanwu1.com/cover.jpg", info.coverUrl)
        assertEquals("作品简介", info.description)
        assertEquals("动作 科幻", info.tags)
    }

    @Test fun parsesInitialChapterLinksAndMoreChapterFlag() {
        val detail = base.newBuilder().addPathSegment("OMssxtS").build()
        val html = """
            <meta property="og:url" content="https://www.dumanwu1.com/OMssxtS/">
            <div class="himg"><img title="作品甲"></div>
            <div class="chapterlistload"><ul>
              <a href="/OMssxtS/12.html"><li>第十二话</li></a>
              <a href="/OMssxtS/11.html"><li>第十一话</li></a>
            </ul></div>
            <div class="chaplist-more"><button>更多章节</button></div>
        """.trimIndent()
        val directory = DumanwuSource.chapterDirectory(html, detail, base)
        assertEquals("OMssxtS", directory.workId)
        assertEquals(listOf("第十二话", "第十一话"), directory.chapters.map { it.first })
        assertEquals(listOf(
            "https://www.dumanwu1.com/OMssxtS/12.html",
            "https://www.dumanwu1.com/OMssxtS/11.html",
        ), directory.chapters.map { it.second })
        assertTrue(directory.hasMore)
    }

    @Test fun parsesMoreChapterJsonAndBuildsSameOriginUrls() {
        val raw = """
            {"code":"200","data":[
              {"chapterid":"10","chaptername":"第十话"},
              {"chapterid":9,"chaptername":"第九话"}
            ]}
        """.trimIndent()
        val chapters = DumanwuSource.moreChapters(raw, "OMssxtS", base)
        assertEquals(listOf("第十话", "第九话"), chapters.map { it.first })
        assertEquals("https://www.dumanwu1.com/OMssxtS/10.html", chapters.first().second)
        assertTrue(runCatching {
            DumanwuSource.moreChapters("""{"code":"-1","data":[]}""", "OMssxtS", base)
        }.isFailure)
    }

    @Test fun parsesOrderedMainImageUrlsIncludingLazyAttributes() {
        val chapter = base.newBuilder().addPathSegments("OMssxtS/12.html").build()
        val html = """
            <div class="main_img">
              <img data-src="/images/001.webp">
              <img data-original="https://img2.dumanwu1.com/images/002.webp">
              <img src="/images/003.webp">
            </div>
        """.trimIndent()
        assertEquals(listOf(
            "https://www.dumanwu1.com/images/001.webp",
            "https://img2.dumanwu1.com/images/002.webp",
            "https://www.dumanwu1.com/images/003.webp",
        ), DumanwuSource.pageUrls(html, chapter, base))
    }

    @Test fun rejectsForeignDetailAndImageHosts() {
        val foreign = LegadoUrl.parse("https://outside.example/OMssxtS/")
        assertTrue(runCatching { DumanwuSource.requireSiteOrigin(foreign, base) }.isFailure)
        val chapter = base.newBuilder().addPathSegments("OMssxtS/12.html").build()
        assertTrue(runCatching {
            DumanwuSource.pageUrls(
                """<div class="main_img"><img src="https://outside.example/1.jpg"></div>""",
                chapter,
                base,
            )
        }.isFailure)
        assertFalse(DumanwuSource.isAllowedHost("outside.example"))
    }
}
