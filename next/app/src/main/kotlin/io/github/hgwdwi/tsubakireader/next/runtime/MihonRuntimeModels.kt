package io.github.hgwdwi.tsubakireader.next.runtime

import eu.kanade.tachiyomi.source.CatalogueSource
import eu.kanade.tachiyomi.source.Source

enum class MihonContentWarning {
    SAFE,
    MIXED,
    NSFW
}

sealed class MihonLoadResult {
    data class Success(
        val pkgName: String,
        val appName: String,
        val versionCode: Long,
        val versionName: String,
        val libVersion: Double,
        val lang: String,
        val contentWarning: MihonContentWarning,
        val sources: List<Source>,
        val isShared: Boolean = true,
        val apkSha256: String? = null
    ) : MihonLoadResult() {
        val catalogueSources: List<CatalogueSource>
            get() = sources.filterIsInstance<CatalogueSource>()
    }

    data class Error(
        val pkgName: String,
        val message: String,
        val exception: Throwable? = null
    ) : MihonLoadResult()

    data class Untrusted(
        val pkgName: String,
        val appName: String,
        val versionCode: Long,
        val versionName: String
    ) : MihonLoadResult()
}

data class MihonExtensionInfo(
    val pkgName: String,
    val appName: String,
    val versionCode: Long,
    val versionName: String,
    val libVersion: Double,
    val lang: String,
    val contentWarning: MihonContentWarning,
    val sourceClassName: String,
    val apkPath: String,
    val signatures: List<String> = emptyList(),
    val isShared: Boolean = true
)
