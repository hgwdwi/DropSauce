package org.koitharu.kotatsu.comic.source

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.comic.source.adapter.customcss.MangaWorkshopCssAdapter
import org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonRegistry
import org.koitharu.kotatsu.comic.source.adapter.dumanwu.DumanwuAdapter
import org.koitharu.kotatsu.comic.source.adapter.dumanwu.DumanwuSource
import org.koitharu.kotatsu.comic.source.adapter.mihon.MihonComicSourceAdapterFactory
import org.koitharu.kotatsu.comic.source.adapter.shenshi.ShenshiAdapter
import org.koitharu.kotatsu.comic.source.adapter.shenshi.ShenshiSource
import org.koitharu.kotatsu.legado.MangaWorkshopRegistry
import java.io.File

import javax.inject.Inject
import javax.inject.Singleton

/** Stable source identity shared by the registry, queue and offline cache. */
internal fun mangaWorkshopComicSourceId(registrySourceId: String): String = "custom-css:$registrySourceId"

/**
 * Creates one source-neutral engine from the installed Mihon catalogue and user-configured CSS
 * manga sources. The engine owns only adapter routing; each adapter retains its own transport and
 * safety policy.
 */
@Singleton
internal class ComicSourceRegistry @Inject constructor(
    @ApplicationContext private val context: Context,
    private val mihonFactory: MihonComicSourceAdapterFactory,
) {
    private val customRegistry = MangaWorkshopRegistry(
        File(context.noBackupFilesDir, CUSTOM_SOURCE_DIRECTORY),
    )

    private val jsonRegistry = MangaJsonRegistry(File(context.noBackupFilesDir, "manga-json"))
    private val sourceFlags: SharedPreferences = context.getSharedPreferences(SOURCE_FLAGS, Context.MODE_PRIVATE)
    private val readingProgress: SharedPreferences =
        context.getSharedPreferences(DUMANWU_PROGRESS, Context.MODE_PRIVATE)

    /** The built-in community source is disabled by default. */
    fun isDumanwuEnabled(): Boolean = sourceFlags.getBoolean(KEY_DUMANWU_ENABLED, false)

    fun setDumanwuEnabled(enabled: Boolean) {
        sourceFlags.edit().putBoolean(KEY_DUMANWU_ENABLED, enabled).apply()
    }

    /** HTTPS base URL: the exact imported source host or an approved dumanwu.com mirror. */
    fun getDumanwuBaseUrl(): String = runCatching {
        DumanwuSource.parseBase(sourceFlags.getString(KEY_DUMANWU_BASE, null) ?: DumanwuSource.defaultBase.toString())
            .toString()
    }.getOrDefault(DumanwuSource.defaultBase.toString())

    fun setDumanwuBaseUrl(raw: String) {
        val canonical = DumanwuSource.parseBase(raw).toString()
        sourceFlags.edit().putString(KEY_DUMANWU_BASE, canonical).apply()
    }

    /** The imported 绅士漫画 source is disabled until the user explicitly enables it. */
    fun isShenshiEnabled(): Boolean = sourceFlags.getBoolean(KEY_SHENSHI_ENABLED, false)

    fun setShenshiEnabled(enabled: Boolean) {
        sourceFlags.edit().putBoolean(KEY_SHENSHI_ENABLED, enabled).apply()
    }

    fun getShenshiBaseUrl(): String = runCatching {
        ShenshiSource.parseBase(
            sourceFlags.getString(KEY_SHENSHI_BASE, null) ?: ShenshiSource.defaultBase.toString(),
        ).toString()
    }.getOrDefault(ShenshiSource.defaultBase.toString())

    fun setShenshiBaseUrl(raw: String) {
        val canonical = ShenshiSource.parseBase(raw).toString()
        sourceFlags.edit().putString(KEY_SHENSHI_BASE, canonical).apply()
    }

    fun getShenshiProgress(workUrl: String, chapterUrl: String): Int? {
        require(workUrl.length in 1..8192 && chapterUrl.length in 1..8192)
        return readingProgress.getInt(progressKey("shenshi:$workUrl", chapterUrl), -1).takeIf { it >= 0 }
    }

    fun saveShenshiProgress(workUrl: String, chapterUrl: String, pageIndex: Int) {
        require(workUrl.length in 1..8192 && chapterUrl.length in 1..8192)
        require(pageIndex in 0..512)
        readingProgress.edit().putInt(progressKey("shenshi:$workUrl", chapterUrl), pageIndex).apply()
    }

    fun getDumanwuProgress(workUrl: String, chapterUrl: String): Int? {
        require(workUrl.length in 1..8192 && chapterUrl.length in 1..8192)
        return readingProgress.getInt(progressKey(workUrl, chapterUrl), -1).takeIf { it >= 0 }
    }

    fun saveDumanwuProgress(workUrl: String, chapterUrl: String, pageIndex: Int) {
        require(workUrl.length in 1..8192 && chapterUrl.length in 1..8192)
        require(pageIndex in 0..10000)
        readingProgress.edit().putInt(progressKey(workUrl, chapterUrl), pageIndex).apply()
    }

    /** Lists user-imported JSON comic sources. Disk access is always dispatched to IO. */
    suspend fun listCustomJsonSources(): List<MangaJsonRegistry.Entry> =
        withContext(Dispatchers.IO) { jsonRegistry.list() }

    /** Imports and validates one JSON comic source; new entries are disabled until explicitly enabled. */
    suspend fun importCustomJsonSource(raw: String): MangaJsonRegistry.Entry =
        withContext(Dispatchers.IO) { jsonRegistry.create(raw) }

    /** Replaces validated rules and disables the edited source until it is retested. */
    suspend fun updateCustomJsonSource(id: String, raw: String): MangaJsonRegistry.Entry =
        withContext(Dispatchers.IO) {
            require(id.length in 1..64)
            val entry = jsonRegistry.list().single { it.id == id }
            jsonRegistry.update(entry, raw)
        }

    /** Toggle uses a fresh registry snapshot so stale UI rows cannot overwrite newer state. */
    suspend fun setCustomJsonSourceEnabled(id: String, enabled: Boolean): MangaJsonRegistry.Entry =
        withContext(Dispatchers.IO) {
            require(id.length in 1..64)
            val entry = jsonRegistry.list().single { it.id == id }
            jsonRegistry.setEnabled(entry, enabled)
        }

    /** Removal also deletes shelf entries belonging to this source. */
    suspend fun removeCustomJsonSource(id: String) = withContext(Dispatchers.IO) {
        require(id.length in 1..64)
        val entry = jsonRegistry.list().single { it.id == id }
        jsonRegistry.remove(entry)
    }

    /** Lists sources available to the reader after applying the current source permission gate. */
    suspend fun listComicSources(allowed: () -> Boolean): List<ComicSourceDescriptor> =
        createEngine(allowed, includeJson = true).sources()

    /** Runs a selected, bounded set of enabled sources through the real reader pipeline. */
    suspend fun checkComicSources(
        sourceIds: List<String>,
        query: String,
        allowed: () -> Boolean,
    ): List<ComicSourceHealthReport> {
        require(sourceIds.size in 1..5)
        require(sourceIds.all { it.length in 1..128 })
        val engine = createEngine(allowed, includeJson = true)
        return ComicSourceHealthCheck(engine).runSelected(sourceIds, query)
    }

    /** Runs the same search → chapters → pages → image-provider path used by the reader. */
    suspend fun checkCustomJsonSource(
        id: String,
        query: String,
        allowed: () -> Boolean,
    ): ComicSourceHealthReport {
        require(id.length in 1..64)
        val entry = withContext(Dispatchers.IO) { jsonRegistry.list().single { it.id == id } }
        require(entry.enabled) { "Enable this source before running its online check" }
        return checkComicSources(listOf(entry.sourceId), query, allowed).single()
    }

    private fun progressKey(workUrl: String, chapterUrl: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest("$workUrl\\n$chapterUrl".toByteArray(Charsets.UTF_8))
        return "page_" + digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    /**
     * [customSourceAllowed] is re-evaluated before every CSS operation, rather than being captured
     * as a one-time permission snapshot. Installed Mihon sources independently obey AppSettings'
     * content-warning filter in [MihonComicSourceAdapterFactory].
     */
    // Retain the original single-function overload: legacy callers use trailing lambdas.
    suspend fun createEngine(customSourceAllowed: () -> Boolean): ComicSourceEngine =
        createEngine(customSourceAllowed, includeJson = false)

    suspend fun createEngine(customSourceAllowed: () -> Boolean, includeJson: Boolean): ComicSourceEngine {
        val installed = mihonFactory.createAll()
        val entries = withContext(Dispatchers.IO) { customRegistry.list() }
        val configured = createCustomCssAdapters(
            entries = entries,
            ensureSourceEnabled = { entry ->
                withContext(Dispatchers.IO) { customRegistry.requireEnabled(entry) }
            },
            allowed = customSourceAllowed,
        )
        val json = if (includeJson && customSourceAllowed()) {
            withContext(Dispatchers.IO) { jsonRegistry.list().map { jsonRegistry.adapter(it, customSourceAllowed) } }
        } else emptyList()
        val dumanwuBase = DumanwuSource.parseBase(getDumanwuBaseUrl())
        val dumanwu = DumanwuAdapter(
            base = dumanwuBase,
            enabled = isDumanwuEnabled() && customSourceAllowed(),
            ensureSourceEnabled = {
                check(isDumanwuEnabled()) { "读漫屋来源已关闭" }
                check(getDumanwuBaseUrl() == dumanwuBase.toString()) { "读漫屋镜像地址已更改" }
            },
            allowed = customSourceAllowed,
        )
        val shenshiBase = ShenshiSource.parseBase(getShenshiBaseUrl())
        val shenshi = ShenshiAdapter(
            base = shenshiBase,
            enabled = isShenshiEnabled() && customSourceAllowed(),
            ensureSourceEnabled = {
                check(isShenshiEnabled()) { "绅士漫画来源已关闭" }
                check(getShenshiBaseUrl() == shenshiBase.toString()) { "绅士漫画地址已更改" }
            },
            allowed = customSourceAllowed,
        )
        return ComicSourceEngine(installed + configured + json + dumanwu + shenshi)
    }

    private fun createCustomCssAdapters(
        entries: List<MangaWorkshopRegistry.Entry>,
        ensureSourceEnabled: suspend (MangaWorkshopRegistry.Entry) -> Unit,
        allowed: () -> Boolean,
    ): List<ComicSourceAdapter> = entries.map { entry ->
        MangaWorkshopCssAdapter(
            sourceId = mangaWorkshopComicSourceId(entry.id),
            raw = entry.raw,
            cdnRaw = entry.cdn,
            enabled = entry.enabled && allowed(),
            ensureSourceEnabled = { ensureSourceEnabled(entry) },
            allowed = allowed,
        )
    }

    private companion object {
        const val CUSTOM_SOURCE_DIRECTORY = "manga-workshop"
        const val SOURCE_FLAGS = "comic_source_flags"
        const val DUMANWU_PROGRESS = "dumanwu_reading_progress"
        const val KEY_DUMANWU_ENABLED = "dumanwu_enabled_v1"
        const val KEY_DUMANWU_BASE = "dumanwu_base_url_v1"
        const val KEY_SHENSHI_ENABLED = "shenshi_enabled_v1"
        const val KEY_SHENSHI_BASE = "shenshi_base_url_v1"
    }
}
