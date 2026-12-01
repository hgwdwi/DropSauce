package org.koitharu.kotatsu.settings.sources.catalog

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koitharu.kotatsu.core.model.ContentWarning
import org.koitharu.kotatsu.mihon.model.MihonExtensionInfo
import org.koitharu.kotatsu.mihon.model.MihonLoadResult

class ExternalExtensionRepoRepositoryTest {

	@Test
	fun `validation reads original store metadata and catalog`() {
		val client = clientReturning { path ->
			when {
				path.endsWith("/repo.json") ->
					"""{"meta":{"name":"Original Store","shortName":"OS","signingKeyFingerprint":"abc123"}}"""
				else ->
					"""[{"name":"MangaFire","pkg":"example.mangafire","apk":"mangafire.apk","code":10,"version":"1.4.10"}]"""
			}
		}

		val result = kotlinx.coroutines.runBlocking {
			ExternalExtensionRepoRepository(client).validateStore("https://example.com/extensions")
		}

		assertEquals("Original Store", result.store.name)
		assertEquals("OS", result.store.shortName)
		assertEquals("abc123", result.store.fingerprint)
		assertEquals("example.mangafire", result.catalog.single().packageName)
	}

	@Test
	fun `validation gives metadata free legacy store a neutral url label`() {
		val client = clientReturning { path ->
			if (path.endsWith("/repo.json")) null else "[]"
		}

		val result = kotlinx.coroutines.runBlocking {
			ExternalExtensionRepoRepository(client).validateStore("https://example.com/community/extensions/")
		}

		// Host only: extensionStoreUrlLabel dropped the path, which printed most of the url back.
		assertEquals("example.com", result.store.name)
		assertEquals(null, result.store.fingerprint)
		assertTrue(result.catalog.isEmpty())
	}

	@Test
	fun `validation reads metadata from a new format index`() {
		val client = clientReturning {
			"""
				{
				  "name":"Community Store",
				  "badgeLabel":"CS",
				  "signingKey":"feed1234",
				  "extensionList":{"extensions":[]}
				}
			""".trimIndent()
		}

		val result = kotlinx.coroutines.runBlocking {
			ExternalExtensionRepoRepository(client).validateStore("https://example.com/index.min.json")
		}

		assertEquals("Community Store", result.store.name)
		assertEquals("CS", result.store.shortName)
		assertEquals("feed1234", result.store.fingerprint)
	}

	@Test
	fun `resolveApkUrl places apk in apk subdirectory relative to repo base`() {
		val repository = ExternalExtensionRepoRepository(OkHttpClient())
		val resolved = repository.resolveApkUrl(
			repoUrl = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json",
			apkName = "tachiyomi-all.ahottie-v1.4.2.apk",
		)
		assertEquals(
			"https://raw.githubusercontent.com/keiyoushi/extensions/repo/apk/tachiyomi-all.ahottie-v1.4.2.apk",
			resolved,
		)
	}

	@Test
	fun `resolveApkUrl works with index pb url`() {
		val repository = ExternalExtensionRepoRepository(OkHttpClient())
		val resolved = repository.resolveApkUrl(
			repoUrl = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb",
			apkName = "tachiyomi-all.ahottie-v1.4.2.apk",
		)
		assertEquals(
			"https://raw.githubusercontent.com/keiyoushi/extensions/repo/apk/tachiyomi-all.ahottie-v1.4.2.apk",
			resolved,
		)
	}

	@Test
	fun `resolveApkUrl works with base url without index json`() {
		val repository = ExternalExtensionRepoRepository(OkHttpClient())
		val resolved = repository.resolveApkUrl(
			repoUrl = "https://raw.githubusercontent.com/keiyoushi/extensions/repo",
			apkName = "tachiyomi-all.ahottie-v1.4.2.apk",
		)
		assertEquals(
			"https://raw.githubusercontent.com/keiyoushi/extensions/repo/apk/tachiyomi-all.ahottie-v1.4.2.apk",
			resolved,
		)
	}

	@Test
	fun `resolveApkUrl keeps absolute apk urls unchanged`() {
		val repository = ExternalExtensionRepoRepository(OkHttpClient())
		val resolved = repository.resolveApkUrl(
			repoUrl = "https://example.com/index.min.json",
			apkName = "https://cdn.example.com/ext.apk",
		)
		assertEquals("https://cdn.example.com/ext.apk", resolved)
	}

