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

    @Test fun realPepperCarrotLatestToReaderPipeline(): Unit = runBlocking {
        assumeTrue("Live network explicitly enabled", liveEnabled())
        val base = "https://www.peppercarrot.com/en/webcomics/peppercarrot.html"
        val source = SourceDescriptor(
            id = "live-peppercarrot",
            name = "Pepper&Carrot (CC BY 4.0)",
            baseUrl = base,
            rawConfiguration = """{
                "schema":"tsubaki-manga-source",
                "schemaVersion":"1",
                "baseUrl":"https://www.peppercarrot.com/",
                "search":{
                    "url":"https://www.peppercarrot.com/en/webcomics/peppercarrot.html",
                    "itemSelector":"a[href*='/webcomic/ep']",
                    "title":"@text",
                    "detailUrl":"@href"
                },
                "latest":{
                    "url":"https://www.peppercarrot.com/en/webcomics/peppercarrot.html",
                    "itemSelector":"a[href*='/webcomic/ep']",
                    "title":"@text",
                    "detailUrl":"@href"
                },
                "detail":{"title":"h1, h2"},
                "chapters":{
                    "itemSelector":"a[href*='/webcomic/ep']",
                    "title":"@text",
                    "url":"@href"
                },
                "pages":{
                    "itemSelector":"img[src*='_Pepper-and-Carrot_by-David-Revoy_E']",
                    "imageUrl":"@src"
                }
            }""",
            enabled = true
        )
        val engine = MangaCssSourceEngine()

        // Exercise the production CSS engine from a real series listing, not a hand-built chapter.
        val latest = engine.browsePage(
            source,
            MangaBrowseRequest(mode = MangaDiscoveryMode.LATEST, page = 1)
        )
        assertTrue("Latest feed did not return real episodes", latest.hits.size >= 30)
        assertTrue("Latest feed did not include Episode 39", latest.hits.any {
            it.detailUrl.contains("ep39_The-Tavern")
        })
        Log.i(TAG, "LIVE_BROWSE mode=LATEST hits=${latest.hits.size}")

        val detail = engine.loadDetail(source, base)
        assertTrue("Series detail title was not parsed", detail.title.contains("Pepper", ignoreCase = true))
        Log.i(TAG, "LIVE_DETAIL title=${detail.title}")

        val chapters = engine.loadChapters(source, detail)
        assertTrue("Real chapter list was not parsed", chapters.size >= 30)
        val chapter = chapters.firstOrNull { it.url.contains("ep39_The-Tavern") }
            ?: error("Episode 39 was not present in the parsed chapter list")
        Log.i(TAG, "LIVE_CHAPTERS count=${chapters.size} selected=${chapter.title}")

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

    @Test fun realCopyMangaNativeApiToReaderPipeline(): Unit = runBlocking {
        assumeTrue("Live network explicitly enabled", liveEnabled())
        val record = NativeCopyApiMangaSourcePresets.records().first()
        assertFalse("Built-in Copy Manga source must remain disabled until user verification", record.enabled)
        exerciseNativeApiSource(record, CopyApiNativeMangaSourceEngine(), "COPY")
    }

    @Test fun realReLaMangaNativeApiToReaderPipeline(): Unit = runBlocking {
        assumeTrue("Live network explicitly enabled", liveEnabled())
        val record = NativeCopyApiMangaSourcePresets.records().last()
        assertFalse("Built-in ReLa Manga source must remain disabled until user verification", record.enabled)
        exerciseNativeApiSource(record, CopyApiNativeMangaSourceEngine(), "RELA")
    }

    private suspend fun exerciseNativeApiSource(
        record: io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity,
        engine: MangaSourceEngine,
        label: String
    ) {
        val source = SourceDescriptor(
            id = record.id,
            name = record.name,
            baseUrl = record.sourceUrl,
            rawConfiguration = record.rawJson,
            enabled = record.enabled
        )
        val test = engine.test(source)
        assertEquals(label + " API connectivity failed: " + test.safeMessage,
            SourceVerification.CONNECTIVITY_PASSED, test.verification)

        val popular = engine.browsePage(
            source,
            MangaBrowseRequest(mode = MangaDiscoveryMode.POPULAR, page = 1)
        )
        assertTrue(label + " popular feed returned no entries", popular.hits.isNotEmpty())
        val firstHit = popular.hits.first()
        val search = engine.searchPage(source, MangaSearchRequest(firstHit.title))
        assertTrue(label + " title search returned no entries for " + firstHit.title, search.hits.isNotEmpty())

        var selectedTitle: String? = null
        var selectedChapter: MangaChapter? = null
        var selectedPages: List<MangaPageRef> = emptyList()
        var chaptersChecked = 0
        for (hit in popular.hits.take(3)) {
            val detail = runCatching { engine.loadDetail(source, hit.detailUrl) }.getOrNull() ?: continue
            val chapters = runCatching { engine.loadChapters(source, detail) }.getOrDefault(emptyList())
            chaptersChecked += chapters.size
            for (chapter in chapters.take(10)) {
                val pages = runCatching { engine.loadPages(source, chapter) }.getOrDefault(emptyList())
                if (pages.size >= 3) {
                    selectedTitle = detail.title
                    selectedChapter = chapter
                    selectedPages = pages
                    break
                }
            }
            if (selectedChapter != null) break
        }
        val chapter = selectedChapter ?: error(label + " did not expose an accessible chapter with three pages")
        assertTrue(label + " selected title is blank", !selectedTitle.isNullOrBlank())
        assertTrue(label + " returned too few pages", selectedPages.size >= 3)

        val digests = mutableSetOf<String>()
        selectedPages.take(3).forEachIndexed { index, page ->
            val bytes = engine.fetchImage(source, page)
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
                .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
            assertTrue(label + " repeated image / possible placeholder", digests.add(digest))
            val bitmap = MangaImageDecoder.decode(bytes)
            try {
                assertTrue(label + " image width is implausibly small", bitmap.width >= 200)
                assertTrue(label + " image height is implausibly small", bitmap.height >= 200)
                Log.i(TAG, "LIVE_NATIVE_${label}_RASTER page=${index + 1} bytes=${bytes.size} " +
                    "decoded=${bitmap.width}x${bitmap.height} sha256=$digest")
            } finally {
                bitmap.recycle()
            }
        }
        assertEquals(3, digests.size)
        Log.i(
            TAG,
            "LIVE_NATIVE_${label}_PASS title=${selectedTitle} chapter=${chapter.title} " +
                "searchHits=${search.hits.size} chaptersChecked=$chaptersChecked pages=3 uniqueImages=3 " +
                "verificationDisabled=true third_party_executed=NO"
        )
    }

    private fun liveEnabled() = InstrumentationRegistry.getArguments().getString("liveNetwork") == "true"
    companion object {
        const val INDEX = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb"
        const val SIGNER = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"
        private const val TAG = "MangaAcceptance"
    }
}
