package io.github.hgwdwi.tsubakireader.next.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NovelContentAcceptanceTest {
    @Test fun rejectsEmptyShortAndPunctuationOnlySamples() {
        listOf("", "短篇序章", "。！？".repeat(200), "字".repeat(119)).forEach {
            assertNotNull(NovelContentAcceptance.rejectionReason(it))
        }
        assertNull(NovelContentAcceptance.rejectionReason("字".repeat(120)))
    }

    @Test fun rejectsAccessNoticesEvenWhenLongEnough() {
        val tail = " ".plus("會員資格說明".repeat(30))
        listOf("請先登入", "请先登录", "Access denied", "ログインしてください").forEach {
            val reason = NovelContentAcceptance.rejectionReason(it + tail)
            assertTrue(reason.orEmpty().contains("访问限制"))
        }
    }

    @Test fun countsChineseJapaneseAndLatinWithoutWhitespaceOrPunctuation() {
        assertEquals(7, NovelContentAcceptance.meaningfulCharacters("漢字、かな A1 2！"))
        assertNull(NovelContentAcceptance.rejectionReason("夜明けの街を歩いた。古い橋の向こうに朝日が差し込む。".repeat(12)))
    }
}
