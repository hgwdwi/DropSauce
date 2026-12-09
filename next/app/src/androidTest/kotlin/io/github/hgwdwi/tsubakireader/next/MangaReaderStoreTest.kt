package io.github.hgwdwi.tsubakireader.next

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.hgwdwi.tsubakireader.next.reader.*
import io.github.hgwdwi.tsubakireader.next.source.*
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MangaReaderStoreTest {
    @Test fun cacheAndRetryAndProgressAreIndependentOfNetwork() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val store = MangaReaderStore(ctx)
        store.clearCache()
        val bitmap = Bitmap.createBitmap(32, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val png = ByteArrayOutputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it); it.toByteArray() }
        bitmap.recycle()
        var requests = 0
        val engine = object : MangaSourceEngine {
            override val engineId = "fixture"
            override suspend fun test(source: SourceDescriptor): SourceTestReport = error("unused")
            override suspend fun search(source: SourceDescriptor, request: MangaSearchRequest): List<MangaSearchHit> = error("unused")
            override suspend fun loadDetail(source: SourceDescriptor, detailUrl: String): MangaDetail = error("unused")
            override suspend fun loadChapters(source: SourceDescriptor, detail: MangaDetail): List<MangaChapter> = error("unused")
            override suspend fun loadPages(source: SourceDescriptor, chapter: MangaChapter): List<MangaPageRef> = error("unused")
            override suspend fun fetchImage(source: SourceDescriptor, page: MangaPageRef): ByteArray {
                requests++
                return png
            }
        }
        val source = SourceDescriptor("fixture-reader", "Fixture", "https://example.org", "{}", false)
        val session = MangaReaderSession(source, "r1", engine, "Fixture", "book",
            listOf(MangaChapter("Ch1", "/1", 0)), 0,
            (0..2).map { MangaPageRef(it, "https://example.org/$it.png") })
        try {
            store.image(session, 0).recycle()
            store.image(session, 0).recycle()
            assertEquals(1, requests)
            store.image(session, 0, refresh = true).recycle()
            assertEquals(2, requests)
            store.prefetch(session, 0)
            assertEquals(4, requests)
            store.image(session, 2).recycle()
            assertEquals(4, requests)
            store.image(session.copy(revision = "r2"), 0).recycle()
            assertEquals(5, requests)
            store.save(session, 2)
            assertEquals(2, MangaReaderStore(ctx).restore(session))
            assertEquals(2, MangaReaderStore(ctx).restore(session.copy(revision = "r2")))
        } finally {
            store.save(session, 0)
            store.clearCache()
        }
    }
}
