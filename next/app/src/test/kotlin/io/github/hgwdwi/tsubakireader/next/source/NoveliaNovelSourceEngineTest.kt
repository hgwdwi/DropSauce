package io.github.hgwdwi.tsubakireader.next.source

import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class NoveliaNovelSourceEngineTest {
    private val source = SourceDescriptor(
        id = "novelia-test",
        name = NoveliaNovelSourceEngine.BUILTIN_NAME,
        baseUrl = NoveliaNovelSourceEngine.BASE_URL,
        rawConfiguration = """{"bookSourceName":"Novelia 轻小说机翻（内置）","bookSourceUrl":"https://books.fishhawk.top","bookSourceType":0}""",
        enabled = false
    )

    private class FakeTransport(
        private val responder: (String) -> String
    ) : NoveliaApiTransport {
        val requests = mutableListOf<String>()
        override suspend fun get(url: String): String {
            requests += url
            return responder(url)
        }
    }

    @Test
    fun searchBuildsPagedRequestAndParsesApiItems() = runBlocking {
        val transport = FakeTransport {
            """{"items":[{"providerId":"syosetu","novelId":"n3583hs","titleZh":"测试小说","titleJp":"テスト小説","authors":[{"name":"测试作者"}],"cover":"/cover/test.webp"}]}"""
        }
        val result = NoveliaNovelSourceEngine(transport)
            .search(source, NovelSearchRequest("中文 测试", page = 2))

        assertEquals(1, result.size)
        assertEquals("测试小说", result.single().title)
        assertEquals("测试作者", result.single().author)
        assertEquals("https://books.fishhawk.top/api/novel/syosetu/n3583hs", result.single().detailUrl)
        assertEquals("https://books.fishhawk.top/cover/test.webp", result.single().coverUrl)
        val request = transport.requests.single().toHttpUrl()
        assertEquals("1", request.queryParameter("page"))
        assertEquals("20", request.queryParameter("pageSize"))
        assertEquals("中文 测试", request.queryParameter("query"))
        assertEquals(NoveliaNovelSourceEngine.HOST, request.host)
        assertEquals("0", request.queryParameter("level"))
        assertEquals("0", request.queryParameter("type"))
    }


    @Test
    fun blankKeywordLoadsThePublicNoveliaHomeFeed() = runBlocking {
        val transport = FakeTransport {
            """{"items":[{"providerId":"syosetu","novelId":"n3583hs","titleZh":"首页推荐小说"}]}"""
        }
        val hits = NoveliaNovelSourceEngine(transport).search(source, NovelSearchRequest(""))
        assertEquals("首页推荐小说", hits.single().title)
        assertEquals("", transport.requests.single().toHttpUrl().queryParameter("query"))
        assertEquals("0", transport.requests.single().toHttpUrl().queryParameter("level"))
    }

    @Test
    fun loadsBookDetailsSkipsVolumeHeadingsAndPrefersChineseTranslation() = runBlocking {
        val detailUrl = "https://books.fishhawk.top/api/novel/syosetu/n3583hs"
        val transport = FakeTransport { url ->
            if (url.endsWith("/chapter/ch-1")) {
                """{"paragraphs":["日本語原文"],"sakuraParagraphs":["第一段中文","第二段中文"]}"""
            } else {
                """{
                  "titleZh":"测试小说","titleJp":"テスト小説",
                  "authors":[{"name":"测试作者"}],"introductionZh":"作品简介","cover":"/cover/test.webp",
                  "toc":[
                    {"titleZh":"第一卷"},
                    {"chapterId":"ch-1","titleZh":"第一章"},
                    {"chapterId":"ch-2","titleJp":"第二章"}
                  ]
                }"""
            }
        }
        val engine = NoveliaNovelSourceEngine(transport)
        val detail = engine.loadDetail(source, detailUrl)
        val chapters = engine.loadChapters(source, detail)
        val content = engine.loadContent(source, chapters.first())

        assertEquals("测试小说", detail.title)
        assertEquals("测试作者", detail.author)
        assertEquals("作品简介", detail.description)
        assertEquals(2, chapters.size)
        assertEquals("第一卷 · 第一章", chapters.first().title)
        assertEquals(detailUrl + "/chapter/ch-1", chapters.first().url)
        assertEquals("第一段中文\n\n第二段中文", content.text)
        assertEquals(1, content.pagesLoaded)
    }

    @Test
    fun fallsBackToJapaneseOriginalWhenNoChineseTranslationExists() = runBlocking {
        val transport = FakeTransport {
            """{"paragraphs":["日本語の一段","日本語の二段"],"sakuraParagraphs":[]}"""
        }
        val chapter = NovelChapter(
            title = "原文测试",
            url = "https://books.fishhawk.top/api/novel/syosetu/n3583hs/chapter/ch-1",
            order = 0
        )
        val content = NoveliaNovelSourceEngine(transport).loadContent(source, chapter)
        assertTrue(content.text.startsWith("【日文原文】"))
        assertTrue(content.text.contains("日本語の一段"))
    }

    @Test
    fun refusesExplicitlyLockedChaptersWithoutTryingToUnlockThem() = runBlocking {
        val transport = FakeTransport {
            """{"can_read":false,"is_unlocked":false,"unlock_price":10,"paragraphs":[]}"""
        }
        val chapter = NovelChapter(
            title = "受限章节",
            url = "https://books.fishhawk.top/api/novel/syosetu/n3583hs/chapter/ch-locked",
            order = 0
        )
        val failure = runCatching {
            NoveliaNovelSourceEngine(transport).loadContent(source, chapter)
        }.exceptionOrNull()
        assertTrue(failure?.message.orEmpty().contains("不会尝试绕过"))
    }

    @Test
    fun fullVerificationRequiresSearchDetailTocAndReadableContent() = runBlocking {
        val transport = FakeTransport { url ->
            when {
                url.contains("/api/novel?page=") ->
                    """{"items":[{"providerId":"syosetu","novelId":"n3583hs","titleZh":"测试小说"}]}"""
                url.endsWith("/chapter/ch-1") ->
                    """{"sakuraParagraphs":["可读正文"]}"""
                else ->
                    """{"titleZh":"测试小说","toc":[{"chapterId":"ch-1","titleZh":"第一章"}]}"""
            }
        }
        val report = NoveliaNovelSourceEngine(transport).test(source)
        assertEquals(SourceVerification.CONTENT_PASSED, report.verification)
        assertEquals("CONTENT", report.stage)
        assertTrue(report.safeMessage.contains("完整链路通过"))
        assertEquals(4, transport.requests.size)
    }


    @Test
    fun supportsGptBaiduAndYoudaoTranslationEngines() = runBlocking {
        val cases = listOf(
            Triple(NovelTranslationEngine.GPT, """{"paragraphs":["日本語"],"gptParagraphs":["GPT 中文"]}""", "GPT 中文"),
            Triple(NovelTranslationEngine.BAIDU, """{"paragraphs":["日本語"],"baiduParagraphs":["百度中文"]}""", "百度中文"),
            Triple(NovelTranslationEngine.YOUDAO, """{"paragraphs":["日本語"],"youdaoParagraphs":["有道中文"]}""", "有道中文")
        )
        cases.forEach { (engineChoice, payload, expected) ->
            val transport = FakeTransport { payload }
            val content = NoveliaNovelSourceEngine(transport).loadContent(
                source,
                NovelChapter("测试章", "https://books.fishhawk.top/api/novel/syosetu/n3583hs/chapter/ch-1", 0),
                NovelReadingOptions(engineChoice, NovelContentMode.CHINESE)
            )
            assertEquals(engineChoice.label, content.translationEngineLabel)
            assertEquals(expected, content.text)
        }
    }

    @Test
    fun bilingualModeAlternatesJapaneseAndSelectedTranslationByParagraph() = runBlocking {
        val transport = FakeTransport {
            """{"paragraphs":["日本語一","日本語二"],"sakuraParagraphs":["中文一","中文二"]}"""
        }
        val content = NoveliaNovelSourceEngine(transport).loadContent(
            source,
            NovelChapter("双语章", "https://books.fishhawk.top/api/novel/syosetu/n3583hs/chapter/ch-1", 0),
            NovelReadingOptions(NovelTranslationEngine.SAKURA, NovelContentMode.BILINGUAL)
        )
        assertEquals("中文一\n\n日本語一\n\n中文二\n\n日本語二", content.text)
        assertEquals("中日对照", content.contentModeLabel)
        assertNull(content.translationNotice)
    }


    @Test
    fun bilingualModePreservesParagraphAlignmentAcrossEmptyTranslationEntries() = runBlocking {
        val transport = FakeTransport {
            """{"paragraphs":["日本語一","日本語二","日本語三"],"sakuraParagraphs":["中文一","","中文三"]}"""
        }
        val content = NoveliaNovelSourceEngine(transport).loadContent(
            source,
            NovelChapter("空段落对齐", "https://books.fishhawk.top/api/novel/syosetu/n3583hs/chapter/ch-1", 0),
            NovelReadingOptions(NovelTranslationEngine.SAKURA, NovelContentMode.BILINGUAL)
        )
        assertEquals(
            "中文一\n\n日本語一\n\n日本語二\n\n中文三\n\n日本語三",
            content.text
        )
    }

    @Test
    fun missingPreferredTranslationFallsBackWithVisibleNotice() = runBlocking {
        val transport = FakeTransport {
            """{"paragraphs":["日本語"],"gptParagraphs":["GPT 回退译文"]}"""
        }
        val content = NoveliaNovelSourceEngine(transport).loadContent(
            source,
            NovelChapter("回退章", "https://books.fishhawk.top/api/novel/syosetu/n3583hs/chapter/ch-1", 0),
            NovelReadingOptions(NovelTranslationEngine.SAKURA, NovelContentMode.CHINESE)
        )
        assertEquals("GPT 回退译文", content.text)
        assertEquals("GPT", content.translationEngineLabel)
        assertTrue(content.translationNotice.orEmpty().contains("没有Sakura译文"))
    }

    @Test
    fun japaneseOnlyModeUsesOriginalWithoutDependingOnTranslations() = runBlocking {
        val transport = FakeTransport {
            """{"paragraphs":["日本語の本文"],"sakuraParagraphs":["中文译文"]}"""
        }
        val content = NoveliaNovelSourceEngine(transport).loadContent(
            source,
            NovelChapter("原文章", "https://books.fishhawk.top/api/novel/syosetu/n3583hs/chapter/ch-1", 0),
            NovelReadingOptions(NovelTranslationEngine.BAIDU, NovelContentMode.JAPANESE)
        )
        assertEquals("日本語の本文", content.text)
        assertEquals("日文原文", content.translationEngineLabel)
        assertEquals("仅日文原文", content.contentModeLabel)
    }

    @Test
    fun bilingualModeDegradesGracefullyWhenOnlyOneLanguageIsAvailable() = runBlocking {
        val transport = FakeTransport {
            """{"paragraphs":["只有日文"]}"""
        }
        val content = NoveliaNovelSourceEngine(transport).loadContent(
            source,
            NovelChapter("缺译文", "https://books.fishhawk.top/api/novel/syosetu/n3583hs/chapter/ch-1", 0),
            NovelReadingOptions(NovelTranslationEngine.SAKURA, NovelContentMode.BILINGUAL)
        )
        assertEquals("只有日文", content.text)
        assertTrue(content.translationNotice.orEmpty().contains("缺少中文译文"))
    }

    @Test
    fun dispatchOnlySelectsNativeAdapterForItsOwnBuiltInRecord() {
        assertTrue(NoveliaNovelSourceEngine.supports(source))
        assertTrue(NoveliaNovelSourceEngine.supports(source.copy(baseUrl = "https://n.novelia.cc")))
        assertFalse(NoveliaNovelSourceEngine.supports(source.copy(name = "Imported Novelia source")))
        assertFalse(NoveliaNovelSourceEngine.supports(source.copy(baseUrl = "http://n.novelia.cc")))
    }
}
