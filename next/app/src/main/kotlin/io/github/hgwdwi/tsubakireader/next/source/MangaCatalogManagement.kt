package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.runtime.MihonExtensionInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

object MangaCatalogManagement {
    const val DEFAULT_INDEX = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb"
    const val DEFAULT_SIGNER = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"

    enum class Language(val label: String) {
        ALL("全部语言"), CHINESE("中文"), JAPANESE("日文"), ENGLISH("英文"), MULTI("多语言")
    }
    enum class InstallFilter(val label: String) {
        ALL("全部"), INSTALLED("已安装"), UPDATES("有更新"), NOT_INSTALLED("未安装")
    }

    fun filter(
        entries: List<MihonExtensionCatalogEntry>,
        query: String,
        language: Language,
        installFilter: InstallFilter,
        installed: List<MihonExtensionInfo>
    ): List<MihonExtensionCatalogEntry> {
        val versions = installed.associate { it.pkgName to it.versionCode }
        val q = query.trim()
        return entries.filter { entry ->
            val lang = entry.language.lowercase().replace('_', '-')
            val languageMatches = when (language) {
                Language.ALL -> true
                Language.CHINESE -> lang == "zh" || lang.startsWith("zh-") || lang == "zho"
                Language.JAPANESE -> lang == "ja" || lang.startsWith("ja-") || lang == "jpn"
                Language.ENGLISH -> lang == "en" || lang.startsWith("en-") || lang == "eng"
                Language.MULTI -> lang == "all" || lang == "multi" || lang == "mul"
            }
            val version = versions[entry.packageName]
            val installMatches = when (installFilter) {
                InstallFilter.ALL -> true
                InstallFilter.INSTALLED -> version != null
                InstallFilter.UPDATES -> version != null && entry.versionCode > version
                InstallFilter.NOT_INSTALLED -> version == null
            }
            !entry.isNovel && languageMatches && installMatches &&
                (q.isBlank() || listOf(entry.name, entry.packageName, entry.language)
                    .plus(entry.sourceNames).any { it.contains(q, ignoreCase = true) })
        }
    }

    /** An individual edited source uses the same importer and safety defaults as a file. */
    fun singleNativeSource(jsonText: String): ByteArray {
        require(jsonText.encodeToByteArray().size <= MangaSourcePackImporter.MAX_BYTES) {
            "漫画来源超过 8 MiB 限制"
        }
        val obj = Json.parseToJsonElement(jsonText) as? JsonObject
            ?: error("请输入单个漫画来源 JSON 对象，不是数组")
        for (key in listOf("search", "detail", "chapters", "pages")) {
            require(obj[key] is JsonObject) { "缺少 $key 规则对象" }
        }
        val bytes = JsonArray(listOf(obj)).toString().encodeToByteArray()
        val (records, invalid) = MangaSourcePackImporter.parse(bytes)
        require(records.size == 1 && invalid == 0) { "漫画来源地址无效" }
        return bytes
    }

    val nativeTemplate = """
        {
          "schema":"tsubaki-manga-source",
          "schemaVersion":"1",
          "name":"自定义漫画源",
          "baseUrl":"https://example.org/",
          "search":{"url":"/search?q={{keyword}}&page={{page}}","itemSelector":"a.result","title":"@text","detailUrl":"@href"},
          "detail":{"title":"h1@text"},
          "chapters":{"itemSelector":"a.chapter","title":"@text","url":"@href"},
          "pages":{"itemSelector":"img.page","imageUrl":"@src"}
        }
    """.trimIndent()
}
