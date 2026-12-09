package io.github.hgwdwi.tsubakireader.next.source

import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

data class MihonApkArchiveMetadata(
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val extensionLib: Double?,
    val isMihonExtension: Boolean,
    val signingFingerprints: Set<String>
)

data class PreparedMihonExtensionApk(
    val file: File,
    val packageName: String,
    val versionCode: Long,
    val versionName: String,
    val extensionLib: Double,
    val signingFingerprint: String,
    val sha256: String,
    val sizeBytes: Long
)

fun interface MihonExtensionApkInspector {
    fun inspect(apkFile: File): MihonApkArchiveMetadata
}

fun interface ExtensionApkTransport {
    suspend fun download(url: String, destination: File, maxBytes: Long): Long
}

/**
 * Downloads an extension APK to app-private cache and verifies the archive before it can be
 * offered to an installation flow. This class never installs or executes the APK.
 */
class MihonExtensionApkPreparer(
    private val cacheDir: File,
    private val inspector: MihonExtensionApkInspector,
    private val transport: ExtensionApkTransport = OkHttpExtensionApkTransport()
) {
    suspend fun prepare(
        entry: MihonExtensionCatalogEntry,
        repositorySigningFingerprint: String?
    ): PreparedMihonExtensionApk = withContext(Dispatchers.IO) {
        val expectedFingerprint = repositorySigningFingerprint.orEmpty().trim().lowercase()
        require(FINGERPRINT_REGEX.matches(expectedFingerprint)) {
            "仓库没有提供有效的 SHA-256 签名指纹，拒绝准备 APK"
        }
        require(PACKAGE_NAME_REGEX.matches(entry.packageName)) {
            "扩展包名格式无效"
        }
        require(entry.versionCode > 0L) {
            "扩展目录没有有效版本号，拒绝准备 APK"
        }
        require(entry.apkUrl.isNotBlank()) { "扩展 APK 下载地址为空" }
        val apkUri = URI(entry.apkUrl)
        require(
            apkUri.scheme.equals("https", true) &&
                !apkUri.host.isNullOrBlank() &&
                apkUri.userInfo == null
        ) {
            "扩展 APK 必须使用有效的 HTTPS 下载地址"
        }

        val targetDir = File(cacheDir, "mihon-extension-staging")
        require(targetDir.exists() || targetDir.mkdirs()) { "无法创建扩展暂存目录" }
        val fileStem = entry.packageName + "-" + entry.versionCode
        val stagedFile = File(targetDir, fileStem + ".part")
        val verifiedFile = File(targetDir, fileStem + ".apk")
        stagedFile.delete()

        try {
            val downloaded = transport.download(entry.apkUrl, stagedFile, MAX_APK_BYTES)
            require(downloaded in 1L..MAX_APK_BYTES && stagedFile.isFile) {
                "APK 下载结果为空或超过大小限制"
            }
            require(stagedFile.length() == downloaded) {
                "APK 下载长度校验失败"
            }

            val archive = inspector.inspect(stagedFile)
            require(archive.packageName == entry.packageName) {
                "APK 包名不匹配：目录=" + entry.packageName + "，文件=" + archive.packageName
            }
            require(archive.versionCode == entry.versionCode) {
                "APK 版本号不匹配：目录=" + entry.versionCode + "，文件=" + archive.versionCode
            }
            if (entry.versionName.isNotBlank()) {
                require(archive.versionName == entry.versionName) {
                    "APK 版本名称与仓库目录不一致"
                }
            }
            require(archive.isMihonExtension) {
                "下载文件不是有效的 Mihon / Tachiyomi 扩展 APK"
            }
            val libVersion = archive.extensionLib
                ?: throw IllegalArgumentException("APK 缺少扩展 API 版本元数据")
            require(libVersion in MIN_EXTENSION_LIB..MAX_EXTENSION_LIB) {
                "扩展 API " + libVersion + " 不兼容；当前支持 " +
                    MIN_EXTENSION_LIB + " 至 " + MAX_EXTENSION_LIB
            }
            if (entry.extensionLib.isNotBlank()) {
                val catalogLib = entry.extensionLib.toDoubleOrNull()
                    ?: throw IllegalArgumentException("仓库扩展 API 版本字段无效")
                require(kotlin.math.abs(catalogLib - libVersion) < 0.0001) {
                    "APK 扩展 API 与仓库目录不一致"
                }
            }
            val matchedFingerprint = archive.signingFingerprints.firstOrNull {
                it.equals(expectedFingerprint, ignoreCase = true)
            } ?: throw IllegalArgumentException("APK 签名指纹与仓库公钥指纹不匹配")

            val apkSha256 = sha256(stagedFile)
            if (verifiedFile.exists()) {
                require(verifiedFile.delete()) { "无法替换旧的暂存 APK" }
            }
            if (!stagedFile.renameTo(verifiedFile)) {
                stagedFile.copyTo(verifiedFile, overwrite = true)
                require(stagedFile.delete()) { "APK 暂存文件清理失败" }
            }

            PreparedMihonExtensionApk(
                file = verifiedFile,
                packageName = archive.packageName,
                versionCode = archive.versionCode,
                versionName = archive.versionName,
                extensionLib = libVersion,
                signingFingerprint = matchedFingerprint,
                sha256 = apkSha256,
                sizeBytes = downloaded
            )
        } catch (error: Throwable) {
            stagedFile.delete()
            throw error
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    private companion object {
        const val MAX_APK_BYTES = 128L * 1024L * 1024L
        const val MIN_EXTENSION_LIB = 1.4
        const val MAX_EXTENSION_LIB = 1.6
        val FINGERPRINT_REGEX = Regex("^[0-9a-f]{64}$")
        val PACKAGE_NAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")
    }
}

/** Android PackageManager-backed inspection of APK manifest metadata and signing certificates. */
class AndroidPackageManagerMihonApkInspector(
    private val packageManager: PackageManager
) : MihonExtensionApkInspector {
    @Suppress("DEPRECATION")
    override fun inspect(apkFile: File): MihonApkArchiveMetadata {
        val flags = PackageManager.GET_META_DATA or PackageManager.GET_CONFIGURATIONS or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageManager.GET_SIGNING_CERTIFICATES
            } else {
                PackageManager.GET_SIGNATURES
            }
        val packageInfo = packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: throw IllegalArgumentException("下载文件无法解析为 Android APK")
        val appInfo = packageInfo.applicationInfo
            ?: throw IllegalArgumentException("APK 缺少 ApplicationInfo")
        val metadata = appInfo.metaData
        val hasExtensionFeature = packageInfo.reqFeatures?.any {
            it.name == EXTENSION_FEATURE || it.name == NOVEL_EXTENSION_FEATURE
        } == true
        val hasSourceMetadata = SOURCE_METADATA_KEYS.any { key ->
            !metadata?.getString(key).isNullOrBlank()
        }
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = packageInfo.signingInfo
            if (signingInfo == null) {
                emptyList()
            } else if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners.orEmpty().toList()
            } else {
                signingInfo.signingCertificateHistory.orEmpty().toList()
            }
        } else {
            packageInfo.signatures.orEmpty().toList()
        }

        return MihonApkArchiveMetadata(
            packageName = packageInfo.packageName.orEmpty(),
            versionCode = PackageInfoCompat.getLongVersionCode(packageInfo),
            versionName = packageInfo.versionName.orEmpty(),
            extensionLib = parseExtensionLib(
                metadata?.get(EXTENSION_LIB_METADATA),
                packageInfo.versionName.orEmpty()
            ),
            isMihonExtension = hasExtensionFeature || hasSourceMetadata,
            signingFingerprints = signatures.mapTo(LinkedHashSet(), ::signatureSha256)
        )
    }

    private fun signatureSha256(signature: Signature): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray())
        return bytes.joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    private fun parseExtensionLib(value: Any?, versionName: String): Double? {
        val fromMetadata = when (value) {
            is Double -> value
            is Float -> value.toString().toDoubleOrNull()
            is Int -> value.toDouble()
            is Long -> value.toDouble()
            is String -> value.toDoubleOrNull()
            else -> null
        }?.takeUnless { it == 0.0 }
        return fromMetadata
            ?: versionName.substringBeforeLast('.').toDoubleOrNull()
            ?: versionName.split('.').take(2).joinToString(".").toDoubleOrNull()
    }

    private companion object {
        const val EXTENSION_FEATURE = "tachiyomi.extension"
        const val NOVEL_EXTENSION_FEATURE = "tachiyomi.novelextension"
        const val EXTENSION_LIB_METADATA = "tachiyomix.extensionLib"
        val SOURCE_METADATA_KEYS = listOf(
            "tachiyomi.extension.class",
            "tachiyomi.extension.factory",
            "tachiyomi.novelextension.class",
            "tachiyomi.novelextension.factory"
        )
    }
}

