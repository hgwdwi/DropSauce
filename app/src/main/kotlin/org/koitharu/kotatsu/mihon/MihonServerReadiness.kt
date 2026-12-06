package org.koitharu.kotatsu.mihon

import eu.kanade.tachiyomi.source.online.HttpSource
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.koitharu.kotatsu.core.model.unwrap
import org.koitharu.kotatsu.mihon.model.MihonMangaSource
import org.koitharu.kotatsu.parsers.model.MangaSource
import kotlin.coroutines.cancellation.CancellationException

/** Narrow guard for known self-hosted Komga slots, not a generic restriction on extension URLs. */
internal object MihonServerReadiness {
    fun requiresServer(packageName: String): Boolean =
        packageName.endsWith(".komga", ignoreCase = true)

    fun validServerUrl(raw: String?): Boolean {
        val url = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return false
        if (!url.startsWith("http://", ignoreCase = true) &&
            !url.startsWith("https://", ignoreCase = true)) return false
        return url.toHttpUrlOrNull() != null
    }

    fun isReady(source: MangaSource): Boolean {
        val extension = source.unwrap() as? MihonMangaSource ?: return true
        if (!requiresServer(extension.pkgName)) return true
        val http = extension.catalogueSource as? HttpSource ?: return false
        return try {
            validServerUrl(http.baseUrl)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
    }
}