	@Test
	fun `resolveIconUrl constructs icon url from package name`() {
		val repository = ExternalExtensionRepoRepository(OkHttpClient())
		val resolved = repository.resolveIconUrl(
			repoUrl = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json",
			packageName = "eu.kanade.tachiyomi.extension.all.weebdex",
		)
		assertEquals(
			"https://raw.githubusercontent.com/keiyoushi/extensions/repo/icon/eu.kanade.tachiyomi.extension.all.weebdex.png",
			resolved,
		)
	}

	@Test
	fun `newer extension version code is an update`() {
		assertTrue(repoEntry(versionCode = 11, versionName = "1.4.1").isNewerThan(installed()))
		assertFalse(repoEntry(versionCode = 10, versionName = "1.4.1").isNewerThan(installed()))
	}

	@Test
	fun `newer source api version is an update even with same extension version code`() {
		assertTrue(repoEntry(versionCode = 10, versionName = "1.5.0").isNewerThan(installed()))
	}

	@Test
	fun `loaded extension update detection uses the same version rules`() {
		val loaded = MihonLoadResult.Success(
			pkgName = "example.extension",
			appName = "Example",
			versionCode = 10,
			versionName = "1.4.1",
			libVersion = 1.4,
			lang = "en",
			contentWarning = ContentWarning.SAFE,
			sources = emptyList(),
		)
		assertTrue(repoEntry(versionCode = 10, versionName = "1.5.0").isNewerThan(loaded))
		assertFalse(repoEntry(versionCode = 10, versionName = "1.4.1").isNewerThan(loaded))
	}

	private fun repoEntry(versionCode: Long, versionName: String) = ExternalExtensionRepoEntry(
		name = "Example",
		packageName = "example.extension",
		apkName = "example.apk",
		versionCode = versionCode,
		versionName = versionName,
	)

	private fun installed() = MihonExtensionInfo(
		pkgName = "example.extension",
		appName = "Example",
		versionCode = 10,
		versionName = "1.4.1",
		libVersion = 1.4,
		lang = "en",
		contentWarning = ContentWarning.SAFE,
		sourceClassName = "ExampleSource",
		apkPath = "/example.apk",
	)

	@Test
	fun `validation discovers index_v2 from repo_json and follows protobuf index`() {
		val sampleProtoBytes = ProtoBuf.encodeToByteArray(
			NetworkExtensionStore(
				name = "Keiyoushi Test",
				signingKey = "feed1234",
				extensionList = NetworkExtensionStore.ExtensionList(
					listOf(
						NetworkExtensionStore.Extension(
							name = "Toonily",
							packageName = "eu.kanade.tachiyomi.extension.en.toonily",
							versionCode = 1,
							versionName = "1.4.0",
						),
					),
				),
			),
		)

		val client = clientReturningBytes { path ->
			when {
				path.endsWith("/repo.json") ->
					"""{"meta":{"name":"Keiyoushi Test","signingKeyFingerprint":"feed1234"},"index_v2":"https://example.com/repo/index.pb"}""".toByteArray()
				path.endsWith("/index.pb") ->
					sampleProtoBytes
				else -> null
			}
		}

		val result = kotlinx.coroutines.runBlocking {
			ExternalExtensionRepoRepository(client).validateStore("https://example.com/repo")
		}

		assertEquals("Keiyoushi Test", result.store.name)
		assertEquals("feed1234", result.store.fingerprint)
		assertEquals("https://example.com/repo/index.pb", result.store.indexUrl)
		assertEquals(1, result.catalog.size)
		assertEquals("eu.kanade.tachiyomi.extension.en.toonily", result.catalog.single().packageName)
	}

