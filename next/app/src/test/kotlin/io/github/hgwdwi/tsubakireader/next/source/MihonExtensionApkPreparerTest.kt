package io.github.hgwdwi.tsubakireader.next.source

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MihonExtensionApkPreparerTest {

    private val fingerprint = "a".repeat(64)
    private val payload = byteArrayOf(1, 2, 3, 4, 5, 6)

    @Test
    fun downloadsAndVerifiesMatchingSignedExtension() = withTempDir { root ->
        val preparer = preparer(root)
        val result = runBlocking {
            preparer.prepare(entry(), fingerprint)
        }

        assertTrue(result.file.isFile)
        assertEquals("eu.kanade.tachiyomi.extension.en.example", result.packageName)
        assertEquals(106001L, result.versionCode)
        assertEquals("1.6.1", result.versionName)
        assertEquals(1.6, result.extensionLib, 0.0001)
        assertEquals(fingerprint, result.signingFingerprint)
        assertEquals(payload.size.toLong(), result.sizeBytes)
        assertEquals(64, result.sha256.length)
        assertFalse(File(result.file.parentFile, "eu.kanade.tachiyomi.extension.en.example-106001.part").exists())
    }

    @Test
    fun rejectsPackageNameMismatchAndDeletesPartialFile() = withTempDir { root ->
        val preparer = preparer(
            root,
            archive = metadata(packageName = "com.example.unrelated")
        )
        val error = runCatching {
            runBlocking { preparer.prepare(entry(), fingerprint) }
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("包名不匹配"))
        assertFalse(File(root, "mihon-extension-staging/eu.kanade.tachiyomi.extension.en.example-106001.part").exists())
    }

    @Test
    fun rejectsSigningFingerprintMismatch() = withTempDir { root ->
        val preparer = preparer(
            root,
            archive = metadata(signingFingerprints = setOf("b".repeat(64)))
        )
        val error = runCatching {
            runBlocking { preparer.prepare(entry(), fingerprint) }
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("签名指纹"))
    }

    @Test
    fun rejectsUnsupportedExtensionApi() = withTempDir { root ->
        val preparer = preparer(root, archive = metadata(extensionLib = 1.7))
        val error = runCatching {
            runBlocking { preparer.prepare(entry(), fingerprint) }
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("不兼容"))
    }

    @Test
    fun rejectsNonExtensionApk() = withTempDir { root ->
        val preparer = preparer(root, archive = metadata(isMihonExtension = false))
        val error = runCatching {
            runBlocking { preparer.prepare(entry(), fingerprint) }
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("不是有效的 Mihon"))
    }

    @Test
    fun rejectsMissingRepositoryFingerprintBeforeDownloading() = withTempDir { root ->
        val transport = FakeTransport(payload)
        val preparer = MihonExtensionApkPreparer(
            cacheDir = root,
            inspector = MihonExtensionApkInspector { metadata() },
            transport = transport
        )
        val error = runCatching {
            runBlocking { preparer.prepare(entry(), null) }
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertEquals(0, transport.calls)
    }

    @Test
    fun rejectsHttpApkUrlBeforeDownloading() = withTempDir { root ->
        val transport = FakeTransport(payload)
        val preparer = MihonExtensionApkPreparer(
            cacheDir = root,
            inspector = MihonExtensionApkInspector { metadata() },
            transport = transport
        )
        val error = runCatching {
            runBlocking {
                preparer.prepare(entry().copy(apkUrl = "http://cdn.example.test/extension.apk"), fingerprint)
            }
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("HTTPS"))
        assertEquals(0, transport.calls)
    }

    @Test
    fun rejectsCatalogVersionMismatch() = withTempDir { root ->
        val preparer = preparer(root, archive = metadata(versionCode = 106002))
        val error = runCatching {
            runBlocking { preparer.prepare(entry(), fingerprint) }
        }.exceptionOrNull()

        assertTrue(error is IllegalArgumentException)
        assertTrue(error?.message.orEmpty().contains("版本号不匹配"))
    }

    private fun preparer(
        root: File,
        archive: MihonApkArchiveMetadata = metadata()
    ): MihonExtensionApkPreparer = MihonExtensionApkPreparer(
        cacheDir = root,
        inspector = MihonExtensionApkInspector { archive },
        transport = FakeTransport(payload)
    )

    private fun metadata(
        packageName: String = "eu.kanade.tachiyomi.extension.en.example",
        versionCode: Long = 106001,
        versionName: String = "1.6.1",
        extensionLib: Double? = 1.6,
        isMihonExtension: Boolean = true,
        signingFingerprints: Set<String> = setOf(fingerprint)
    ) = MihonApkArchiveMetadata(
        packageName = packageName,
        versionCode = versionCode,
        versionName = versionName,
        extensionLib = extensionLib,
        isMihonExtension = isMihonExtension,
        signingFingerprints = signingFingerprints
    )

    private fun entry() = MihonExtensionCatalogEntry(
        name = "Example",
        packageName = "eu.kanade.tachiyomi.extension.en.example",
        language = "en",
        versionCode = 106001,
        versionName = "1.6.1",
        extensionLib = "1.6",
        isNovel = false,
        contentWarning = 1,
        sourceNames = listOf("Example"),
        apkUrl = "https://cdn.example.test/extension.apk",
        iconUrl = null
    )

    private class FakeTransport(
        private val payload: ByteArray
    ) : ExtensionApkTransport {
        var calls = 0
            private set

        override suspend fun download(url: String, destination: File, maxBytes: Long): Long {
            calls++
            require(url.startsWith("https://"))
            require(payload.size.toLong() <= maxBytes)
            destination.parentFile?.mkdirs()
            destination.writeBytes(payload)
            return payload.size.toLong()
        }
    }

    private inline fun withTempDir(block: (File) -> Unit) {
        val root = Files.createTempDirectory("mihon-apk-test").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }
}
