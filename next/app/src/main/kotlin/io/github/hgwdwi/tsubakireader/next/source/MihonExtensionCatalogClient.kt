package io.github.hgwdwi.tsubakireader.next.source

import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromByteArray
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.protobuf.ProtoBuf
import kotlinx.serialization.protobuf.ProtoNumber
import okhttp3.OkHttpClient
import okhttp3.Request

data class MihonExtensionCatalogEntry(
    val name: String,
    val packageName: String,
    val language: String,
    val versionCode: Long,
    val versionName: String,
    val isNovel: Boolean,
    val contentWarning: Int,
    val sourceNames: List<String>,
    val apkUrl: String,
    val iconUrl: String?
)

data class MihonExtensionCatalogSnapshot(
    val indexUrl: String,
    val storeName: String,
    val signingFingerprint: String?,
    val entries: List<MihonExtensionCatalogEntry>
)

interface ExtensionIndexTransport {
    suspend fun get(url: String): ByteArray
}

class OkHttpExtensionIndexTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .build()
) : ExtensionIndexTransport {
    override suspend fun get(url: String): ByteArray = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("扩展仓库 HTTP " + response.code + "：" + response.request.url.host)
            }
            val body = response.body
            require(body.contentLength() <= MAX_COMPRESSED_BYTES) {
                "扩展仓库索引超过 12 MiB 限制"
            }
            val output = ByteArrayOutputStream()
            body.byteStream().use { input ->
                val buffer = ByteArray(8 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= MAX_COMPRESSED_BYTES) {
                        "扩展仓库索引超过 12 MiB 限制"
                    }
                    output.write(buffer, 0, read)
                }
            }
            output.toByteArray()
        }
    }

    private companion object {
        const val MAX_COMPRESSED_BYTES = 12 * 1024 * 1024L
        const val USER_AGENT = "TsubakiReaderNext/0.2.2 (Android)"
    }
}

/**
 * Reads Mihon-compatible extension indexes for discovery only.
 * It does not install, execute, or trust APKs; runtime loading is a separate acceptance stage.
 */
