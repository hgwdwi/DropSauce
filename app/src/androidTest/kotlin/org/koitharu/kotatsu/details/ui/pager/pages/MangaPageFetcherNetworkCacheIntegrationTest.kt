package org.koitharu.kotatsu.details.ui.pager.pages

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import coil3.ImageLoader
import coil3.toBitmap
import coil3.decode.DataSource
import coil3.request.ErrorResult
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
	fun mangaPageFetcherDoesNotCacheFailedResponseAndCanRetrySuccessfully() = runTest {
		val pageUrl = "https://network-cache.example/manga/retry-${UUID.randomUUID()}.png"
		val expectedBitmap = Bitmap.createBitmap(6, 3, Bitmap.Config.ARGB_8888).apply {
			eraseColor(android.graphics.Color.rgb(210, 95, 35))
		}
		val pngOutput = ByteArrayOutputStream()
		assertTrue("The retry PNG fixture should encode successfully", expectedBitmap.compress(Bitmap.CompressFormat.PNG, 100, pngOutput))
		val pngBytes = pngOutput.toByteArray()
		val networkRequests = AtomicInteger(0)
		val fakeHttpClient = OkHttpClient.Builder()
			.addInterceptor { chain ->
				if (networkRequests.incrementAndGet() == 1) {
					Response.Builder()
						.request(chain.request())
						.protocol(Protocol.HTTP_1_1)
						.code(503)
						.message("Synthetic temporary failure")
						.body("temporarily unavailable".toResponseBody("text/plain".toMediaType()))
						.build()
				} else {
					Response.Builder()
						.request(chain.request())
						.protocol(Protocol.HTTP_1_1)
						.code(200)
						.message("Synthetic retry image response")
						.body(pngBytes.toResponseBody("image/png".toMediaType()))
						.build()
				}
			}
			.build()
		val page = MangaPage(
			id = 7_700_003L,
			url = pageUrl,
			preview = null,
			source = LocalMangaSource,
		)

		val failedLoader = createImageLoader(fakeHttpClient, createIsolatedPageCache())
		try {
			val firstResult = failedLoader.execute(
				ImageRequest.Builder(context)
					.data(page)
					.allowHardware(false)
					.build(),
			)
			assertTrue("A 503 response must surface as an image error", firstResult is ErrorResult)
		} finally {
			failedLoader.shutdown()
		}
		assertEquals(1, networkRequests.get())
		assertNull(
			"A failed HTTP response must not poison the persistent page cache",
			createIsolatedPageCache().get(pageUrl),
		)

		val retryLoader = createImageLoader(fakeHttpClient, createIsolatedPageCache())
		try {
			val retryResult = retryLoader.execute(
				ImageRequest.Builder(context)
					.data(page)
					.allowHardware(false)
					.build(),
			)
			assertTrue("A subsequent successful response should decode", retryResult is SuccessResult)
			val success = retryResult as SuccessResult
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
			retryLoader.shutdown()
		}
		assertEquals("The retry should make exactly one additional HTTP request", 2, networkRequests.get())

		val restoredCache = createIsolatedPageCache()
		assertNotNull("The successful retry should now be persisted", restoredCache.get(pageUrl))
		val offlineLoader = createImageLoader(fakeHttpClient, restoredCache)
		try {
			val offlineResult = offlineLoader.execute(
				ImageRequest.Builder(context)
					.data(page)
					.allowHardware(false)
					.build(),
			)
			assertTrue("The successful retry should be reusable after cache reopen", offlineResult is SuccessResult)
			assertEquals(DataSource.DISK, (offlineResult as SuccessResult).dataSource)
		} finally {
			offlineLoader.shutdown()
		}
		assertEquals("The reopened cache must avoid a third HTTP request", 2, networkRequests.get())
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


	@Test
	fun mangaPageFetcherDecodesAndCachesCommonRasterFormats() = runTest {
		val formats = listOf(
			Bitmap.CompressFormat.PNG to "image/png",
			Bitmap.CompressFormat.JPEG to "image/jpeg",
			Bitmap.CompressFormat.WEBP_LOSSY to "image/webp",
		)
		formats.forEachIndexed { index, (format, contentType) ->
			val expectedBitmap = Bitmap.createBitmap(7, 5, Bitmap.Config.ARGB_8888).apply {
				eraseColor(android.graphics.Color.rgb(45 + index * 20, 130, 210))
			}
			val encoded = ByteArrayOutputStream()
			assertTrue("$contentType fixture should encode", expectedBitmap.compress(format, 100, encoded))
			val imageBytes = encoded.toByteArray()
			assertTrue("$contentType fixture should not be empty", imageBytes.isNotEmpty())

			val pageUrl = "https://network-cache.example/manga/format-$index-${UUID.randomUUID()}"
			val networkRequests = AtomicInteger(0)
			val fakeHttpClient = OkHttpClient.Builder()
				.addInterceptor { chain ->
					networkRequests.incrementAndGet()
					Response.Builder()
						.request(chain.request())
						.protocol(Protocol.HTTP_1_1)
						.code(200)
						.message("Synthetic $contentType response")
						.body(imageBytes.toResponseBody(contentType.toMediaType()))
						.build()
				}
				.build()
			val page = MangaPage(
				id = 7_710_000L + index,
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
				assertTrue("$contentType should decode through the production fetcher", result is SuccessResult)
				val success = result as SuccessResult
				assertEquals(DataSource.NETWORK, success.dataSource)
				val decoded = success.image.toBitmap(
					success.image.width,
					success.image.height,
					Bitmap.Config.ARGB_8888,
				)
				assertEquals("$contentType width", expectedBitmap.width, decoded.width)
				assertEquals("$contentType height", expectedBitmap.height, decoded.height)
			} finally {
				networkLoader.shutdown()
				expectedBitmap.recycle()
			}
			assertNotNull("$contentType should be persisted after successful decode", networkCache[pageUrl])

			val reopenedCache = createIsolatedPageCache()
			val offlineLoader = createImageLoader(fakeHttpClient, reopenedCache)
			try {
				val offlineResult = offlineLoader.execute(
					ImageRequest.Builder(context)
						.data(page)
						.allowHardware(false)
						.build(),
				)
				assertTrue("$contentType should decode after cache reopen", offlineResult is SuccessResult)
				val success = offlineResult as SuccessResult
				assertEquals("$contentType should use disk cache", DataSource.DISK, success.dataSource)
				assertEquals(7, success.image.width)
				assertEquals(5, success.image.height)
			} finally {
				offlineLoader.shutdown()
			}
			assertEquals("$contentType offline read must not hit network", 1, networkRequests.get())
		}
	}

	@Test
	fun mangaPageFetcherDoesNotPersistStructuredErrorPayloads() = runTest {
		val payloads = listOf(
			"text/html" to "<html><body>temporary challenge</body></html>",
			"application/json" to """{"error":"temporary challenge"}""",
			"application/problem+json" to """{"title":"temporary challenge"}""",
			"application/xml" to "<error>temporary challenge</error>",
		)
		payloads.forEachIndexed { index, (contentType, payload) ->
			val pageUrl = "https://network-cache.example/manga/error-$index-${UUID.randomUUID()}"
			val networkRequests = AtomicInteger(0)
			val fakeHttpClient = OkHttpClient.Builder()
				.addInterceptor { chain ->
					networkRequests.incrementAndGet()
					Response.Builder()
						.request(chain.request())
						.protocol(Protocol.HTTP_1_1)
						.code(200)
						.message("Synthetic structured error response")
						.body(payload.toResponseBody(contentType.toMediaType()))
						.build()
				}
				.build()
			val page = MangaPage(
				id = 7_720_000L + index,
				url = pageUrl,
				preview = null,
				source = LocalMangaSource,
			)
			val pageCache = createIsolatedPageCache()

			repeat(2) {
				val loader = createImageLoader(fakeHttpClient, pageCache)
				try {
					val result = loader.execute(
						ImageRequest.Builder(context)
							.data(page)
							.allowHardware(false)
							.build(),
					)
					assertTrue("$contentType must fail image decoding", result is ErrorResult)
				} finally {
					loader.shutdown()
				}
			}
			assertEquals("$contentType must be requested again after a failed decode", 2, networkRequests.get())
			assertNull("$contentType must never be persisted as a manga page", pageCache[pageUrl])
		}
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
