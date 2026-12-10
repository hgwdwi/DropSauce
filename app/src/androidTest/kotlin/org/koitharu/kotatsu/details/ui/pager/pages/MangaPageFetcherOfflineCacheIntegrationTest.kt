package org.koitharu.kotatsu.details.ui.pager.pages

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.ImageLoader
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koitharu.kotatsu.core.model.LocalMangaSource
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
	fun mangaPageFetcherDecodesPersistedPageFromDiskWithoutNetworkAccess() = runTest {
		val pageUrl = "https://offline-cache.example/manga/page-${UUID.randomUUID()}.png"
		val expectedBitmap = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888).apply {
			eraseColor(android.graphics.Color.rgb(220, 30, 80))
		}

		// Persist a real decodable PNG through one cache instance, then reopen the same journal
		// through a fresh instance to model the cache state observed after app process recreation.
		val writerCache = createIsolatedPageCache()
		val writtenFile = writerCache.set(pageUrl, expectedBitmap)
		assertTrue("The fixture page should be stored on disk", writtenFile.isFile)
		assertTrue("The stored PNG should not be empty", writtenFile.length() > 0L)

		val readerCache = createIsolatedPageCache()
		val restoredFile = readerCache.get(pageUrl)
		assertNotNull("The fresh cache instance should restore the page journal entry", restoredFile)

		val page = MangaPage(
			id = 7_700_001L,
			url = pageUrl,
			preview = null,
			source = LocalMangaSource,
		)
		val imageLoader = ImageLoader.Builder(context)
			.components {
				add(MangaPageKeyer())
				add(
					MangaPageFetcher.Factory(
						okHttpClient = OkHttpClient(),
						pagesCache = readerCache,
						mangaRepositoryFactory = mangaRepositoryFactory,
						imageProxyInterceptor = imageProxyInterceptor,
					),
				)
			}
			.build()
		try {
			// Exercise the real Coil request pipeline and production MangaPageFetcher factory.
			// The reserved .example domain has no network route; success must come from disk cache.
			val result = imageLoader.execute(
				ImageRequest.Builder(context)
					.data(page)
					.build(),
			)
			assertTrue("The persisted PNG should decode successfully", result is SuccessResult)
			val success = result as SuccessResult
			assertEquals(DataSource.DISK, success.dataSource)
			assertTrue("Coil should return a decoded bitmap", success.drawable is BitmapDrawable)
			val decoded = (success.drawable as BitmapDrawable).bitmap
			assertEquals(expectedBitmap.width, decoded.width)
			assertEquals(expectedBitmap.height, decoded.height)
			assertEquals(expectedBitmap.getPixel(0, 0), decoded.getPixel(0, 0))
			val cachedAfterDecode = readerCache.get(pageUrl)
			assertNotNull("The decoded page should remain in the disk cache", cachedAfterDecode)
			assertEquals(writtenFile.length(), checkNotNull(cachedAfterDecode).length())
		} finally {
			imageLoader.shutdown()
		}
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