class MihonExtensionCatalogClient(
    private val transport: ExtensionIndexTransport = OkHttpExtensionIndexTransport()
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        explicitNulls = false
    }

    suspend fun load(indexUrlOrRepoBase: String): MihonExtensionCatalogSnapshot =
        withContext(Dispatchers.IO) {
            val initial = normalizeHttpsUrl(indexUrlOrRepoBase)
            val redirected = if (initial.endsWith("/index.min.json", ignoreCase = true)) {
                val repoJsonUrl = baseUrl(initial) + "/repo.json"
                runCatching {
                    val repoJson = json.decodeFromString<RepoJson>(
                        decompressIfNeeded(transport.get(repoJsonUrl)).decodeToString()
                    )
                    repoJson.indexV2.takeIf(String::isNotBlank)
                }.getOrNull()
            } else null
            val target = redirected ?: initial
            if (target.endsWith("/repo.json", ignoreCase = true)) {
                runCatching { loadInternal(target, depth = 0) }.getOrElse {
                    val base = baseUrl(target)
                    runCatching { loadInternal(base + "/index.pb", depth = 1) }
                        .getOrElse { loadInternal(base + "/index.min.json", depth = 1) }
                }
            } else {
                loadInternal(target, depth = 0)
            }
        }

    private suspend fun loadInternal(url: String, depth: Int): MihonExtensionCatalogSnapshot {
        require(depth <= MAX_INDEX_HOPS) { "扩展仓库索引跳转超过限制" }
        val bytes = decompressIfNeeded(transport.get(url))
        val first = bytes.firstOrNull { !it.toInt().toChar().isWhitespace() }
            ?: throw IllegalArgumentException("扩展仓库索引为空")
        val text = bytes.decodeToString()

        if (first == '['.code.toByte()) {
            val legacy = json.decodeFromString<List<LegacyExtensionEntry>>(text)
            return snapshot(url, null, null, legacy.map { it.toCatalogEntry(url) })
        }

        if (first == '{'.code.toByte()) {
            val root = json.parseToJsonElement(text) as? JsonObject
                ?: throw IllegalArgumentException("扩展仓库 JSON 格式错误")
            val indexV2 = root.string("index_v2")
            if (indexV2.isNotBlank()) {
                return loadInternal(resolveUrl(baseUrl(url), indexV2), depth + 1)
            }
            if (url.endsWith("/repo.json", ignoreCase = true) && root["meta"] != null) {
                return loadInternal(baseUrl(url) + "/index.min.json", depth + 1)
            }
            val store = runCatching {
                json.decodeFromJsonElement<NetworkExtensionStore>(root)
            }.getOrElse {
                throw IllegalArgumentException("无法识别扩展仓库 JSON 格式", it)
            }
            return snapshotFromStore(url, store, depth)
        }

        val store = runCatching {
            ProtoBuf.decodeFromByteArray<NetworkExtensionStore>(bytes)
        }.getOrNull()
        if (store != null && (store.extensionList != null || !store.extensionListUrl.isNullOrBlank())) {
            return snapshotFromStore(url, store, depth)
        }

        val list = runCatching {
            ProtoBuf.decodeFromByteArray<NetworkExtensionStore.ExtensionList>(bytes)
        }.getOrElse {
            throw IllegalArgumentException("无法识别 Mihon index.pb / ExtensionList protobuf 格式", it)
        }
        return snapshot(url, null, null, list.extensions.map { it.toCatalogEntry(url) })
    }

    private suspend fun snapshotFromStore(
        url: String,
        store: NetworkExtensionStore,
        depth: Int
    ): MihonExtensionCatalogSnapshot {
        val extensionList = store.extensionList ?: store.extensionListUrl
            ?.takeIf(String::isNotBlank)
            ?.let { listUrl ->
                val listBytes = decompressIfNeeded(transport.get(resolveUrl(baseUrl(url), listUrl)))
                val first = listBytes.firstOrNull { !it.toInt().toChar().isWhitespace() }
                when (first) {
                    '['.code.toByte() -> {
                        val legacy = json.decodeFromString<List<LegacyExtensionEntry>>(listBytes.decodeToString())
                        return snapshot(url, store.name, store.signingKey, legacy.map { it.toCatalogEntry(url) })
                    }
                    '{'.code.toByte() -> json.decodeFromString<NetworkExtensionStore.ExtensionList>(listBytes.decodeToString())
                    else -> ProtoBuf.decodeFromByteArray<NetworkExtensionStore.ExtensionList>(listBytes)
                }
            } ?: NetworkExtensionStore.ExtensionList()

        return snapshot(
            indexUrl = url,
            storeName = store.name,
            signingFingerprint = store.signingKey.takeIf(String::isNotBlank),
            entries = extensionList.extensions.map { it.toCatalogEntry(url) }
        )
    }

    private fun snapshot(
        indexUrl: String,
        storeName: String?,
        signingFingerprint: String?,
        entries: List<MihonExtensionCatalogEntry>
    ): MihonExtensionCatalogSnapshot {
        val clean = entries
            .filter { it.packageName.isNotBlank() && it.name.isNotBlank() }
            .distinctBy { it.packageName }
            .sortedWith(compareBy<MihonExtensionCatalogEntry>({ it.isNovel }, { it.name.lowercase() }))
        return MihonExtensionCatalogSnapshot(
            indexUrl = indexUrl,
            storeName = storeName?.takeIf(String::isNotBlank) ?: hostLabel(indexUrl),
            signingFingerprint = signingFingerprint?.takeIf(String::isNotBlank),
            entries = clean
        )
    }

    private fun LegacyExtensionEntry.toCatalogEntry(indexUrl: String): MihonExtensionCatalogEntry {
        val base = baseUrl(indexUrl)
        val sourceNames = sources.mapNotNull { source ->
            source.string("name").ifBlank { source.string("sourceName") }.takeIf(String::isNotBlank)
        }.distinct()
        val novel = isNovel || packageName.startsWith(NOVEL_PACKAGE_PREFIX) ||
            apkName.substringBefore('?').endsWith(".js", ignoreCase = true)
        return MihonExtensionCatalogEntry(
            name = name,
            packageName = packageName,
            language = lang,
            versionCode = versionCode,
            versionName = versionName,
            isNovel = novel,
            contentWarning = if (nsfw == 1) 3 else 1,
            sourceNames = sourceNames,
            apkUrl = resolveApkUrl(base, apkName),
            iconUrl = iconUrl.takeIf(String::isNotBlank)?.let { resolveUrl(base, it) }
                ?: resolveUrl(base, "icon/$packageName.png")
        )
    }

    private fun NetworkExtensionStore.Extension.toCatalogEntry(indexUrl: String): MihonExtensionCatalogEntry {
        val base = baseUrl(indexUrl)
        val sourceNames = sources.map { it.name }.filter(String::isNotBlank).distinct()
        val lang = sources.map { it.language }.firstOrNull(String::isNotBlank).orEmpty()
        val apk = resources.apkUrl
        return MihonExtensionCatalogEntry(
            name = name,
            packageName = packageName,
            language = lang,
            versionCode = versionCode,
            versionName = versionName,
            isNovel = isNovel || packageName.startsWith(NOVEL_PACKAGE_PREFIX) ||
                apk.substringBefore('?').endsWith(".js", ignoreCase = true),
            contentWarning = contentWarning.number,
            sourceNames = sourceNames,
            apkUrl = resolveApkUrl(base, apk.ifBlank { packageName + ".apk" }),
            iconUrl = resources.iconUrl.takeIf(String::isNotBlank)?.let { resolveUrl(base, it) }
                ?: resolveUrl(base, "/icon/$packageName.png")
        )
    }

    private fun decompressIfNeeded(input: ByteArray): ByteArray {
        if (input.size < 2 || input[0] != 0x1f.toByte() || input[1] != 0x8b.toByte()) {
            require(input.size <= MAX_DECOMPRESSED_BYTES) { "扩展仓库索引超过 24 MiB 限制" }
            return input
        }
        val output = ByteArrayOutputStream()
        GZIPInputStream(input.inputStream()).use { stream ->
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = stream.read(buffer)
                if (read < 0) break
                total += read
                require(total <= MAX_DECOMPRESSED_BYTES) { "扩展仓库解压后超过 24 MiB 限制" }
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    private fun normalizeHttpsUrl(value: String): String {
        val trimmed = value.trim().trimEnd('/')
        require(trimmed.isNotBlank()) { "扩展仓库 URL 不能为空" }
        val url = if (trimmed.endsWith(".json", true) || trimmed.endsWith(".pb", true)) {
            trimmed
        } else {
            // A repo base URL uses repo.json when available; otherwise fall back to the legacy index.
            "$trimmed/repo.json"
        }
        val uri = URI(url)
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank()) {
            "扩展仓库必须使用 HTTPS"
        }
        return uri.toString()
    }

    private fun baseUrl(indexUrl: String): String {
        val uri = URI(indexUrl)
        val path = uri.path.orEmpty()
        val basePath = when {
            path.endsWith("/repo.json", true) -> path.removeSuffix("/repo.json")
            path.endsWith("/index.pb", true) -> path.removeSuffix("/index.pb")
            path.endsWith("/index.min.json", true) -> path.removeSuffix("/index.min.json")
            path.endsWith("/index.json", true) -> path.removeSuffix("/index.json")
            else -> path.substringBeforeLast('/', "")
        }
        return URI(uri.scheme, uri.userInfo, uri.host, uri.port, basePath, null, null)
            .toString().trimEnd('/')
    }

    private fun resolveUrl(base: String, value: String): String {
        val trimmed = value.trim()
        require(!trimmed.startsWith("http://", true)) {
            "扩展仓库资源链接禁止使用明文 HTTP"
        }
        val uri = if (trimmed.startsWith("https://", true)) {
            URI(trimmed)
        } else {
            URI(base.trimEnd('/') + "/" + trimmed.trimStart('/'))
        }
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank()) {
            "扩展仓库资源链接必须使用 HTTPS"
        }
        return uri.toString()
    }

    private fun resolveApkUrl(base: String, apkName: String): String =
        if (apkName.startsWith("https://", true)) apkName else resolveUrl(base, "/apk/$apkName")

    private fun hostLabel(url: String): String = runCatching {
        URI(url).host.orEmpty()
    }.getOrDefault(url)

    private fun JsonObject.string(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    private companion object {
        const val MAX_INDEX_HOPS = 3
        const val MAX_DECOMPRESSED_BYTES = 24 * 1024 * 1024
        const val NOVEL_PACKAGE_PREFIX = "eu.kanade.tachiyomi.novelextension"
    }
}

