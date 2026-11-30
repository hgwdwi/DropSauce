package org.koitharu.kotatsu.legado

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class OnlineNovelMixedContentTest {
    private val origin = "https://example.com/"
    private val chapter = origin + "book/chapter"
    private fun parse(html: String) = OnlineNovelMixedContent.parse(html, chapter, origin)

    @Test fun preservesOrderAndResolvesRelativeImages() {
        val content = parse("""<p>前</p><img data-src="../a.png"><p>中</p><img src="/b.jpg"><p>后</p>""")
        val blocks = content.blocks
        val images = blocks.filterIsInstance<OnlineNovelMixedContent.Block.Image>()
        assertEquals(listOf(origin + "a.png", origin + "b.jpg"), images.map { it.url })
        assertEquals(listOf("前", "中", "后"), blocks.filterIsInstance<OnlineNovelMixedContent.Block.Text>()
            .map { it.text.trim() }.filter { it.isNotEmpty() })
        assertEquals(content.text, blocks.filterIsInstance<OnlineNovelMixedContent.Block.Text>().joinToString("") { it.text })
        assertTrue(images[0].start < images[1].start)
        assertEquals(images[0], blocks[OnlineNovelMixedContent.indexForOffset(blocks, images[0].start)])
    }

    @Test fun rejectsExternalAndActiveContent() {
        val content = parse("""<p>安全</p><img src="https://foreign.example/a.png"><img src="data:image/png;base64,AA"><script>unsafe()</script><img src="/ok.png">""")
        assertEquals(listOf(origin + "ok.png"), content.blocks.filterIsInstance<OnlineNovelMixedContent.Block.Image>().map { it.url })
        assertFalse(content.text.contains("unsafe"))
    }

    @Test fun consecutiveAndImageOnlyChaptersRemainReadable() = runBlocking {
        val content = parse("""<img src="/one.png"><img src="/two.jpg">""")
        assertEquals("", content.text)
        assertEquals(listOf(0, 0), content.blocks.map { it.start })
        assertEquals(0, OnlineNovelMixedContent.indexForOffset(content.blocks, 0))
        val session = OnlineNovelSession(listOf(LegadoCssReader.Chapter("Images", chapter)),
            { error("Plain loader must not run") }, loadMixed = { content })
        val page = session.open()
        assertEquals(content.blocks, page.blocks)
        assertEquals(0, page.position.characterOffset)
    }

    @Test fun restoresConsecutiveImageOrdinalAndFallsBackWhenAnchorChanges() = runBlocking {
        val content = parse("""<img src="/a.png"><img src="/b.png"><p>正文</p>""")
        val session = OnlineNovelSession(listOf(LegadoCssReader.Chapter("Images", chapter)),
            { error("Plain loader must not run") }, loadMixed = { content })
        val secondImage = session.restore(OnlineNovelSession.Position(chapter, 0, 1))!!
        assertEquals(1, secondImage.position.blockIndex)
        val stale = session.restore(OnlineNovelSession.Position(chapter, 1, 1))!!
        assertNull(stale.position.blockIndex)
        assertNull(session.restore(OnlineNovelSession.Position(chapter, 0, 999))!!.position.blockIndex)
    }

    @Test fun plainUnicodeFallbackRetainsTextAndFlag() {
        val original = "第一段😀\n第二段" + "文".repeat(300)
        val content = OnlineNovelMixedContent.plain(original, fallback = true)
        assertTrue(content.textOnlyFallback)
        assertEquals(original, content.blocks.filterIsInstance<OnlineNovelMixedContent.Block.Text>().joinToString("") { it.text })
    }

    @Test fun capsImagesAndKeepsTrailingText() {
        val content = parse((1..45).joinToString("") { """<img src="/$it.png">""" } + "<p>尾</p>")
        assertEquals(40, content.blocks.filterIsInstance<OnlineNovelMixedContent.Block.Image>().size)
        assertEquals("尾", content.text.trim())
    }
}
