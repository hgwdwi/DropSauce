package io.github.hgwdwi.tsubakireader.next.source

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToByteArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.serialization.protobuf.ProtoBuf

class MihonExtensionCatalogClientTest {

    @Test
    fun followsRepoJsonIndexV2AndReadsProtobufIndexPb() = runBlocking {
        val proto = ProtoBuf.encodeToByteArray(
            NetworkExtensionStore(
                name = "Keiyoushi",
                signingKey = "feed1234",
                extensionList = NetworkExtensionStore.ExtensionList(
                    listOf(
                        NetworkExtensionStore.Extension(
                            name = "WeebDex",
                            packageName = "eu.kanade.tachiyomi.extension.all.weebdex",
                            resources = NetworkExtensionStore.Resources(
                                apkUrl = "weebdex.apk",
                                iconUrl = "https://cdn.example.test/weebdex.png"
                            ),
                            versionCode = 42,
                            versionName = "1.4.2",
                            contentWarning = NetworkExtensionStore.ExtensionContentWarning.SAFE,
                            sources = listOf(
                                NetworkExtensionStore.Source(
                                    id = 1001,
                                    name = "WeebDex",
                                    language = "all",
                                    homeUrl = "https://weebdex.org"
                                )
                            )
                        )
                    )
                )
            )
        )
        val transport = FakeTransport(
            mapOf(
                "https://repo.example.test/extensions/repo.json" to
                    """{"meta":{"name":"Keiyoushi","signingKeyFingerprint":"feed1234"},"index_v2":"index.pb"}""".encodeToByteArray(),
                "https://repo.example.test/extensions/index.pb" to proto
            )
        )

        val result = MihonExtensionCatalogClient(transport).load(
            "https://repo.example.test/extensions"
        )

        assertEquals("Keiyoushi", result.storeName)
        assertEquals("feed1234", result.signingFingerprint)
        assertEquals(1, result.entries.size)
        assertEquals("eu.kanade.tachiyomi.extension.all.weebdex", result.entries.single().packageName)
        assertEquals(
            "https://repo.example.test/extensions/apk/weebdex.apk",
            result.entries.single().apkUrl
        )
        assertEquals("https://cdn.example.test/weebdex.png", result.entries.single().iconUrl)
        assertEquals(listOf("WeebDex"), result.entries.single().sourceNames)
        assertEquals(listOf(
            "https://repo.example.test/extensions/repo.json",
            "https://repo.example.test/extensions/index.pb"
        ), transport.requestedUrls)
    }

    @Test
    fun readsGzippedLegacyMihonIndexAndResolvesAssets() = runBlocking {
        val json = """
            [
              {
                "name": "Mihon: MangaDex",
                "pkg": "eu.kanade.tachiyomi.extension.en.mangadex",
                "apk": "mangadex.apk",
                "lang": "en",
                "code": 15,
                "version": "1.4.15",
                "nsfw": 0,
                "sources": [{"name":"MangaDex","language":"en"}]
              }
            ]
        """.trimIndent().encodeToByteArray()
        val transport = FakeTransport(
            mapOf(
                "https://repo.example.test/repo.json" to
                    """{"meta":{"name":"Legacy Repo"}}""".encodeToByteArray(),
                "https://repo.example.test/index.min.json" to gzip(json)
            )
        )

        val result = MihonExtensionCatalogClient(transport).load("https://repo.example.test")

        assertEquals("repo.example.test", result.storeName)
        assertEquals(1, result.entries.size)
        assertEquals("Mihon: MangaDex", result.entries.single().name)
        assertEquals("en", result.entries.single().language)
        assertEquals(
            "https://repo.example.test/apk/mangadex.apk",
            result.entries.single().apkUrl
        )
        assertEquals(
            "https://repo.example.test/icon/eu.kanade.tachiyomi.extension.en.mangadex.png",
            result.entries.single().iconUrl
        )
        assertEquals(listOf("MangaDex"), result.entries.single().sourceNames)
    }

    @Test
    fun readsJsonExtensionStoreWithSeparateExtensionList() = runBlocking {
        val index = """
            {
              "name": "Community Store",
              "badgeLabel": "CS",
              "signingKey": "abc987",
              "extensionListUrl": "extension-list.json"
            }
        """.trimIndent().encodeToByteArray()
        val list = """
            {
              "extensions": [
                {
                  "name": "Novel Plugin",
                  "packageName": "community.novelextension.ja.sample",
                  "resources": {
                    "apkUrl": "https://cdn.example.test/plugin.js"
                  },
                  "versionCode": 7,
                  "versionName": "0.7.0",
                  "contentWarning": "CONTENT_WARNING_SAFE",
                  "isNovel": true,
                  "sources": [{"id": 1, "name": "Sample Novel", "language": "ja"}]
                }
              ]
            }
        """.trimIndent().encodeToByteArray()
        val transport = FakeTransport(
            mapOf(
                "https://repo.example.test/store/index.pb" to index,
                "https://repo.example.test/store/extension-list.json" to list
            )
        )

        val result = MihonExtensionCatalogClient(transport).load(
            "https://repo.example.test/store/index.pb"
        )

        assertEquals("Community Store", result.storeName)
        assertEquals("abc987", result.signingFingerprint)
        assertEquals(1, result.entries.size)
        assertTrue(result.entries.single().isNovel)
        assertEquals("ja", result.entries.single().language)
        assertEquals("https://cdn.example.test/plugin.js", result.entries.single().apkUrl)
    }

    @Test
    fun followsIndexV2FromLegacyIndexMinJson() = runBlocking {
        val legacyStub = """[{"name":"Update required"}]""".encodeToByteArray()
        val modern = ProtoBuf.encodeToByteArray(
            NetworkExtensionStore(
                name = "Modern Repo",
                signingKey = "fingerprint",
                extensionList = NetworkExtensionStore.ExtensionList(emptyList())
            )
        )
        val transport = FakeTransport(
            mapOf(
                "https://repo.example.test/repo.json" to
                    """{"meta":{"name":"Modern Repo"},"index_v2":"index.pb"}""".encodeToByteArray(),
                "https://repo.example.test/index.min.json" to legacyStub,
                "https://repo.example.test/index.pb" to modern
            )
        )

        val result = MihonExtensionCatalogClient(transport).load(
            "https://repo.example.test/index.min.json"
        )

        assertEquals("Modern Repo", result.storeName)
        assertEquals("fingerprint", result.signingFingerprint)
        assertEquals(0, result.entries.size)
        assertFalse("https://repo.example.test/index.min.json" in transport.requestedUrls)
    }

    @Test
    fun rejectsNonHttpsRepositoryUrls() {
        val failure = runCatching {
            runBlocking {
                MihonExtensionCatalogClient(FakeTransport(emptyMap()))
                    .load("http://repo.example.test/index.pb")
            }
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertTrue(failure?.message.orEmpty().contains("HTTPS"))
    }

    private fun gzip(bytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { it.write(bytes) }
        return output.toByteArray()
    }

    private class FakeTransport(
        private val responses: Map<String, ByteArray>
    ) : ExtensionIndexTransport {
        val requestedUrls = mutableListOf<String>()

        override suspend fun get(url: String): ByteArray {
            requestedUrls += url
            return responses[url] ?: error("No fixture for $url")
        }
    }
}
