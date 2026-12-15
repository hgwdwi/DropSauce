package io.github.hgwdwi.tsubakireader.next.source

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class MasiroStaticDirectoryTest {
    private val base = "https://masiro.me"
    private fun fixture(chapters: String) = Jsoup.parse("""
        <script id="f-chapters-json" type="application/json">[{"id":1},{"id":2}]</script>
        <script id="chapters-json" type="application/json">$chapters</script>
    """.trimIndent())

    @Test fun preservesVolumeOrderAndLockedChapterIdentity() {
        val root = fixture("""[
            {"id":20,"parent_id":2,"title":"第三章","cost":0},
            {"id":10,"parent_id":1,"title":"第一章","cost":0},
            {"id":11,"parent_id":1,"title":"第二章","cost":5}
        ]""")
        val chapters = MasiroStaticDirectory.chapters(root, base)
        assertEquals(listOf("第一章", "第二章", "第三章"), chapters.map { it.title })
        assertEquals(listOf(false, true, false), chapters.map { it.locked })
        assertEquals(listOf(0, 1, 2), chapters.map { it.order })
        assertEquals("$base/admin/novelReading?cid=11", chapters[1].url)
    }

    @Test fun rejectsUnknownPriceOrInvalidVolumeRatherThanAssumingFree() {
        listOf(
            """[{"id":10,"parent_id":1,"title":"第一章"}]""",
            """[{"id":10,"parent_id":1,"title":"第一章","cost":-1}]""",
            """[{"id":10,"parent_id":9,"title":"第一章","cost":0}]""",
            """[{"id":10,"parent_id":1,"title":"第一章","cost":0},{"id":10,"parent_id":2,"title":"重复","cost":0}]"""
        ).forEach { assertTrue(runCatching { MasiroStaticDirectory.chapters(fixture(it), base) }.isFailure) }
    }

    @Test fun refusesAccessAndPaymentPrompts() {
        listOf("<div class='pay'>立即打钱</div>", "<div class='content'>小孩子不能看</div>",
            "<form action='/admin/pay'></form>", "<input class='cost' value='5'>").forEach {
            assertTrue(runCatching { MasiroStaticDirectory.rejectAccess(Jsoup.parse(it)) }.isFailure)
        }
        MasiroStaticDirectory.rejectAccess(Jsoup.parse("<div class='nvl-content'>公开正文</div>"))
        assertFalse(MasiroStaticDirectory.applies("https://masiro.me.example.test"))
    }
}
