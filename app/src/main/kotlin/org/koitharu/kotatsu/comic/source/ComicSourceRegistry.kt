package org.koitharu.kotatsu.comic.source

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.comic.source.adapter.customcss.MangaWorkshopCssAdapter
import org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonRegistry
import org.koitharu.kotatsu.comic.source.adapter.mihon.MihonComicSourceAdapterFactory
import org.koitharu.kotatsu.comic.source.adapter.zaimanhua.ZaiMangaAdapter
import org.koitharu.kotatsu.comic.source.adapter.zaimanhua.ZaiMangaV4TokenStore
import org.koitharu.kotatsu.comic.source.adapter.zaimanhua.ZaiMangaV4Online
import org.koitharu.kotatsu.comic.source.adapter.zaimanhua.ZaiMangaV4Transport
import org.koitharu.kotatsu.comic.source.adapter.zaimanhua.ZaiMangaV4Adapter
import org.koitharu.kotatsu.comic.source.adapter.zaimanhua.ZaiMangaV4Service
import org.koitharu.kotatsu.comic.source.adapter.zaimanhua.ZaiMangaV4ImageOnline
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
    private val zaiMangaV4TokenStore = ZaiMangaV4TokenStore(context)
    private val sourceFlags: SharedPreferences = context.getSharedPreferences(SOURCE_FLAGS, Context.MODE_PRIVATE)
    private val readingProgress: SharedPreferences = context.getSharedPreferences(ZAIMANHUA_PROGRESS, Context.MODE_PRIVATE)

    /** Built-in community source is opt-in and remains disabled on a fresh installation. */
    fun isZaiMangaEnabled(): Boolean = sourceFlags.getBoolean(KEY_ZAIMANHUA_ENABLED, false)

    fun setZaiMangaEnabled(enabled: Boolean) {
        sourceFlags.edit().putBoolean(KEY_ZAIMANHUA_ENABLED, enabled).apply()
    }

    /** Save a bearer token only after the user has obtained it through an authorized flow. */
    fun saveZaiMangaV4Token(token: String) {
        zaiMangaV4TokenStore.save(token)
    }

    /** Used by the V4 transport; invalid or unavailable credentials remain unauthenticated. */
    fun readZaiMangaV4Token(): String? = zaiMangaV4TokenStore.read()

    /** Explicit logout removes both the encrypted token and its Keystore key. */
    fun clearZaiMangaV4Token() {
        zaiMangaV4TokenStore.clear()
    }

    fun hasZaiMangaV4Token(): Boolean = readZaiMangaV4Token() != null

    /** V4 is independently opt-in and remains disabled until live compatibility is accepted. */
    fun isZaiMangaV4Enabled(): Boolean = sourceFlags.getBoolean(KEY_ZAIMANHUA_V4_ENABLED, false)

    fun setZaiMangaV4Enabled(enabled: Boolean) {
        sourceFlags.edit().putBoolean(KEY_ZAIMANHUA_V4_ENABLED, enabled).apply()
    }

    /** Creates a fresh V4 client whose bearer token is read only when each request is sent. */
    fun createZaiMangaV4Transport(): ZaiMangaV4Transport =
        ZaiMangaV4Online(tokenProvider = ::readZaiMangaV4Token)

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

    /** Last successfully decoded page, scoped to the exact work and chapter URLs. */
    fun getZaiMangaProgress(workUrl: String, chapterUrl: String): Int? {
        require(workUrl.length in 1..8192 && chapterUrl.length in 1..8192)
        return readingProgress.getInt(progressKey(workUrl, chapterUrl), -1).takeIf { it >= 0 }
    }

    fun saveZaiMangaProgress(workUrl: String, chapterUrl: String, pageIndex: Int) {
        require(workUrl.length in 1..8192 && chapterUrl.length in 1..8192)
        require(pageIndex in 0..10000)
        readingProgress.edit().putInt(progressKey(workUrl, chapterUrl), pageIndex).apply()
    }

    private fun progressKey(workUrl: String, chapterUrl: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest("$workUrl\n$chapterUrl".toByteArray(Charsets.UTF_8))
        return "page_" + digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
    }

    /**
     * [customSourceAllowed] is re-evaluated before every CSS operation, rather than being captured
     * as a one-time permission snapshot. Installed Mihon sources independently obey AppSettings'
     * content-warning filter in [MihonComicSourceAdapterFactory].
     */
    // Retain the original single-function overload: legacy callers use trailing lambdas.
    suspend fun createEngine(customSourceAllowed: () -> Boolean): ComicSourceEngine =
        createEngine(customSourceAllowed, includeJson = true)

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
        val zaiManga = ZaiMangaAdapter(
            cookieDirectory = File(context.noBackupFilesDir, "comic-source-cookies"),
            enabled = isZaiMangaEnabled() && customSourceAllowed(),
            ensureSourceEnabled = {
                check(isZaiMangaEnabled()) { "再漫画来源已关闭" }
            },
            allowed = customSourceAllowed,
        )
        val zaiMangaV4 = ZaiMangaV4Adapter(
            service = ZaiMangaV4Service(createZaiMangaV4Transport()),
            enabled = isZaiMangaV4Enabled() && customSourceAllowed(),
            allowed = customSourceAllowed,
            // Page URLs are accepted only from the validated V4 API response and pass HTTPS host checks.
            allowedImageHosts = emptySet(),
            imageTransport = ZaiMangaV4ImageOnline(tokenProvider = ::readZaiMangaV4Token),
        )
        return ComicSourceEngine(installed + configured + json + zaiManga + zaiMangaV4)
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
        const val ZAIMANHUA_PROGRESS = "zaimanhua_reading_progress"
        const val KEY_ZAIMANHUA_ENABLED = "zaimanhua_enabled_v1"
        const val KEY_ZAIMANHUA_V4_ENABLED = "zaimanhua_v4_enabled_v1"
    }
}
