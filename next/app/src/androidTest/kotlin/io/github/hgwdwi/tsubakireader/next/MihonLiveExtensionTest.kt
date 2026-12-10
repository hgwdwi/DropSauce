package io.github.hgwdwi.tsubakireader.next

import android.os.Build
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.runtime.*
import io.github.hgwdwi.tsubakireader.next.source.*
import java.security.MessageDigest
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in only, on a clean emulator; caller must supply independently approved APK hash. */
@RunWith(AndroidJUnit4::class)
class MihonLiveExtensionTest {
    @Test fun trustedExtensionSearchChapterAndThreePages() {
        runBlocking {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("Third-party code execution not requested", args.getString("liveExtension") == "true")
        require(Build.HARDWARE.contains("ranchu", true) || Build.HARDWARE.contains("goldfish", true)) {
            "This test is restricted to disposable emulators"
        }
        val pkg = requireNotNull(args.getString("extensionPackage"))
        val approvedHash = requireNotNull(args.getString("extensionSha256")).lowercase()
        val sourceName = requireNotNull(args.getString("sourceName"))
        val keyword = requireNotNull(args.getString("keyword"))
        val expectedTitle = requireNotNull(args.getString("expectedTitle"))
        require(Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$").matches(pkg))
        require(Regex("^[0-9a-f]{64}$").matches(approvedHash))
        require(listOf(sourceName, keyword, expectedTitle).all { it.isNotBlank() })
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val runtime = MihonExtensionRuntime(ctx)
        require(runtime.getInstalledPrivateExtensions().isEmpty()) { "Use a clean emulator; refusing to touch existing extensions" }
        val catalog = MihonExtensionCatalogClient().load(MangaLiveNetworkTest.INDEX)
        assertEquals(MangaLiveNetworkTest.SIGNER, catalog.signingFingerprint?.lowercase())
        val entry = catalog.entries.single { it.packageName == pkg && !it.isNovel }
        val prepared = MihonExtensionApkPreparer(ctx.cacheDir,
            AndroidPackageManagerMihonApkInspector(ctx.packageManager)).prepare(entry, MangaLiveNetworkTest.SIGNER)
        try {
            assertEquals("APK bytes not pre-approved; refusing execution", approvedHash, prepared.sha256.lowercase())
            val results = runtime.installPreparedApk(prepared)
            val engine = MihonMangaSourceEngine()
            val source = engine.replaceLoadedExtensions(results).single { it.name == sourceName }
            Log.i("MangaAcceptance", "LIVE_EXTENSION_LOADED package=$pkg version=${prepared.versionName} sha256=$approvedHash")
            val hit = engine.search(source, MangaSearchRequest(keyword)).firstOrNull {
                it.title.equals(expectedTitle, ignoreCase = true)
            } ?: error("Expected authorized title not found")
            Log.i("MangaAcceptance", "LIVE_MIHON_SEARCH_PASS title=${hit.title}")
            val detail = engine.loadDetail(source, hit.detailUrl)
            val chapters = engine.loadChapters(source, detail)
            assertTrue("Empty chapter list", chapters.isNotEmpty())
            // Use an exact chapter title rather than silently choosing arbitrary content.
            val chapterTitle = requireNotNull(args.getString("chapterTitle"))
            val chapter = chapters.single { it.title == chapterTitle }
            val pages = engine.loadPages(source, chapter)
            assertTrue("Expected at least three consecutive pages", pages.size >= 3)
            Log.i("MangaAcceptance", "LIVE_MIHON_CHAPTER_PASS chapter=${chapter.title} pages=${pages.size}")
            val digests = mutableSetOf<String>()
            for (page in pages.take(3)) {
                val bytes = engine.fetchImage(source, page)
                val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
                    .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
                assertTrue("Duplicate page", digests.add(hash))
                val bitmap = MangaImageDecoder.decode(bytes)
                try {
                    assertTrue(bitmap.width >= 200 && bitmap.height >= 200)
                    Log.i("MangaAcceptance", "LIVE_MIHON_PAGE index=${page.pageNumber} bytes=${bytes.size} sha256=$hash")
                } finally { bitmap.recycle() }
            }
            val restoredEngine = MihonMangaSourceEngine()
            val restored = restoredEngine.replaceLoadedExtensions(
                MihonExtensionRuntime(ctx).reloadPrivateExtensions()
            )
            assertTrue("Reload lost source", restored.any { it.id == source.id })
            MihonSourcePersistenceAcceptance.verify(ctx, restoredEngine.sourceRecords(), source.id)
            Log.i("MangaAcceptance", "LIVE_MIHON_PIPELINE_PASS pages=3 reload=PASS")
        } finally {
            try {
                runtime.uninstallPrivateExtension(pkg)
                assertFalse(
                    "Private extension APK remained after uninstall",
                    File(ctx.filesDir, "exts/$pkg.ext").exists()
                )
                assertTrue(
                    "Private extension metadata still lists the uninstalled package",
                    runtime.getInstalledPrivateExtensions().none { it.pkgName == pkg }
                )
            } finally {
                prepared.file.delete()
                assertFalse("Prepared temporary APK was not deleted", prepared.file.exists())
            }
            Log.i("MangaAcceptance", "LIVE_MIHON_CLEANUP_PASS uninstall=PASS private_apk_deleted=PASS prepared_apk_deleted=PASS")
        }
            }
    }

}