	@Test
	fun `validation discovers index_v2 from repo_json when given index_min_json url`() {
		val sampleProtoBytes = ProtoBuf.encodeToByteArray(
			NetworkExtensionStore(
				name = "Keiyoushi Test",
				signingKey = "feed1234",
				extensionList = NetworkExtensionStore.ExtensionList(
					listOf(
						NetworkExtensionStore.Extension(
							name = "Toonily",
							packageName = "eu.kanade.tachiyomi.extension.en.toonily",
							versionCode = 1,
							versionName = "1.4.0",
						),
					),
				),
			),
		)

		val client = clientReturningBytes { path ->
			when {
				path.endsWith("/repo.json") ->
					"""{"meta":{"name":"Keiyoushi Test","signingKeyFingerprint":"feed1234"},"index_v2":"https://example.com/repo/index.pb"}""".toByteArray()
				path.endsWith("/index.pb") ->
					sampleProtoBytes
				else ->
					"""[{"name":"Outdated App","pkg":"tachiyomi-all.outdated","apk":"outdated.apk","code":1,"version":"0.1.0"}]""".toByteArray()
			}
		}

		val result = kotlinx.coroutines.runBlocking {
			ExternalExtensionRepoRepository(client).validateStore("https://example.com/repo/index.min.json")
		}

		assertEquals("https://example.com/repo/index.pb", result.store.indexUrl)
		assertEquals("eu.kanade.tachiyomi.extension.en.toonily", result.catalog.single().packageName)
	}

	@Test
	fun `validation decompresses gzipped protobuf response`() {
		val rawProto = ProtoBuf.encodeToByteArray(
			NetworkExtensionStore(
				name = "Gzip Store",
				signingKey = "gz123",
				extensionList = NetworkExtensionStore.ExtensionList(
					listOf(
						NetworkExtensionStore.Extension(
							name = "Toonily",
							packageName = "eu.kanade.tachiyomi.extension.en.toonily",
							versionCode = 1,
							versionName = "1.4.0",
						),
					),
				),
			),
		)
		val gzippedBytes = ByteArrayOutputStream().also { byteStream ->
			GZIPOutputStream(byteStream).use { it.write(rawProto) }
		}.toByteArray()

		val client = clientReturningBytes { path ->
			if (path.endsWith("/index.pb")) gzippedBytes else null
		}

		val result = kotlinx.coroutines.runBlocking {
			ExternalExtensionRepoRepository(client).validateStore("https://example.com/repo/index.pb")
		}

		assertEquals("Gzip Store", result.store.name)
		assertEquals("eu.kanade.tachiyomi.extension.en.toonily", result.catalog.single().packageName)
	}

	@Test
	fun `migration refuses insecure or credential bearing pointers`() {
		listOf("http://example.com/index.pb", "https://user:password@example.com/index.pb").forEach { pointer ->
			val client = clientReturning { path ->
				if (path.endsWith("/repo.json")) """{"meta":{"name":"Fixture"},"index_v2":"$pointer"}"""
				else error("Unexpected request after rejecting pointer")
			}
			val result = runCatching {
				kotlinx.coroutines.runBlocking {
					ExternalExtensionRepoRepository(client).validateStore("https://example.com/index.min.json")
				}
			}
			assertTrue(result.exceptionOrNull() is IllegalArgumentException)
		}
	}

	@Test
	fun `separate extension list refuses insecure pointer`() {
		val client = clientReturning { path ->
			if (path.endsWith("/index.pb")) """{"name":"Fixture","extensionListUrl":"http://example.com/list.pb"}"""
			else error("Unexpected request after rejecting pointer")
		}
		val result = runCatching {
			kotlinx.coroutines.runBlocking {
				ExternalExtensionRepoRepository(client).getExtensions("https://example.com/index.pb")
			}
		}
		assertTrue(result.exceptionOrNull() is IllegalArgumentException)
	}

	@Test
	fun `index byte limits apply before and after decompression`() {
		assertEquals(128, ExtensionIndexBytes.read(ByteArray(128).inputStream(), 128).size)
		assertTrue(runCatching { ExtensionIndexBytes.read(ByteArray(129).inputStream(), 128) }.isFailure)
		val compressed = ByteArrayOutputStream().also { out ->
			GZIPOutputStream(out).use { it.write(ByteArray(4096)) }
		}.toByteArray()
		assertTrue(compressed.size < 128)
		assertTrue(runCatching { ExtensionIndexBytes.read(compressed.inputStream(), 128) }.isFailure)
		assertEquals(4096, ExtensionIndexBytes.read(compressed.inputStream(), 4096).size)
	}

	@Test
	fun `known Keiyoushi legacy URL loads the new index directly`() {
		val requested = mutableListOf<String>()
		val client = clientReturning { path ->
			requested += path
			when {
				path.endsWith("/index.pb") ->
					"""{"name":"Keiyoushi","signingKey":"fixture","extensionList":{"extensions":[{"name":"Test Manga","packageName":"example.manga","resources":{"apkUrl":"https://example.com/test.apk"},"sources":[{"id":123,"name":"Test","language":"zh"}]}]}}"""
				else -> null
			}
		}
		val result = kotlinx.coroutines.runBlocking {
			ExternalExtensionRepoRepository(client).validateStore(
				"https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json",
			)
		}
		assertEquals(KEIYOUSHI_INDEX_URL, result.store.indexUrl)
		assertEquals("example.manga", result.catalog.single().packageName)
		assertFalse(requested.any { it.endsWith("/index.min.json") })
	}

