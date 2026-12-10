package org.koitharu.kotatsu.local.data

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class LocalStorageCacheIntegrationTest {

	private val context: Context
		get() = InstrumentationRegistry.getInstrumentation().targetContext

	private lateinit var isolatedRoot: File

	@Before
	fun setUp() {
		isolatedRoot = File(context.cacheDir, "page-cache-integration-${UUID.randomUUID()}")
		assertTrue("Could not create isolated cache root", isolatedRoot.mkdirs())
	}

	@After
	fun tearDown() {
		isolatedRoot.deleteRecursively()
	}

	@Test
	fun cachedPageSurvivesDiskCacheReopenAndClearRemovesIt() = runTest {
		val url = "https://offline-cache.example/manga/page-${UUID.randomUUID()}.jpg"
		val expectedBytes = ByteArray(16_384) { index -> (index % 251).toByte() }

		val firstCache = createIsolatedPageCache()
		val cachedFile = firstCache.set(url, Buffer().write(expectedBytes), mimeType = null)
		assertTrue(cachedFile.isFile)
		assertArrayEquals(expectedBytes, cachedFile.readBytes())

		// A fresh LocalStorageCache reconstructs its index from the on-disk journal,
		// which is the path used after the application process is recreated.
		val reopenedCache = createIsolatedPageCache()
		val restoredFile = reopenedCache.get(url)
		assertNotNull("The cached page was not restored from disk", restoredFile)
		assertArrayEquals(expectedBytes, checkNotNull(restoredFile).readBytes())

		reopenedCache.clear()
		assertNull("Clearing the page cache must remove its journal entry", reopenedCache.get(url))
		assertFalse("Clearing the page cache must remove the stored file", cachedFile.exists())
	}

	@Test
	fun emptyPageResponseIsRejectedAndNeverCached() = runTest {
		val url = "https://offline-cache.example/manga/empty-${UUID.randomUUID()}.jpg"
		val cache = createIsolatedPageCache()

		val error = runCatching {
			cache.set(url, Buffer(), mimeType = null)
		}.exceptionOrNull()

		assertTrue("An empty page body must be rejected", error is org.koitharu.kotatsu.core.exceptions.NoDataReceivedException)
		assertNull("An empty page body must not create a cache entry", cache.get(url))
	}

	private fun createIsolatedPageCache(): LocalStorageCache {
		val isolatedContext = object : ContextWrapper(context) {
			override fun getCacheDir(): File = isolatedRoot
			override fun getExternalCacheDirs(): Array<File> = emptyArray()
		}
		return LocalStorageCache(
			context = isolatedContext,
			dir = CacheDir.PAGES,
			defaultSize = 2L * 1024L * 1024L,
			minSize = 1L * 1024L * 1024L,
		)
	}
}
