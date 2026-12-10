package org.koitharu.kotatsu.details.ui.pager.pages

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.ImageLoader
import coil3.toBitmap
import coil3.decode.DataSource
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject

@HiltAndroidTest
@RunWith(AndroidJUnit4::class)
class MangaPageFetcherNetworkCacheIntegrationTest {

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
		isolatedRoot = File(context.cacheDir, "page-fetcher-network-${UUID.randomUUID()}")
		assertTrue("Could not create isolated cache root", isolatedRoot.mkdirs())
	}

	@After
	fun tearDown() {
		isolatedRoot.deleteRecursively()
	}

	@Test
	fun mangaPageFetcherCachesNetworkImageAndUsesDiskAfterCacheReopen() = runTest {
		val pageUrl = "https://network-cache.example/manga/page-${UUID.randomUUID()}.png"
		val expectedBitmap = Bitmap.createBitmap(5, 4, Bitmap.Config.ARGB_8888).apply {
			eraseColor(android.graphics.Color.rgb(35, 145, 210))
		}
		val pngOutput = ByteArrayOutputStream()
		assertTrue("The PNG fixture should encode successfully", expectedBitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOutput))
		val pngBytes = pngOutput.toByteArray()
		assertTrue("The PNG fixture should not be empty", pngBytes.isNotEmpty())

		val networkRequests = AtomicInteger(0)
		val fakeHttpClient = OkHttpClient.Builder()
			.addInterceptor { chain ->
				networkRequests.incrementAndGet()
					Response.Builder()
						.request(chain.request())
						.protocol(Protocol.HTTP_1_1)
						.code(200)
						.message("Synthetic image response")
						.body(pngBytes.toResponseBody("image/png".toMediaType()))
						.build()
			}
			.build()

		val page = MangaPage(
			id = 7_700_002L,
			url = pageUrl,
			preview = null,
			source = LocalMangaSource,
		)

		val networkCache = createIsolatedPageCache()
		val networkLoader = createImageLoader(fakeHttpClient, networkCache)
		try {
			val result = networkLoader.execute(
				ImageRequest.Builder(context)
					.data(page)
					.allowHardware(false)
					.build(),
			)
			assertTrue("A successful synthetic HTTP response should decode", result is SuccessResult)
			val success = result as SuccessResult
			assertEquals(DataSource.NETWORK, success.dataSource)
			val decoded = success.image.toBitmap(
				success.image.width,
				success.image.height,
				Bitmap.Config.ARGB_8888,
			)
			assertEquals(expectedBitmap.width, decoded.width)
			assertEquals(expectedBitmap.height, decoded.height)
			assertEquals(expectedBitmap.getPixel(0, 0), decoded.getPixel(0, 0))
		} finally {
			networkLoader.shutdown()
		}

		assertEquals("The cache-miss path should make exactly one HTTP request", 1, networkRequests.get())
		val restoredCache = createIsolatedPageCache()
		val restoredFile = restoredCache.get(pageUrl)
		assertNotNull("The successful network response should be persisted", restoredFile)

		val offlineLoader = createImageLoader(fakeHttpClient, restoredCache)
		try {
			val result = offlineLoader.execute(
				ImageRequest.Builder(context)
					.data(page)
					.allowHardware(false)
					.build(),
			)
			assertTrue("The persisted image should decode after cache reopen", result is SuccessResult)
			val success = result as SuccessResult
			assertEquals(DataSource.DISK, success.dataSource)
			val decoded = success.image.toBitmap(
				success.image.width,
				success.image.height,
				Bitmap.Config.ARGB_8888,
			)
			assertEquals(expectedBitmap.width, decoded.width)
			assertEquals(expectedBitmap.height, decoded.height)
			assertEquals(expectedBitmap.getPixel(0, 0), decoded.getPixel(0, 0))
		} finally {
			offlineLoader.shutdown()
		}
		assertEquals("The offline cache hit must not issue a second HTTP request", 1, networkRequests.get())
	}

	@Test
	fun mangaPageFetcherDoesNotPersistSvgPlaceholderResponse() = runTest {
		val pageUrl = "https://network-cache.example/manga/svg-placeholder-${UUID.randomUUID()}.svg"
		val svgBytes = """
			<svg xmlns="http://www.w3.org/2000/svg" width="1" height="1">
				<rect width="1" height="1" fill="#ffffff"/>
			</svg>
		""".trimIndent().toByteArray(Charsets.UTF_8)
		val networkRequests = AtomicInteger(0)
		val fakeHttpClient = OkHttpClient.Builder()
			.addInterceptor { chain ->
				networkRequests.incrementAndGet()
				Response.Builder()
					.request(chain.request())
					.protocol(Protocol.HTTP_1_1)
					.code(200)
					.message("Synthetic SVG placeholder response")
					.body(svgBytes.toResponseBody("image/svg+xml".toMediaType()))
					.build()
			}
			.build()
		val page = MangaPage(
			id = 7_700_004L,
			url = pageUrl,
			preview = null,
			source = LocalMangaSource,
		)
		val pageCache = createIsolatedPageCache()

		val firstLoader = createImageLoader(fakeHttpClient, pageCache)
		try {
			firstLoader.execute(
				ImageRequest.Builder(context)
					.data(page)
					.allowHardware(false)
					.build(),
			)
		} finally {
			firstLoader.shutdown()
		}
		assertEquals(1, networkRequests.get())
		assertNull(
			"An SVG response must not be persisted as a manga page; it may be a source placeholder",
			pageCache[pageUrl],
		)

		val retryLoader = createImageLoader(fakeHttpClient, createIsolatedPageCache())
		try {
			retryLoader.execute(
				ImageRequest.Builder(context)
					.data(page)
					.allowHardware(false)
					.build(),
			)
		} finally {
			retryLoader.shutdown()
		}
		assertEquals("A later attempt must reach the network again instead of reusing the SVG", 2, networkRequests.get())
	}

	private fun createImageLoader(okHttpClient: OkHttpClient, cache: LocalStorageCache): ImageLoader {
		return ImageLoader.Builder(context)
			.components {
				add(MangaPageKeyer())
				add(
					MangaPageFetcher.Factory(
						okHttpClient = okHttpClient,
						pagesCache = cache,
						mangaRepositoryFactory = mangaRepositoryFactory,
						imageProxyInterceptor = imageProxyInterceptor,
					),
				)
			}
			.build()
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
