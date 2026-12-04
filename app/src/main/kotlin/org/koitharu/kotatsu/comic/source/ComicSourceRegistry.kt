package org.koitharu.kotatsu.comic.source

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.comic.source.adapter.customcss.MangaWorkshopCssAdapter
import org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonRegistry
import org.koitharu.kotatsu.comic.source.adapter.mihon.MihonComicSourceAdapterFactory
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
    @ApplicationContext context: Context,
    private val mihonFactory: MihonComicSourceAdapterFactory,
) {
    private val customRegistry = MangaWorkshopRegistry(
        File(context.noBackupFilesDir, CUSTOM_SOURCE_DIRECTORY),
    )

    private val jsonRegistry = MangaJsonRegistry(File(context.noBackupFilesDir, "manga-json"))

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
        return ComicSourceEngine(installed + configured + json)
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
    }
}