/**
 * HTTPS-only downloader. Redirects are resolved manually so an HTTPS repository cannot redirect
 * the APK request to a cleartext HTTP endpoint.
 */
class OkHttpExtensionApkTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) : ExtensionApkTransport {
    override suspend fun download(url: String, destination: File, maxBytes: Long): Long =
        withContext(Dispatchers.IO) {
            var currentUrl = url
            repeat(MAX_REDIRECTS + 1) { hop ->
                val request = Request.Builder()
                    .url(currentUrl)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "application/vnd.android.package-archive, application/octet-stream")
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.code in 300..399) {
                        require(hop < MAX_REDIRECTS) { "APK 下载重定向次数超过限制" }
                        val location = response.header("Location")
                            ?: throw IllegalStateException("APK 下载重定向缺少 Location")
                        val target = response.request.url.resolve(location)
                            ?: throw IllegalArgumentException("APK 下载重定向地址无效")
                        require(target.isHttps) { "APK 下载重定向禁止降级到 HTTP" }
                        currentUrl = target.toString()
                    } else {
                        if (!response.isSuccessful) {
                            throw IllegalStateException("APK 下载 HTTP " + response.code)
                        }
                        val body = response.body
                        require(body.contentLength() <= maxBytes) { "APK 超过 128 MiB 大小限制" }
                        destination.parentFile?.let { parent ->
                            require(parent.exists() || parent.mkdirs()) { "无法创建 APK 下载目录" }
                        }
                        var total = 0L
                        FileOutputStream(destination).use { output ->
                            body.byteStream().use { input ->
                                val buffer = ByteArray(32 * 1024)
                                while (true) {
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    total += count
                                    require(total <= maxBytes) { "APK 超过 128 MiB 大小限制" }
                                    output.write(buffer, 0, count)
                                }
                            }
                            output.fd.sync()
                        }
                        return@withContext total
                    }
                }
            }
            error("APK 下载重定向处理失败")
        }

    private companion object {
        const val MAX_REDIRECTS = 5
        const val USER_AGENT = "TsubakiReaderNext/0.2.2 (Android)"
    }
}