@Serializable
private data class LegacyExtensionEntry(
    @SerialName("name") val name: String = "",
    @SerialName("pkg") val packageName: String = "",
    @SerialName("apk") val apkName: String = "",
    @SerialName("lang") val lang: String = "",
    @SerialName("code") val versionCode: Long = 0,
    @SerialName("version") val versionName: String = "",
    @SerialName("nsfw") val nsfw: Int = 0,
    @SerialName("iconUrl") val iconUrl: String = "",
    @SerialName("isNovel") val isNovel: Boolean = false,
    @SerialName("sources") val sources: List<JsonObject> = emptyList()
)

@Serializable
internal data class NetworkExtensionStore(
    @ProtoNumber(1) val name: String = "",
    @ProtoNumber(2) val badgeLabel: String = "",
    @ProtoNumber(3) val signingKey: String = "",
    @ProtoNumber(4) val contact: Contact? = null,
    @ProtoNumber(101) val extensionList: ExtensionList? = null,
    @ProtoNumber(102) val extensionListUrl: String? = null
) {
    @Serializable
    data class Contact(
        @ProtoNumber(1) val website: String = "",
        @ProtoNumber(2) val discord: String? = null
    )

    @Serializable
    data class ExtensionList(@ProtoNumber(1) val extensions: List<Extension> = emptyList())

    @Serializable
    data class Extension(
        @ProtoNumber(1) val name: String = "",
        @ProtoNumber(2) val packageName: String = "",
        @ProtoNumber(3) val resources: Resources = Resources(),
        @ProtoNumber(4) val extensionLib: String = "",
        @ProtoNumber(5) val versionCode: Long = 0,
        @ProtoNumber(6) val versionName: String = "",
        @ProtoNumber(7) val contentWarning: ExtensionContentWarning = ExtensionContentWarning.UNSPECIFIED,
        @ProtoNumber(8) val sources: List<Source> = emptyList(),
        @ProtoNumber(8000) val isNovel: Boolean = false
    )

    @Serializable
    data class Resources(
        @ProtoNumber(1) val apkUrl: String = "",
        @ProtoNumber(2) val iconUrl: String = ""
    )

    @Serializable
    data class Source(
        @ProtoNumber(1) val id: Long = 0,
        @ProtoNumber(2) val name: String = "",
        @ProtoNumber(3) val language: String = "",
        @ProtoNumber(4) val homeUrl: String = "",
        @ProtoNumber(5) val mirrorUrls: List<String> = emptyList(),
        @ProtoNumber(7) val message: String? = null
    )

    @Serializable
    enum class ExtensionContentWarning(val number: Int) {
        @ProtoNumber(0) @SerialName("CONTENT_WARNING_UNSPECIFIED") UNSPECIFIED(0),
        @ProtoNumber(1) @SerialName("CONTENT_WARNING_SAFE") SAFE(1),
        @ProtoNumber(2) @SerialName("CONTENT_WARNING_MIXED") MIXED(2),
        @ProtoNumber(3) @SerialName("CONTENT_WARNING_NSFW") NSFW(3)
    }
}

@Serializable
private data class RepoJson(
    @SerialName("index_v2") val indexV2: String = ""
)
