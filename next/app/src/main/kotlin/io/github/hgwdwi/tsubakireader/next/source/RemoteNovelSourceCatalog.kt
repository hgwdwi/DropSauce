package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.data.SourceDao
import java.io.ByteArrayOutputStream
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

data class RemoteNovelSourcePreset(
    val id: String,
    val name: String,
    val site: String,
    val sourceRepository: String,
    val sourcePackUrl: String,
    val sourceNameFilter: String,
    val accessNote: String,
    val compatibilityNote: String
)

object RemoteNovelSourceCatalog {
    // Upstream links only: third-party rule files are not copied into app assets.
    // Imported rules remain disabled; the current engine never evaluates JavaScript.
    val entries = listOf(
        RemoteNovelSourcePreset(
            "wenku8", "轻小说文库（Wenku8）", "wenku8.cc", "jiwangyihao/source-j-legado",
            "https://raw.githubusercontent.com/jiwangyihao/source-j-legado/main/wenku.json",
            "轻小说文库", "上游要求先登录，并提示注意搜索频率。",
            "需要 JavaScript、XPath、Cookie 登录及正文 relay POST；v0.6 只支持静态 POST/JSONPath 子集，仍需专用适配。"
        ),
        RemoteNovelSourcePreset(
            "lk-lightnovel", "轻之国度 LK", "lightnovel.fun", "jiwangyihao/source-j-legado",
            "https://raw.githubusercontent.com/jiwangyihao/source-j-legado/main/lk-lightnovel-us.json",
            "lk轻之国度", "上游说明需要登录，使用站点 API。",
            "需要动态 token/JavaScript、登录会话及 JSON API 请求；静态 POST 模板不能替代动态 token 脚本。"
        ),
        RemoteNovelSourcePreset(
            "esjzone", "ESJ Zone", "esjzone.one", "jiwangyihao/source-j-legado",
            "https://raw.githubusercontent.com/jiwangyihao/source-j-legado/main/esjzone.json",
            "ESJ Zone", "上游说明部分功能需要登录。",
            "部分 CSS 搜索/目录规则可解析，但字段转换、详情或正文包含 JavaScript；整源仍未通过完整阅读验收。"
        ),
        RemoteNovelSourcePreset(
            "bilinovel", "哔哩轻小说", "bilinovel.net", "suwa-ko/legado-sources",
            "https://raw.githubusercontent.com/suwa-ko/legado-sources/main/bilinovel.json",
            "哔哩轻小说", "搜索存在站点 guard 与频率限制。",
            "搜索握手依赖站点 Cookie；当前引擎尚无专用 guard 适配。"
        ),
        RemoteNovelSourcePreset(
            "masiro", "真白萌 Masiro", "masiro.me", "jiwangyihao/source-j-legado",
            "https://raw.githubusercontent.com/jiwangyihao/source-j-legado/main/masiro.json",
            "真白萌", "上游规则包含章节权限判断。",
            "搜索 JSONPath + GET 可由 v0.6 子集解析；详情初始化、目录展开、权限和付费流程依赖 JavaScript，仍需专用适配。"
        )
    )
}

data class RemoteNovelSourceImportReport(
    val name: String,
    val inserted: Int,
    val alreadyPresent: Int,
    val compatibility: String,
    val verificationState: String
)

fun interface RemoteSourcePackTransport {
    suspend fun fetch(url: String): ByteArray
}

/** Bounded HTTPS-only download; redirect targets may not downgrade to HTTP. */
class OkHttpRemoteSourcePackTransport(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) : RemoteSourcePackTransport {
    override suspend fun fetch(url: String): ByteArray = withContext(Dispatchers.IO) {
        var current = validateHttps(url)
        repeat(MAX_REDIRECTS + 1) { hop ->
            val request = Request.Builder().url(current).header("User-Agent", USER_AGENT).get().build()
            client.newCall(request).execute().use { response ->
                if (response.code in 300..399) {
                    require(hop < MAX_REDIRECTS) { "书源仓库重定向次数超过限制" }
                    val location = response.header("Location")
                        ?: throw IllegalArgumentException("书源仓库重定向缺少 Location")
                    val target = response.request.url.resolve(location)
                        ?: throw IllegalArgumentException("书源仓库重定向地址无效")
                    require(target.isHttps) { "书源仓库重定向禁止降级到 HTTP" }
                    current = validateHttps(target.toString())
                } else {
                    require(response.isSuccessful) {
                        "书源仓库 HTTP " + response.code + "：" + response.request.url.host
                    }
                    val body = response.body ?: error("书源仓库响应为空")
                    require(body.contentLength() <= MAX_BYTES) { "书源包超过 8 MiB 限制" }
                    val output = ByteArrayOutputStream()
                    body.byteStream().use { input ->
                        val buffer = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            total += count
                            require(total <= MAX_BYTES) { "书源包超过 8 MiB 限制" }
                            output.write(buffer, 0, count)
                        }
                    }
                    return@withContext output.toByteArray()
                }
            }
        }
        error("书源仓库下载失败")
    }

    private fun validateHttps(value: String): String {
        val uri = URI(value)
        require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
            "社区书源包必须使用有效 HTTPS 地址"
        }
        return uri.toString()
    }

    private companion object {
        const val MAX_REDIRECTS = 4
        const val MAX_BYTES = 8 * 1024 * 1024
        const val USER_AGENT = "TsubakiReaderNext/0.6.0"
    }
}

class RemoteNovelSourceImporter(
    private val transport: RemoteSourcePackTransport = OkHttpRemoteSourcePackTransport()
) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun importPreset(preset: RemoteNovelSourcePreset, dao: SourceDao): RemoteNovelSourceImportReport {
        require(RemoteNovelSourceCatalog.entries.any { it.id == preset.id && it == preset }) {
            "不接受未登记的书源目录项"
        }
        val bytes = transport.fetch(preset.sourcePackUrl)
        require(bytes.isNotEmpty() && bytes.size <= 8 * 1024 * 1024) { "社区书源包为空或超过限制" }
        val root = json.parseToJsonElement(bytes.decodeToString()) as? JsonArray
            ?: throw IllegalArgumentException("社区书源包必须是 JSON 数组")
        val selected = root.filterIsInstance<JsonObject>().filter { obj ->
            (obj["bookSourceName"] as? JsonPrimitive)?.contentOrNull
                ?.equals(preset.sourceNameFilter, ignoreCase = true) == true
        }
        require(selected.size == 1) {
            "目录项 " + preset.name + " 预期匹配 1 条来源，实际匹配 " + selected.size + " 条；拒绝导入未知来源包"
        }
        val filteredBytes = json.encodeToString(JsonArray(selected)).encodeToByteArray()
        val records = LegadoSourcePackImporter.parse(filteredBytes).first
        require(records.size == 1) { "书源解析结果不是单条记录" }
        val rows = dao.insertIfAbsent(records)
        return RemoteNovelSourceImportReport(
            name = records.single().name,
            inserted = rows.count { it != -1L },
            alreadyPresent = rows.count { it == -1L },
            compatibility = records.single().ruleCompatibility,
            verificationState = records.single().verificationState
        )
    }
}
