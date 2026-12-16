package io.github.hgwdwi.tsubakireader.next.source

import io.github.hgwdwi.tsubakireader.next.runtime.MihonExtensionInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

object MangaCatalogManagement {
    const val DEFAULT_INDEX = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb"
    const val DEFAULT_SIGNER = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"
    const val COPY3000_INDEX = "https://raw.githubusercontent.com/aar0u/manga-extensions/repo/index.json"
    const val COPY3000_SIGNER = "344c59da3c2a33dbc593b686219a6cffe5f1cf411838f287c4b2c8ed7f1ca7c4"
    const val COPY20_INDEX = "https://raw.githubusercontent.com/LittleSurvival/copymanga-copy20/repo/repo.json"
    const val COPY20_SIGNER = "896d1ca35175c42baf61b1a157e4354df9568beed4ccc82a03762d1167005e79"

    data class RepositoryPreset(val id: String, val name: String, val indexUrl: String,
                                val signingFingerprint: String, val description: String)
    val repositoryPresets = listOf(
        RepositoryPreset("keiyoushi", "Keiyoushi 官方通用仓库", DEFAULT_INDEX, DEFAULT_SIGNER,
            "社区维护的 Mihon 扩展索引。"),
        RepositoryPreset("copy3000", "Copy3000 / 热漫精选仓库", COPY3000_INDEX, COPY3000_SIGNER,
            "aar0u 社区 fork；README 当前列出拷贝漫画 Copy3000 与热漫。"),
        RepositoryPreset("copy20", "LittleSurvival / Copy20 中文漫画仓库", COPY20_INDEX, COPY20_SIGNER,
            "包含拷贝漫画（设置中可切换热辣 API）、Vomic 漫、包子漫画、漫蛙2及嬉皮漫画扩展；部分扩展标记为 18+。")
    )
    // Exact official aliases only. A lookalike host, custom path, query or credentials
    // must not acquire the built-in repository's trusted identity.
    private val keiyoushiIndexAliases = buildSet {
        for (base in listOf(
            "https://raw.githubusercontent.com/keiyoushi/extensions/repo",
            "https://raw.githubusercontent.com/keiyoushi/extensions/refs/heads/repo",
            "https://github.com/keiyoushi/extensions/raw/repo",
            "https://github.com/keiyoushi/extensions/raw/refs/heads/repo",
        )) {
            add(base)
            for (name in listOf("repo.json", "index.min.json", "index.json", "index.pb")) {
                add("$base/$name")
            }
        }
    }

    internal fun canonicalKeiyoushiIndex(url: String): String? =
        DEFAULT_INDEX.takeIf { url.trim().trimEnd('/') in keiyoushiIndexAliases }

    fun repositoryPreset(url: String): RepositoryPreset? {
        val canonical = canonicalKeiyoushiIndex(url) ?: url.trim()
        return repositoryPresets.firstOrNull { it.indexUrl == canonical }
    }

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
          "filters":[
            {"id":"category","name":"分类","type":"select","param":"category","options":[{"label":"全部","value":""},{"label":"动作","value":"action"},{"label":"恋爱","value":"romance"}]},
            {"id":"author","name":"作者","type":"text","param":"author"},
            {"id":"tags","name":"标签","type":"multi_select","param":"tags","separator":",","options":[{"label":"热血","value":"action"},{"label":"奇幻","value":"fantasy"},{"label":"日常","value":"slice-of-life"}]},
            {"id":"status","name":"状态","type":"select","param":"status","options":[{"label":"全部","value":""},{"label":"连载","value":"ongoing"},{"label":"完结","value":"completed"}]},
            {"id":"sort","name":"排序","type":"sort","param":"sort","directionParam":"direction","options":[{"label":"更新时间","value":"updated"},{"label":"人气","value":"popular"}]}
          ],
          "detail":{"title":"h1@text","description":".summary@text","cover":"img.cover@src","author":".author@text","artist":".artist@text","genres":".genres .genre@text","status":".status@text","alternativeTitles":".alternative-titles .title@text"},
          "chapters":{"itemSelector":"a.chapter","title":"@text","url":"@href","chapterNumber":".number@text","dateUpload":".date@data-timestamp","scanlator":".scanlator@text","locked":".locked@text"},
          "pages":{"itemSelector":"img.page","imageUrl":"@src"}
        }
    """.trimIndent()
}
