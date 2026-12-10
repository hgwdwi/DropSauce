package org.koitharu.kotatsu.details.ui.pager.pages

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.core.model.LocalMangaSource
import org.koitharu.kotatsu.core.network.MangaHttpClient
import org.koitharu.kotatsu.core.network.imageproxy.ImageProxyInterceptor
import org.koitharu.kotatsu.core.parser.MangaRepository
import org.koitharu.kotatsu.local.data.CacheDir
import org.koitharu.kotatsu.local.data.LocalStorageCache
import org.koitharu.kotatsu.parsers.model.MangaPage
import java.io.File
import java.util.UUID
import javax.inject.Inject

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class MangaPageFetcherOfflineCacheIntegrationTest {

	@get:Rule
	var hiltRule = HiltAndroidRule(this)

	@Inject
	lateinit var mangaRepositoryFactory: MangaRepository.Factory

	@Inject
	lateinit var imageProxyInterceptor: ImageProxyInterceptor

	@Inject
	lateinit var imageLoader: ImageLoader

	@Inject
	@MangaHttpClient
	lateinit var okHttpClient: OkHttpClient

	private val context: Context
		get() = InstrumentationRegistry.getInstrumentation().targetContext

	private lateinit var isolatedRoot: File

	@Before
	fun setUp() {
		hiltRule.inject()
		isolatedRoot = File(context.cacheDir, "page-fetcher-offline-${UUID.randomUUID()}")
		assertTrue("Could not create isolated cache root", isolatedRoot.mkdirs())
	}

	@After
	fun tearDown() {
		isolatedRoot.deleteRecursively()
	}

	@Test
	fun mangaPageFetcherReturnsPersistedPageFromDiskWithoutNetworkAccess() = runTest {
		val pageUrl = "https://offline-cache.example/manga/page-${UUID.randomUUID()}.jpg"
		val expectedBytes = ByteArray(24_576) { index -> (index % 239).toByte() }

		// Persist the bytes through one cache instance, then create a fresh instance to model
		// the cache state observed after the app process is recreated.
		val writerCache = createIsolatedPageCache()
		val writtenFile = writerCache.set(pageUrl, Buffer().write(expectedBytes), mimeType = null)
		assertTrue("The fixture page should be stored on disk", writtenFile.isFile)
		assertEquals(expectedBytes.size.toLong(), writtenFile.length())

		val readerCache = createIsolatedPageCache()
		val restoredFile = readerCache.get(pageUrl)
		assertNotNull("The fresh cache instance should restore the page journal entry", restoredFile)

		val page = MangaPage(
			id = 7_700_001L,
			url = pageUrl,
			preview = null,
			source = LocalMangaSource,
		)
		val fetcher = MangaPageFetcher(
			okHttpClient = okHttpClient,
			pagesCache = readerCache,
			options = Options(context = context),
			page = page,
			mangaRepositoryFactory = mangaRepositoryFactory,
			imageProxyInterceptor = imageProxyInterceptor,
			imageLoader = imageLoader,
		)

		// The URL uses the reserved .example domain. This succeeds only if the real Coil
		// fetcher takes its disk-cache branch instead of attempting an HTTP request.
		val result = fetcher.fetch()
		assertTrue("A restored page should be returned as a source result", result is SourceFetchResult)
		assertEquals(DataSource.DISK, (result as SourceFetchResult).dataSource)
		assertEquals(expectedBytes.size.toLong(), checkNotNull(readerCache.get(pageUrl)).length())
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
