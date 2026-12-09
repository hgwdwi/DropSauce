package io.github.hgwdwi.tsubakireader.next

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.source.*
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaLiveNetworkTest {
    @Test fun realKeiyoushiIndex(): Unit = runBlocking {
        assumeTrue("Live network explicitly enabled", liveEnabled())
        val catalog = MihonExtensionCatalogClient().load(INDEX)
        assertTrue("Catalog has no manga extensions", catalog.entries.any { !it.isNovel })
        assertEquals("Unexpected repository signing key", SIGNER, catalog.signingFingerprint?.lowercase())
        val compatible = catalog.entries.count {
            !it.isNovel && (it.extensionLib.toDoubleOrNull() ?: -1.0) in 1.4..1.6
        }
        Log.i(TAG, "LIVE_INDEX entries=${catalog.entries.size} compatible_manga_1_4_to_1_6=$compatible")
        Unit
    }

    @Test fun realOpenLicensedComicThreeConsecutivePages(): Unit = runBlocking {
        assumeTrue("Live network explicitly enabled", liveEnabled())
        val base = "https://www.peppercarrot.com/"
        val source = SourceDescriptor("live-peppercarrot", "Pepper&Carrot (CC BY 4.0)", base,
            """{"schema":"tsubaki-manga-source","schemaVersion":"1",
            "baseUrl":"https://www.peppercarrot.com/","search":{},"detail":{},"chapters":{},
            "pages":{"itemSelector":"img[src*=ep01_Potion-of-Flight]","imageUrl":"@src"}}""", false)
        // This is a real known chapter, NOT a live keyword-search or chapter discovery test.
        val chapter = MangaChapter("Episode 1", base + "en/webcomic/ep01_Potion-of-Flight.html", 0)
        val engine = MangaCssSourceEngine()
        val pages = engine.loadPages(source, chapter)
        assertTrue("Expected at least three real comic pages", pages.size >= 3)
        val digests = mutableSetOf<String>()
        pages.take(3).forEachIndexed { index, page ->
            val bytes = engine.fetchImage(source, page)
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
            assertTrue("Repeated image / possible placeholder", digests.add(digest))
            val bitmap = MangaImageDecoder.decode(bytes)
            try {
                assertTrue("Implausibly small page", bitmap.width >= 200 && bitmap.height >= 200)
                Log.i(TAG, "LIVE_RASTER page=${index + 1} bytes=${bytes.size} decoded=${bitmap.width}x${bitmap.height} sha256=$digest")
            } finally { bitmap.recycle() }
        }
        assertEquals(3, digests.size)
    }

    private fun liveEnabled() = InstrumentationRegistry.getArguments().getString("liveNetwork") == "true"
    companion object {
        const val INDEX = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb"
        const val SIGNER = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"
        private const val TAG = "MangaAcceptance"
    }
}
