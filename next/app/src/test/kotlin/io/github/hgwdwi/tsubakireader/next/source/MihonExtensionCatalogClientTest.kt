package io.github.hgwdwi.tsubakireader.next.source

import java.io.ByteArrayOutputStream
import java.util.zip.GZIPOutputStream
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToByteArray
import kotlinx.serialization.protobuf.ProtoBuf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MihonExtensionCatalogClientTest {

    @Test
    fun followsRepoJsonIndexV2AndReadsOfficialProtobufSchema() = runBlocking {
        val proto = ProtoBuf.encodeToByteArray(
            NetworkExtensionStore(
                name = "Keiyoushi",
                badgeLabel = "KEI",
                signingKey = "feed1234",
                contact = NetworkExtensionStore.Contact(
                    website = "https://keiyoushi.github.io",
                    discord = "https://discord.gg/example"
                ),
                iconUrl = "https://cdn.example.test/store.png",
                extensionList = NetworkExtensionStore.ExtensionList(
                    listOf(
                        NetworkExtensionStore.Extension(
                            name = "WeebDex",
                            packageName = "eu.kanade.tachiyomi.extension.all.weebdex",
                            resources = NetworkExtensionStore.Resources(
                                apkUrl = "https://cdn.example.test/weebdex.apk",
                                iconUrl = "https://cdn.example.test/weebdex.png"
                            ),
                            extensionLib = "1.6",
                            versionCode = 106001,
                            versionName = "1.6.1",
                            contentWarning = NetworkExtensionStore.ContentWarning.SAFE,
                            sources = listOf(
                                NetworkExtensionStore.Source(
                                    id = 1001,
                                    name = "WeebDex",
                                    language = "en",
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
                    """{"index_v2":"https://repo.example.test/extensions/index.pb","meta":{"name":"Keiyoushi","signingKeyFingerprint":"feed1234"}}""".encodeToByteArray(),
                "https://repo.example.test/extensions/index.pb" to gzip(proto)
            )
        )

        val result = MihonExtensionCatalogClient(transport).load(
            "https://repo.example.test/extensions"
        )

        assertEquals("Keiyoushi", result.storeName)
        assertEquals("feed1234", result.signingFingerprint)
        assertEquals(1, result.entries.size)
        assertEquals("eu.kanade.tachiyomi.extension.all.weebdex", result.entries.single().packageName)
        assertEquals(106001L, result.entries.single().versionCode)
        assertEquals("1.6", result.entries.single().extensionLib)
        assertEquals(
            "https://cdn.example.test/weebdex.apk",
            result.entries.single().apkUrl
        )
        assertEquals("https://cdn.example.test/weebdex.png", result.entries.single().iconUrl)
        assertEquals(listOf("WeebDex"), result.entries.single().sourceNames)
        assertEquals("en", result.entries.single().language)
        assertEquals(
            listOf(
                "https://repo.example.test/extensions/repo.json",
                "https://repo.example.test/extensions/index.pb"
            ),
            transport.requestedUrls
        )
    }

    @Test
    fun readsOfficialStyleJsonIndexWithStringInt64Fields() = runBlocking {
        val index = """
            {
              "name": "Community Store",
              "badgeLabel": "CS",
              "signingKey": "abc987",
              "contact": {"website":"https://community.example.test","discord":null},
              "iconUrl": "https://cdn.example.test/store.png",
              "extensionList": {
                "extensions": [
                  {
                    "name": "Manga Example",
                    "packageName": "eu.kanade.tachiyomi.extension.zh.example",
                    "resources": {
                      "apkUrl": "https://cdn.example.test/example.apk",
                      "iconUrl": "https://cdn.example.test/example.png",
                      "jarUrl": "https://cdn.example.test/example.jar"
                    },
                    "extensionLib": "1.6",
                    "versionCode": "106001",
                    "versionName": "1.6.1",
                    "contentWarning": "CONTENT_WARNING_MIXED",
                    "sources": [
                      {"id":"9124545289113350724","name":"Example","language":"zh","homeUrl":"https://example.test"}
                    ]
                  }
                ]
              }
            }
        """.trimIndent().encodeToByteArray()
        val transport = FakeTransport(
            mapOf("https://repo.example.test/index.json" to index)
        )

        val result = MihonExtensionCatalogClient(transport).load(
            "https://repo.example.test/index.json"
        )

        assertEquals("Community Store", result.storeName)
        assertEquals("abc987", result.signingFingerprint)
        assertEquals(1, result.entries.size)
        assertEquals(106001L, result.entries.single().versionCode)
        assertEquals("1.6", result.entries.single().extensionLib)
        assertEquals("zh", result.entries.single().language)
        assertEquals(2, result.entries.single().contentWarning)
        assertEquals("https://cdn.example.test/example.apk", result.entries.single().apkUrl)
    }

    @Test
    fun readsGzippedLegacyMihonIndexAndResolvesAssets() = runBlocking {
        val legacy = """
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
                "https://repo.example.test/index.min.json" to gzip(legacy)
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
    fun readsJsonExtensionListFromSeparateFile() = runBlocking {
        val index = """
            {
              "name": "Community Store",
              "badgeLabel": "CS",
              "signingKey": "abc987",
              "contact": {"website":"https://community.example.test"},
              "extensionListUrl": "extension-list.json"
            }
        """.trimIndent().encodeToByteArray()
        val list = """
            {
              "extensions": [
                {
                  "name": "Novel Plugin",
                  "packageName": "eu.kanade.tachiyomi.novelextension.ja.sample",
                  "resources": {"apkUrl":"https://cdn.example.test/plugin.apk"},
                  "extensionLib": "1.6",
                  "versionCode": "7",
                  "versionName": "0.7.0",
                  "contentWarning": "CONTENT_WARNING_SAFE",
                  "sources": [{"id":"1","name":"Sample Novel","language":"ja"}]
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
        assertEquals("https://cdn.example.test/plugin.apk", result.entries.single().apkUrl)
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
                    """{"meta":{"name":"Modern Repo"},"index_v2":"https://repo.example.test/index.pb"}""".encodeToByteArray(),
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