	@Test
	fun `known Keiyoushi aliases are duplicate stores but unrelated hosts are unchanged`() {
		val legacy = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.min.json"
		val state = ExtensionStoreRegistryState(
			stores = listOf(ExtensionStoreRecord("old", legacy, "Keiyoushi")),
		)
		assertTrue(state.containsStoreUrl(KEIYOUSHI_INDEX_URL))
		assertTrue(state.add(ExtensionStoreRecord("new", KEIYOUSHI_INDEX_URL, "Keiyoushi")).isFailure)
		val unrelated = "https://example.com/keiyoushi/extensions/repo/index.min.json"
		assertEquals(unrelated, canonicalKnownSourceIndex(unrelated))
	}

	@Test
	fun `LNReader preset catalog is recognized as novel JS extensions`() {
		val client = clientReturning { path ->
			if (path.endsWith("/plugins.min.json"))
				"""[{"id":"example","name":"Example Novel","site":"https://example.com/","lang":"en","version":"2.4.1","url":"https://example.com/plugin.js"}]"""
			else null
		}
		val result = kotlinx.coroutines.runBlocking {
			ExternalExtensionRepoRepository(client).validateStore(LNREADER_INDEX_URL)
		}
		assertEquals(ExtensionStoreKind.NOVEL, result.catalog.extensionStoreKind())
		assertTrue(result.catalog.single().isLnPlugin)
	}

	@Test
	fun `NovelSourcery legacy links resolve to the current index and deduplicate`() {
		val legacy = "https://raw.githubusercontent.com/novelsourcery/extensions/repo/index.min.json"
		assertEquals(NOVELSOURCERY_INDEX_URL, canonicalKnownSourceIndex(legacy))
		val state = ExtensionStoreRegistryState(
			stores = listOf(ExtensionStoreRecord("old", legacy, "NovelSourcery")),
		)
		assertTrue(state.containsStoreUrl(NOVELSOURCERY_INDEX_URL))
		assertTrue(state.add(ExtensionStoreRecord("new", NOVELSOURCERY_INDEX_URL, "NovelSourcery")).isFailure)
	}

	@Test
	fun `NovelSourcery index preserves novel APK classification`() {
		val bytes = ProtoBuf.encodeToByteArray(
			NetworkExtensionStore(
				name = "NovelSourcery",
				signingKey = "fixture",
				extensionList = NetworkExtensionStore.ExtensionList(
					listOf(NetworkExtensionStore.Extension(
						name = "Example Novel",
						packageName = "example.novel",
						resources = NetworkExtensionStore.Resources(apkUrl = "https://example.com/novel.apk"),
						isNovel = true,
						sources = listOf(NetworkExtensionStore.Source(id = 1, name = "Example", language = "ja")),
					)),
				),
			),
		)
		val result = kotlinx.coroutines.runBlocking {
			ExternalExtensionRepoRepository(clientReturningBytes { path ->
				if (path.endsWith("/index.pb")) bytes else null
			}).validateStore(NOVELSOURCERY_INDEX_URL)
		}
		assertEquals(ExtensionStoreKind.NOVEL, result.catalog.extensionStoreKind())
		assertFalse(result.catalog.single().isLnPlugin)
	}

	private fun clientReturning(body: (String) -> String?): OkHttpClient =
		clientReturningBytes { path -> body(path)?.toByteArray() }

	private fun clientReturningBytes(body: (String) -> ByteArray?): OkHttpClient =
		OkHttpClient.Builder()
			.addInterceptor { chain ->
				val request = chain.request()
				val responseBytes = body(request.url.encodedPath)
				Response.Builder()
					.request(request)
					.protocol(Protocol.HTTP_1_1)
					.code(if (responseBytes == null) 404 else 200)
					.message(if (responseBytes == null) "Not Found" else "OK")
					.body(responseBytes?.toResponseBody() ?: "".toResponseBody())
					.build()
			}
			.build()
}
