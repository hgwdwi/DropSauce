package org.koitharu.kotatsu.legado

import android.os.Bundle
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import org.koitharu.kotatsu.core.nav.AppRouter
import org.koitharu.kotatsu.comic.source.ComicChapter
import org.koitharu.kotatsu.comic.source.mangaWorkshopComicSourceId
import org.koitharu.kotatsu.comic.source.ComicPage
import org.koitharu.kotatsu.comic.source.ComicPageContentLoader
import org.koitharu.kotatsu.comic.source.cache.ComicPageDiskCache
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineChapterStore
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineBatchDownloadScheduler
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineBatchJobRecord
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineBatchJobState
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineAuditProgress
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineChapterRecord
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineLibrarySortOrder
import org.koitharu.kotatsu.comic.source.cache.filterAndSortComicOfflineChapters
import org.koitharu.kotatsu.comic.source.cache.groupComicOfflineChaptersByWork
import org.koitharu.kotatsu.comic.source.cache.countSelectedComicOfflineWorks
import org.koitharu.kotatsu.comic.source.cache.buildComicOfflineStorageOverview
import org.koitharu.kotatsu.comic.source.cache.ComicOfflineStorageWarning
import org.koitharu.kotatsu.comic.source.cache.paginateComicOfflineLibrary
import org.koitharu.kotatsu.comic.source.ComicHealthOverall
import org.koitharu.kotatsu.comic.source.ComicHealthStatus
import org.koitharu.kotatsu.comic.source.ComicSourceCapability
import org.koitharu.kotatsu.comic.source.ComicSourceDescriptor
import org.koitharu.kotatsu.comic.source.ComicSourceEngine
import org.koitharu.kotatsu.comic.source.ComicSourceFailure
import org.koitharu.kotatsu.comic.source.ComicSourceKind
import org.koitharu.kotatsu.comic.source.ComicSourceRegistry
import org.koitharu.kotatsu.comic.source.ComicSourcePageResult
import org.koitharu.kotatsu.comic.source.ComicSourceHealthReport
import org.koitharu.kotatsu.comic.source.buildComicSourceHealthReportJson
import org.koitharu.kotatsu.comic.source.ComicWork
import org.koitharu.kotatsu.comic.source.adapter.customcss.MangaWorkshopCssAdapter
import org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonConfig
import org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonRegistry
import org.koitharu.kotatsu.comic.source.adapter.dumanwu.DUMANWU_SOURCE_ID
import org.koitharu.kotatsu.comic.source.adapter.shenshi.SHENSHI_SOURCE_ID
import org.koitharu.kotatsu.comic.source.adapter.zaimanhua.ZAI_MANGA_V4_SOURCE_ID
import org.koitharu.kotatsu.core.model.getTitle
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.search.domain.UnifiedSearchAggregation
import org.koitharu.kotatsu.search.domain.UnifiedSearchSession
import org.koitharu.kotatsu.search.domain.UnifiedCandidateGroups
import org.koitharu.kotatsu.search.domain.SearchPayload
import org.koitharu.kotatsu.search.domain.SearchEngine
import org.koitharu.kotatsu.local.data.LocalStorageCache
import org.koitharu.kotatsu.local.data.PageCache
import org.koitharu.kotatsu.local.data.importer.SingleMangaImporter
import org.koitharu.kotatsu.local.data.input.TxtNovelConverter
import org.koitharu.kotatsu.local.data.input.IllustratedNovelEpubWriter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.search.ui.multi.labelRes
import org.koitharu.kotatsu.opds.OpdsCatalog
import org.koitharu.kotatsu.opds.OpdsPage
import org.koitharu.kotatsu.opds.OpdsLink
import org.koitharu.kotatsu.opds.OpdsDownload
import org.koitharu.kotatsu.opds.OpdsProfiles
import org.koitharu.kotatsu.opds.OpdsSession
import org.koitharu.kotatsu.opds.WebDavCatalog
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runInterruptible
import org.koitharu.kotatsu.core.ui.ComposeAlertDialogFragment
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

@AndroidEntryPoint
class LegadoSourcesDialog : ComposeAlertDialogFragment() {

    @Inject lateinit var importer: SingleMangaImporter
    @Inject lateinit var settings: org.koitharu.kotatsu.core.prefs.AppSettings
    @Inject internal lateinit var comicSourceRegistry: ComicSourceRegistry
    @Inject internal lateinit var comicOfflineBatchDownloadScheduler: ComicOfflineBatchDownloadScheduler
    @Inject @PageCache internal lateinit var comicPageStorageCache: LocalStorageCache

    private val comicPageDiskCache by lazy { ComicPageDiskCache(comicPageStorageCache) }
    private val comicOfflineChapterStore by lazy {
        ComicOfflineChapterStore(File(requireContext().applicationContext.filesDir, "comic-offline"))
    }

    private val cookieDirectory by lazy { File(requireContext().applicationContext.filesDir, "legado/cookies") }
    private fun httpReader(source: LegadoSourcePreflight.Inspection) = LegadoHttpReader(source, cookieDirectory)

    private val store by lazy {
        LegadoSourceStore(File(requireContext().applicationContext.filesDir, "legado"))
    }
    private val shelf by lazy {
        OnlineNovelShelfStore(File(requireContext().applicationContext.filesDir, "legado"))
    }
    private var sources by mutableStateOf<List<LegadoSourcePreflight.Inspection>>(emptyList())
    private var sourcePackSummary by mutableStateOf<String?>(null)
    private var showExternalSites by mutableStateOf(false)
    private var showWorkshop by mutableStateOf(false)
    private var showMangaWorkshop by mutableStateOf(false)
    private var showMangaRegistry by mutableStateOf(false)
    private var mangaConversionReview by mutableStateOf<LegadoSourcePreflight.Inspection?>(null)
    private var mangaConversionRevision by mutableIntStateOf(0)
    private var mangaBatchReview by mutableStateOf<List<MangaBatchConversionReview.Row>?>(null)
    private var showJsonMangaRegistry by mutableStateOf(false)
    private var jsonMangaDraft by mutableStateOf("")
    private var jsonMangaEditingEntry by mutableStateOf<MangaJsonRegistry.Entry?>(null)
    private var jsonMangaRevision by mutableIntStateOf(0)
    private val jsonMangaRegistry by lazy {
        MangaJsonRegistry(File(requireContext().applicationContext.noBackupFilesDir, "manga-json"))
    }
    private var registeredManga by mutableStateOf<MangaWorkshopRegistry.Entry?>(null)
    private var showComicOfflineLibrary by mutableStateOf(false)
    private var comicReaderRightToLeft by mutableStateOf(true)
    private var selectedOfflineComic by mutableStateOf<ComicOfflineChapterRecord?>(null)
    private var importedMangaDraft by mutableStateOf<MangaWorkshopFile.Draft?>(null)
    private var pendingJsonWizardExport by mutableStateOf<String?>(null)
    private var pendingMangaSourceExport by mutableStateOf<String?>(null)
    private var pendingNovelApiExport by mutableStateOf<String?>(null)
    private var pendingNovelSourceExport by mutableStateOf<String?>(null)
    private var pendingOfflineCbzExportId by mutableStateOf<String?>(null)
    private var pendingOfflineBackupIds by mutableStateOf<Set<String>?>(null)
    private var offlineLibraryRefreshVersion by mutableIntStateOf(0)
    private var offlineComicRecords by mutableStateOf<List<ComicOfflineChapterRecord>>(emptyList())
    private val mangaRegistry by lazy {
        MangaWorkshopRegistry(File(requireContext().applicationContext.noBackupFilesDir, "manga-workshop"))
    }
    private var showOpds by mutableStateOf(false)
    private var webDavMode by mutableStateOf(false)
    private var webDavHistory by mutableStateOf<List<String>>(emptyList())
    private var opdsUrl by mutableStateOf("")
    private var opdsPage by mutableStateOf<OpdsPage?>(null)
    private var opdsVisible by mutableIntStateOf(30)
    private var opdsUsername by mutableStateOf("")
    private var opdsPassword by mutableStateOf("")
    private var opdsSession: OpdsSession? = null
    private var opdsAuthenticated by mutableStateOf(false)
    private var opdsDownloading by mutableStateOf(false)
    private val opdsProgress = MutableStateFlow(0L to -1L)
    private val opdsDownloadCall = java.util.concurrent.atomic.AtomicReference<okhttp3.Call?>(null)
    private fun clearOpdsSession() {
        opdsSession = null
        opdsAuthenticated = false
        opdsUsername = ""
        opdsPassword = ""
    }
    override fun onDestroyView() {
        opdsDownloadCall.get()?.cancel()
        clearOpdsSession()
        super.onDestroyView()
    }
    private var opdsSaved by mutableStateOf<List<String>>(emptyList())
    private var opdsPendingImport by mutableStateOf<Pair<String, OpdsLink>?>(null)
    private val opdsPreferences get() = requireContext().getSharedPreferences(if (webDavMode) "webdav_profiles_v1" else "opds_profiles_v1", android.content.Context.MODE_PRIVATE)
    private fun importOpds(title: String, link: OpdsLink) = task {
        val pageUrl = opdsUrl
        val ext = requireNotNull(OpdsDownload.extension(pageUrl, link))
        val cache = requireContext().cacheDir
        val file = File.createTempFile("opds_", ".$ext", cache)
        try {
            opdsDownloading = true
            opdsProgress.value = 0L to -1L
            val session = opdsSession
            val isDav = webDavMode
            try {
                runInterruptible(Dispatchers.IO) {
                    OpdsDownload.download(pageUrl, link, file, session, allowGenericZip = isDav, onCall = opdsDownloadCall::set) { received, length ->
                        opdsProgress.value = received to length
                    }
                }
            } finally {
                opdsDownloading = false
            }
            val books = importer.importDownloadedArchive(file, OpdsDownload.fileName(title, ext))
            Toast.makeText(requireContext(), getString(R.string.rc37b_imported, books.size), Toast.LENGTH_SHORT).show()
        } finally {
            file.delete()
        }
    }
    private fun loadOpds(url: String, login: Boolean = false, child: Boolean = false, back: Boolean = false) = task {
        val isDav = webDavMode
        val endpoint = if (isDav) WebDavCatalog.directory(url).toString() else url
        if (login && (opdsUsername.isNotBlank() || opdsPassword.isNotEmpty())) {
            val candidate = OpdsSession.create(endpoint, opdsUsername, opdsPassword)
            opdsSession = candidate
            opdsAuthenticated = true
            opdsUsername = ""
            opdsPassword = ""
        }
        val session = opdsSession
        val page = try {
            runInterruptible(Dispatchers.IO) {
                if (isDav) WebDavCatalog.fetch(endpoint, session) else OpdsCatalog.fetch(endpoint, session)
            }
        } catch (e: Exception) {
            clearOpdsSession()
            throw e
        }
        if (webDavMode) webDavHistory = when {
            child -> webDavHistory + opdsUrl
            back -> webDavHistory.dropLast(1)
            else -> emptyList()
        }
        opdsUrl = endpoint
        opdsPage = page
        opdsVisible = 30
    }
    private var pending by mutableStateOf<List<LegadoSourcePreflight.Inspection>>(emptyList())
    private var pendingVisibleCount by mutableIntStateOf(100)
    private var savedVisibleCount by mutableIntStateOf(100)
    private var sourceQuery by mutableStateOf("")
    private var sourceStatus by mutableStateOf(LegadoSourceDiscovery.Status.ALL)
    private var batchSourceQuery by mutableStateOf("")
    private var active by mutableStateOf<LegadoSourcePreflight.Inspection?>(null)
    private var searchPages by mutableStateOf<LegadoSearchPages?>(null)
    private var searchVisibleCount by mutableIntStateOf(50)
    private fun resetSearch() {
        searchPages = null
        searchVisibleCount = 50
    }
    private var batchOpen by mutableStateOf(false)
    private var batchQuery by mutableStateOf("")
    private var batchSelection by mutableStateOf<Set<String>>(emptySet())
    private var batchSourceCount by mutableIntStateOf(50)
    private var batchVisibleCount by mutableIntStateOf(50)
    private var batchGrouped by mutableStateOf(true)
    private var batchSort by mutableStateOf(LegadoSearchAggregation.Sort.RELEVANCE)
    private var batchResult by mutableStateOf<LegadoBatchSearch.Result?>(null)
    private var batchRunning by mutableStateOf(false)
    private var nativeSearchSnapshot: List<Manga> = emptyList()
    private var nativeSnapshotQuery: String = ""
    private var unifiedResults by mutableStateOf(true)
    private var unifiedVisible by mutableIntStateOf(50)
    private var unifiedGrouped by mutableStateOf(true)
    private var taskJob: Job? = null
    private var book by mutableStateOf<LegadoCssReader.Book?>(null)
    private var onlineSeed: LegadoCssReader.Book? = null
    private var cachedBooks by mutableStateOf<OnlineNovelDiskCache.Inventory?>(null)
    private var cacheBatchOpen by mutableStateOf(false)
    private var cacheStart by mutableStateOf("1")
    private var cacheEnd by mutableStateOf("1")
    private var cacheBatchProgress by mutableStateOf<OnlineNovelCacheBatch.Progress?>(null)
    private var cacheBatchReport by mutableStateOf<OnlineNovelCacheBatch.Report?>(null)
    private var cacheBatchRunning by mutableStateOf(false)
    private var cacheBatchStop by mutableStateOf(false)

    private fun startCacheBatch(range: IntRange) = startCacheBatchUrls(range.map { chapters[it].url })

    private fun startCacheBatchUrls(urls: List<String>) = task {
        val source = requireNotNull(active)
        val seed = requireNotNull(onlineSeed)
        val title = requireNotNull(book).title
        require(seed.variables.isEmpty())
        val directory = chapters.toList()
        require(urls.size in 1..OnlineNovelCacheBatch.MAX_CHAPTERS && urls.distinct().size == urls.size)
        val byUrl = directory.associateBy { it.url }
        val requested = urls.associateWith { requireNotNull(byUrl[it]) }
        cacheBatchReport = null
        cacheBatchProgress = null
        cacheBatchRunning = true
        cacheBatchStop = false
        try {
            val disk = onlineCache(source)
            val reader = LegadoHttpReader(source, cookieDirectory, allowRuleAjax = false)
            withContext(Dispatchers.IO) {
                check(store.list().contains(source))
                check(disk.writeDirectory(seed.url, title, directory))
            }
            cacheBatchReport = OnlineNovelCacheBatch.run(
                requested.keys.toList(), stop = { cacheBatchStop },
                onProgress = { cacheBatchProgress = it },
                prepare = { url ->
                    withContext(Dispatchers.IO) {
                        check(store.list().contains(source))
                        val chapter = requireNotNull(requested[url])
                        if (url in disk.verifiedChapterUrls(seed.url, listOf(chapter))) {
                            OnlineNovelCacheBatch.Outcome.REUSED
                        } else {
                            val html = try {
                                reader.content(chapter, preserveIllustrations = true)
                            } catch (e: IllegalArgumentException) {
                                if (e.message != "Illustrated chapters with replaceRegex are unsupported") throw e
                                null
                            }
                            val written = if (html != null) {
                                val parsed = OnlineNovelMixedContent.parse(html, url, source.url)
                                check(parsed.text.isNotBlank())
                                disk.writeRich(seed.url, url, html)
                            } else {
                                disk.writeChapter(seed.url, url, chapterText(reader.content(chapter)))
                            }
                            if (written) OnlineNovelCacheBatch.Outcome.WRITTEN else OnlineNovelCacheBatch.Outcome.FAILED
                        }
                    }
                },
                retained = { withContext(Dispatchers.IO) {
                    disk.verifiedChapterUrls(seed.url, requested.values.toList())
                } },
                directoryRetained = { withContext(Dispatchers.IO) { disk.peekDirectory(seed.url) != null } },
            )
        } finally {
            cacheBatchRunning = false
            cachedBooks = null
        }
    }
    private fun onlineCache(source: LegadoSourcePreflight.Inspection) =
        OnlineNovelDiskCache(File(requireContext().applicationContext.cacheDir, "legado-online-v1"),
            source.url, source.original.toString())
    private var chapters by mutableStateOf<List<LegadoCssReader.Chapter>>(emptyList())
    private var preview by mutableStateOf<TxtNovelConverter.Chapter?>(null)
    private var message by mutableStateOf<String?>(null)
    private var busy by mutableStateOf(false)
    private enum class Maintenance { CACHE, CACHE_AND_COOKIES, REMOVE }
    private data class MaintenanceRequest(val source: LegadoSourcePreflight.Inspection, val action: Maintenance)
    private var maintenance by mutableStateOf<MaintenanceRequest?>(null)

    private fun reloadSources() = task {
        sources = withContext(Dispatchers.IO) { store.list() }
    }

    private fun performMaintenance(request: MaintenanceRequest) = task {
        maintenance = null
        try {
            val applied = withContext(Dispatchers.IO) {
                val source = request.source
                if (!store.list().contains(source)) return@withContext false
                if (request.action == Maintenance.REMOVE && !store.removeIfUnchanged(source)) return@withContext false
                check(onlineCache(source).clearSource()) { "Cache cleanup failed" }
                if (request.action != Maintenance.CACHE) {
                    LegadoCookieJar.forSource(cookieDirectory, source.url).clear()
                }
                true
            }
            if (!applied) message = getString(R.string.tsubaki_online_discovery_error)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            message = getString(R.string.tsubaki_online_cache_clear_failed)
        } finally {
            // Registry and cache/cookies are independent; reflect completed steps even if cleanup fails.
            sources = withContext(Dispatchers.IO) { store.list() }
            cachedBooks = null
            if (active?.let { it !in sources } == true) {
                active = null
                resetSearch()
            }
        }
    }

    private val picker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) task {
            val resolver = requireContext().contentResolver
            val imported = withContext(Dispatchers.IO) {
                require(uris.size <= MAX_IMPORT_FILES) { "Too many source files" }
                var totalBytes = 0
                val candidates = uris.flatMap { uri ->
                    val data = ByteArrayOutputStream()
                    resolver.openInputStream(uri)?.use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            require(data.size() <= MAX_BYTES - n) { "JSON exceeds per-file size limit" }
                            data.write(buffer, 0, n)
                        }
                    } ?: error("Cannot open source file")
                    totalBytes += data.size()
                    require(totalBytes <= MAX_TOTAL_IMPORT_BYTES) { "Combined source files exceed size limit" }
                    val json = Charsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(data.toByteArray())).toString()
                    LegadoSourcePreflight.inspect(json)
                }
                require(candidates.size <= MAX_IMPORT_SOURCES) { "Too many imported sources" }
                candidates
            }
            pending = imported
            pendingVisibleCount = 100
        }
    }

    private val jsonMangaPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && integratedMangaAllowed()) task {
            val resolver = requireContext().contentResolver
            val raw = withContext(Dispatchers.IO) {
                val input = resolver.openInputStream(uri) ?: error("Cannot open source file")
                input.use { MangaJsonConfig.readBounded(it) }
            }
            if (integratedMangaAllowed()) {
                jsonMangaDraft = raw
                jsonMangaEditingEntry = null
                showJsonMangaRegistry = true
            }
        }
    }

    private val jsonWizardCreator = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val payload = pendingJsonWizardExport
        pendingJsonWizardExport = null
        if (uri != null && payload != null) task {
            val resolver = requireContext().contentResolver
            withContext(Dispatchers.Default) { MangaJsonConfig.parse(payload) }
            withContext(Dispatchers.IO) {
                val output = resolver.openOutputStream(uri, "wt") ?: error("Cannot open JSON source destination")
                output.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }
            Toast.makeText(requireContext(), R.string.rc56d_export_done, Toast.LENGTH_SHORT).show()
        }
    }

    private val mangaWorkshopPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) task {
            val resolver = requireContext().contentResolver
            importedMangaDraft = withContext(Dispatchers.IO) {
                val input = resolver.openInputStream(uri) ?: error("Cannot open manga draft")
                input.use(MangaWorkshopFile::read)
            }
        }
    }

    private val mangaWorkshopCreator = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val payload = pendingMangaSourceExport
        pendingMangaSourceExport = null
        if (uri != null && payload != null) task {
            val resolver = requireContext().contentResolver
            withContext(Dispatchers.Default) { MangaWorkshopFile.decode(payload) }
            withContext(Dispatchers.IO) {
                val output = resolver.openOutputStream(uri, "wt") ?: error("Cannot open manga draft destination")
                output.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }
            Toast.makeText(requireContext(), R.string.rc56b_manga_export_done, Toast.LENGTH_SHORT).show()
        }
    }

    private val novelApiCreator = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val payload = pendingNovelApiExport
        pendingNovelApiExport = null
        if (uri != null && payload != null) task {
            val resolver = requireContext().contentResolver
            withContext(Dispatchers.Default) {
                val source = LegadoSourcePreflight.inspect(payload).single()
                require(source.supportedSubset && !source.enabled)
            }
            withContext(Dispatchers.IO) {
                val output = resolver.openOutputStream(uri, "wt") ?: error("Cannot open source destination")
                output.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }
            Toast.makeText(requireContext(), R.string.rc56a_novel_export_done, Toast.LENGTH_SHORT).show()
        }
    }

    private val novelSourceCreator = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val draft = pendingNovelSourceExport
        pendingNovelSourceExport = null
        if (uri != null && draft != null) task {
            val resolver = requireContext().contentResolver
            val payload = withContext(Dispatchers.Default) { SourceWorkshop.exportDraft(draft) }
            withContext(Dispatchers.IO) {
                val output = resolver.openOutputStream(uri, "wt") ?: error("Cannot open source destination")
                output.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            }
            Toast.makeText(requireContext(), R.string.rc56a_novel_export_done, Toast.LENGTH_SHORT).show()
        }
    }

    private val offlineCbzCreator = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.comicbook+zip"),
    ) { uri ->
        val chapterId = pendingOfflineCbzExportId
        pendingOfflineCbzExportId = null
        if (uri != null && chapterId != null) task {
            val resolver = requireContext().contentResolver
            val record = withContext(Dispatchers.IO) {
                comicOfflineChapterStore.listChapters().firstOrNull { it.id == chapterId }
                    ?: error("Offline chapter is no longer available")
            }
            withContext(Dispatchers.IO) {
                comicOfflineChapterStore.exportOfflineChapterAsCbz(chapterId) {
                    resolver.openOutputStream(uri, "w") ?: error("Cannot open CBZ destination")
                }
            }
            Toast.makeText(
                requireContext(),
                getString(R.string.rc47_export_success, record.chapterTitle),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    private val offlineBackupCreator = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val chapterIds = pendingOfflineBackupIds
        pendingOfflineBackupIds = null
        if (uri != null && !chapterIds.isNullOrEmpty()) task {
            val resolver = requireContext().contentResolver
            val report = withContext(Dispatchers.IO) {
                comicOfflineChapterStore.exportBackup({
                    resolver.openOutputStream(uri, "w") ?: error("Cannot open backup destination")
                }, chapterIds)
            }
            Toast.makeText(
                requireContext(),
                getString(R.string.rc48_backup_success, report.chapters, report.pages, report.skippedInvalidChapters, report.skippedInvalidPages),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private val offlineBackupRestorer = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) task {
            val resolver = requireContext().contentResolver
            val report = withContext(Dispatchers.IO) {
                val input = resolver.openInputStream(uri) ?: error("Cannot open comic backup")
                input.use(comicOfflineChapterStore::restoreBackup)
            }
            offlineLibraryRefreshVersion++
            Toast.makeText(
                requireContext(),
                getString(
                    R.string.rc48_restore_success,
                    report.importedChapters,
                    report.skippedExistingChapters,
                    report.restoredPages,
                ),
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun offlineCbzDisplayName(record: ComicOfflineChapterRecord): String {
        val stem = "${record.workTitle} - ${record.chapterTitle}"
            .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
            .trim()
            .trim('.')
            .take(120)
        return "${stem.ifBlank { "comic-chapter" }}.cbz"
    }

    private fun openExternalSite(url: String) {
        try {
            check(AppRouter(this).openExternalBrowser(url)) { "No external browser" }
        } catch (_: Exception) {
            Toast.makeText(requireContext(),
                R.string.tsubaki_legado_external_open_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun task(action: suspend () -> Unit) {
        if (busy || view == null) return
        busy = true
        message = null
        taskJob = viewLifecycleOwner.lifecycleScope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = getString(R.string.tsubaki_online_discovery_error)
            } finally {
                busy = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        sourceQuery = savedInstanceState?.getString("source_query").orEmpty().take(128)
        sourceStatus = savedInstanceState?.getString("source_status")?.let {
            runCatching { LegadoSourceDiscovery.Status.valueOf(it) }.getOrNull()
        } ?: LegadoSourceDiscovery.Status.ALL
        savedVisibleCount = savedInstanceState?.getInt("source_visible", 100)?.coerceIn(100, 2000) ?: 100
        batchQuery = (savedInstanceState?.getString("batch_query")
            ?: arguments?.getString(ARG_INITIAL_BATCH_QUERY)).orEmpty().take(256)
        batchOpen = savedInstanceState?.getBoolean("batch_open") ?: batchQuery.isNotBlank()
        batchSourceQuery = savedInstanceState?.getString("batch_source_query").orEmpty().take(128)
        pendingJsonWizardExport = savedInstanceState?.getString("pending_json_wizard_export")
            ?.takeIf { it.length in 1..MangaJsonConfig.MAX_BYTES }
        pendingMangaSourceExport = savedInstanceState?.getString("pending_manga_source_export")
            ?.takeIf { it.length in 1..MangaWorkshopFile.MAX_BYTES }
        pendingNovelApiExport = savedInstanceState?.getString("pending_novel_api_export")
            ?.takeIf { it.length in 1..SourceWorkshop.MAX_RULE_CHARS }
        pendingNovelSourceExport = savedInstanceState?.getString("pending_novel_source_export")
            ?.takeIf { it.length in 1..SourceWorkshop.MAX_RULE_CHARS }
        pendingOfflineCbzExportId = savedInstanceState?.getString("pending_offline_cbz_export_id")
        pendingOfflineBackupIds = savedInstanceState?.getStringArrayList("pending_offline_backup_ids")?.toSet()
        // A recreated dialog deliberately requires explicit source selection again; no requests start.
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("source_query", sourceQuery)
        outState.putString("source_status", sourceStatus.name)
        outState.putInt("source_visible", savedVisibleCount)
        outState.putBoolean("batch_open", batchOpen)
        outState.putString("batch_query", batchQuery)
        outState.putString("batch_source_query", batchSourceQuery)
        pendingJsonWizardExport?.let { outState.putString("pending_json_wizard_export", it) }
        pendingMangaSourceExport?.let { outState.putString("pending_manga_source_export", it) }
        pendingNovelApiExport?.let { outState.putString("pending_novel_api_export", it) }
        pendingNovelSourceExport?.let { outState.putString("pending_novel_source_export", it) }
        pendingOfflineCbzExportId?.let { outState.putString("pending_offline_cbz_export_id", it) }
        pendingOfflineBackupIds?.let {
            outState.putStringArrayList("pending_offline_backup_ids", ArrayList(it))
        }
        super.onSaveInstanceState(outState)
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    override fun Content() {
        if (arguments?.getString(ARG_MANGA_MODE) != null) {
            MangaIntegratedContent()
            return
        }
        var query by remember { mutableStateOf("") }
        val appContext = requireContext().applicationContext
        LaunchedEffect(Unit) {
            task {
                val loaded = withContext(Dispatchers.IO) {
                    // Personal builds may provide an authorized local pack. Public builds do not.
                    val seeded = if (appContext.assets.list("legado")?.contains("novel-source-pack.json") == true) {
                        val pack = appContext.assets.open(SOURCE_PACK_ASSET)
                            .bufferedReader(Charsets.UTF_8).use { it.readText() }
                        store.seedBundledOnce(pack)
                    } else null
                    store.list() to seeded
                }
                sources = loaded.first
                loaded.second?.let { seeded ->
                    sourcePackSummary = getString(
                        R.string.tsubaki_legado_seed_summary,
                        seeded.added, seeded.alreadyPresent, seeded.disabled,
                    )
                }
            }
        }
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.tsubaki_legado_sources),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = ::dismiss,
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) Text(stringResource(R.string.tsubaki_legado_loading),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                message?.let {
                    Text(it, color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    TextButton(enabled = !busy, onClick = { message = null }) {
                        Text(stringResource(R.string.tsubaki_online_discovery_dismiss_error))
                    }
                }
                val selected = active
                val selectedBook = book
                val chapterPreview = preview
                when {
                    chapterPreview != null -> {
                        TextButton(onClick = { preview = null }, enabled = !busy) {
                            Text(stringResource(R.string.tsubaki_legado_back))
                        }
                        Text(stringResource(R.string.tsubaki_legado_preview))
                        if (selectedBook != null) {
                            Button(onClick = {
                                task {
                                    saveOffline(selectedBook.title + " · " + chapterPreview.title, listOf(chapterPreview))
                                }
                            }, enabled = !busy) {
                                Text(stringResource(R.string.tsubaki_legado_save_chapter))
                            }
                        }
                        Text(chapterPreview.body.take(16000))
                    }
                    selectedBook != null && selected != null -> {
                        TextButton(onClick = {
                            book = null; onlineSeed = null; chapters = emptyList()
                            if (batchOpen) active = null
                        }, enabled = !busy) {
                            Text(stringResource(R.string.tsubaki_legado_back))
                        }
                        Text(selectedBook.title, style = MaterialTheme.typography.titleMedium)
                        selectedBook.author?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        selectedBook.intro?.let { Text(it.take(500), style = MaterialTheme.typography.bodySmall) }
                        Text(stringResource(R.string.tsubaki_legado_chapter_count, chapters.size))
                        val seed = onlineSeed
                        var shelfEntry by remember(selected.url, seed?.url) {
                            mutableStateOf<OnlineNovelShelfStore.Entry?>(null)
                        }
                        var shelfReady by remember(selected.url, seed?.url) { mutableStateOf(false) }
                        var shelfFailed by remember(selected.url, seed?.url) { mutableStateOf(false) }
                        var shelfAttempt by remember(selected.url, seed?.url) { mutableIntStateOf(0) }
                        LaunchedEffect(selected.url, seed?.url, shelfAttempt) {
                            shelfReady = false
                            shelfFailed = false
                            try {
                                shelfEntry = withContext(Dispatchers.IO) {
                                    shelf.list().firstOrNull { it.sourceUrl == selected.url && it.bookUrl == seed?.url }
                                }
                                shelfReady = true
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                shelfFailed = true
                            }
                        }
                        val saved = shelfEntry
                        val stale = remember(saved, selected) {
                            saved != null && shelf.resolve(saved, listOf(selected)) == null
                        }
                        if (shelfFailed) {
                            Text(stringResource(R.string.tsubaki_online_shelf_error),
                                color = MaterialTheme.colorScheme.error)
                            TextButton(enabled = !busy, onClick = { shelfAttempt++ }) {
                                Text(stringResource(R.string.tsubaki_online_retry))
                            }
                        }
                        if (seed != null && shelfReady) {
                            if (saved != null) {
                                TextButton(enabled = !busy, onClick = {
                                    task {
                                        try {
                                            withContext(Dispatchers.IO) { shelf.remove(selected.url, seed.url) }
                                            shelfEntry = null
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            shelfFailed = true
                                            shelfReady = false
                                        }
                                    }
                                }) { Text(stringResource(R.string.tsubaki_online_shelf_remove)) }
                            }
                            if (saved == null || stale) {
                                if (seed.variables.isNotEmpty()) {
                                    Text(stringResource(R.string.tsubaki_online_shelf_transient),
                                        style = MaterialTheme.typography.bodySmall)
                                } else {
                                    TextButton(enabled = !busy, onClick = {
                                        task {
                                            try {
                                                shelfEntry = withContext(Dispatchers.IO) {
                                                    val current = store.list().singleOrNull {
                                                        it.url == selected.url && it.enabled && it.supportedSubset &&
                                                            OnlineNovelShelfStore.fingerprint(it) == OnlineNovelShelfStore.fingerprint(selected)
                                                    } ?: error("Source changed")
                                                    shelf.save(current, seed.copy(title = selectedBook.title,
                                                        author = selectedBook.author))
                                                }
                                            } catch (e: CancellationException) {
                                                throw e
                                            } catch (_: Exception) {
                                                shelfFailed = true
                                                shelfReady = false
                                            }
                                        }
                                    }) { Text(stringResource(if (stale) R.string.tsubaki_online_shelf_refresh
                                        else R.string.tsubaki_online_shelf_add)) }
                                }
                            }
                        }
                        if (chapters.isNotEmpty()) {
                            Button(onClick = {
                                task {
                                    val seed = requireNotNull(onlineSeed)
                                    if (parentFragmentManager.findFragmentByTag("online-novel-reader") == null) {
                                        OnlineNovelReaderDialog.newInstance(selected, seed)
                                            .show(parentFragmentManager, "online-novel-reader")
                                    }
                                }
                            }, enabled = !busy && onlineSeed != null) {
                                Text(stringResource(R.string.tsubaki_online_read))
                            }
                            TextButton(enabled = !busy && onlineSeed?.variables?.isEmpty() == true, onClick = {
                                cacheStart = "1"
                                cacheEnd = minOf(chapters.size, OnlineNovelCacheBatch.MAX_CHAPTERS).toString()
                                cacheBatchProgress = null
                                cacheBatchReport = null
                                cacheBatchOpen = true
                            }) { Text(stringResource(R.string.tsubaki_online_cache_batch_open)) }
                            val count = minOf(chapters.size, 10)
                            Button(onClick = {
                                val requested = chapters.take(count)
                                task {
                                    val reader = httpReader(selected)
                                    val downloaded = ArrayList<TxtNovelConverter.Chapter>()
                                    var chars = 0L
                                    for (chapter in requested) {
                                        val html = reader.content(chapter)
                                        val text = withContext(Dispatchers.Default) { chapterText(html) }
                                        chars += text.length
                                        require(chars <= 2_000_000L) { "Offline text exceeds size limit" }
                                        downloaded.add(TxtNovelConverter.Chapter(chapter.title, text))
                                    }
                                    saveOffline(selectedBook.title + " (1-$count)", downloaded)
                                }
                            }, enabled = !busy) {
                                Text(stringResource(R.string.tsubaki_legado_save_first, count))
                            }
                            Button(onClick = {
                                task { saveIllustrated(selected, selectedBook.title + " (1-$count)", chapters.take(count)) }
                            }, enabled = !busy) {
                                Text(stringResource(R.string.tsubaki_legado_save_first_illustrated, count))
                            }
                            Text(stringResource(R.string.tsubaki_legado_illustrated_notice),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        chapters.take(200).forEach { chapter ->
                            Surface(onClick = {
                                task {
                                    val html = httpReader(selected).content(chapter)
                                    preview = withContext(Dispatchers.Default) {
                                        TxtNovelConverter.Chapter(chapter.title, chapterText(html))
                                    }
                                }
                            }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface) {
                                Text(chapter.title, Modifier.padding(12.dp))
                            }
                            TextButton(onClick = {
                                task { saveIllustrated(selected, selectedBook.title + " · " + chapter.title, listOf(chapter)) }
                            }, enabled = !busy) {
                                Text(stringResource(R.string.tsubaki_legado_save_chapter_illustrated))
                            }
                        }
                        if (chapters.size > 200) Text(stringResource(R.string.tsubaki_legado_preview_limit))
                    }
                    batchOpen -> {
                        BatchSearchContent()
                    }
                    selected != null -> {
                        TextButton(onClick = { active = null; resetSearch(); cachedBooks = null }, enabled = !busy) {
                            Text(stringResource(R.string.tsubaki_legado_back))
                        }
                        Text(selected.name, style = MaterialTheme.typography.titleMedium)
                        Row {
                            TextButton(enabled = !busy, onClick = {
                                task {
                                    val cache = onlineCache(selected)
                                    cachedBooks = withContext(Dispatchers.IO) { cache.inventory() }
                                }
                            }) { Text(stringResource(R.string.tsubaki_online_cached_books)) }
                            TextButton(enabled = !busy, onClick = {
                                maintenance = MaintenanceRequest(selected, Maintenance.CACHE)
                            }) { Text(stringResource(R.string.tsubaki_online_clear_cache)) }
                        }
                        cachedBooks?.let { inventory ->
                            val context = requireContext()
                            fun size(bytes: Long) = android.text.format.Formatter.formatFileSize(context, bytes)
                            Text(stringResource(R.string.tsubaki_online_offline_source_usage, size(inventory.sourceBytes)),
                                style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.tsubaki_online_offline_global_usage,
                                size(inventory.totalBytes), size(inventory.byteBudget),
                                inventory.totalFiles, inventory.fileBudget),
                                style = MaterialTheme.typography.bodySmall)
                            Text(stringResource(R.string.tsubaki_online_offline_inventory_notice),
                                style = MaterialTheme.typography.bodySmall)
                            if (inventory.books.isEmpty()) Text(stringResource(R.string.tsubaki_online_cache_empty))
                            inventory.books.take(100).forEach { cached ->
                                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    Text(cached.title, style = MaterialTheme.typography.titleSmall)
                                    Text(stringResource(R.string.tsubaki_online_offline_coverage,
                                        cached.cachedChapters, cached.totalChapters, cached.imageFiles, size(cached.bytes)),
                                        style = MaterialTheme.typography.bodySmall)
                                    TextButton(enabled = !busy && cached.cachedChapters > 0, onClick = {
                                        task {
                                            val current = withContext(Dispatchers.IO) {
                                                store.list().singleOrNull { it == selected && it.enabled && it.supportedSubset }
                                                    ?.takeIf { onlineCache(it).peekDirectory(cached.bookUrl) != null }
                                            } ?: error("Source or directory changed")
                                            val manager = parentFragmentManager
                                            if (OnlineLibraryNavigation.canOpenReader(manager)) {
                                                OnlineNovelReaderDialog.newInstance(current,
                                                    LegadoCssReader.Book(cached.title, cached.bookUrl), cachedOnly = true,
                                                    expectedSourceFingerprint = OnlineNovelShelfStore.fingerprint(current))
                                                    .showNow(manager, OnlineLibraryNavigation.READER_TAG)
                                            }
                                        }
                                    }) { Text(stringResource(R.string.tsubaki_online_offline_open)) }
                                }
                            }
                            if (inventory.books.size > 100) Text(stringResource(
                                R.string.tsubaki_online_offline_inventory_limit, inventory.books.size))
                        }
                        OutlinedTextField(
                            value = query, onValueChange = { query = it.take(256) }, enabled = !busy,
                            label = { Text(stringResource(R.string.tsubaki_legado_query)) },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        Button(onClick = {
                            val term = query.trim()
                            task {
                                val reader = httpReader(selected)
                                val incoming = reader.search(term)
                                searchPages = LegadoSearchPages.first(term, incoming,
                                    reader.hasDistinctNextSearchRequest(term, 1))
                                searchVisibleCount = 50
                            }
                        }, enabled = !busy && query.isNotBlank()) {
                            Text(stringResource(R.string.tsubaki_legado_search))
                        }
                        val pages = searchPages
                        if (pages != null) {
                            if (query.trim() != pages.query) Text(stringResource(R.string.tsubaki_online_discovery_previous),
                                style = MaterialTheme.typography.labelMedium)
                            Text(stringResource(R.string.tsubaki_online_search_summary,
                                pages.query, pages.page, pages.books.size),
                                style = MaterialTheme.typography.bodySmall)
                        }
                        pages?.books.orEmpty().take(searchVisibleCount).forEach { result ->
                            Surface(onClick = {
                                task {
                                    val directory = httpReader(selected).directory(result)
                                    chapters = directory.chapters
                                    onlineSeed = result
                                    book = directory.book
                                }
                            }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(result.title, style = MaterialTheme.typography.titleMedium)
                                    result.author?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                    result.lastChapter?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                                }
                            }
                        }
                        if (pages != null) {
                            if (pages.books.size > searchVisibleCount) {
                                TextButton(enabled = !busy, onClick = {
                                    searchVisibleCount = (searchVisibleCount + 50).coerceAtMost(pages.books.size)
                                }) { Text(stringResource(R.string.tsubaki_legado_show_more,
                                    pages.books.size - searchVisibleCount)) }
                            } else if (pages.canLoadMore) {
                                Button(enabled = !busy && query.trim() == pages.query, onClick = {
                                    task {
                                        val reader = httpReader(selected)
                                        val next = pages.page + 1
                                        val incoming = reader.search(pages.query, next)
                                        searchPages = pages.append(incoming,
                                            reader.hasDistinctNextSearchRequest(pages.query, next))
                                        searchVisibleCount = (searchVisibleCount + 50)
                                            .coerceAtMost(searchPages?.books?.size ?: 0)
                                    }
                                }) { Text(stringResource(R.string.tsubaki_online_search_next, pages.page + 1)) }
                            }
                            pages.stop?.let { reason ->
                                val label = when (reason) {
                                    LegadoSearchPages.Stop.EMPTY -> R.string.tsubaki_online_search_empty_page
                                    LegadoSearchPages.Stop.REPEATED -> R.string.tsubaki_online_search_repeated_page
                                    LegadoSearchPages.Stop.LIMIT -> R.string.tsubaki_online_search_limit
                                    LegadoSearchPages.Stop.SAME_REQUEST -> R.string.tsubaki_online_search_no_paging
                                }
                                Text(stringResource(label), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                    else -> {
                        Text(stringResource(R.string.tsubaki_legado_notice),
                            style = MaterialTheme.typography.bodySmall)
                        sourcePackSummary?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(enabled = !busy, onClick = { showOpds = !showOpds; if (showOpds) opdsSaved = OpdsProfiles.list(opdsPreferences) else clearOpdsSession() }) {
                            Text(stringResource(R.string.rc37_opds_title))
                        }
                        if (showOpds) {
                            Row {
                                TextButton(enabled = !busy && webDavMode, onClick = {
                                    webDavMode = false; clearOpdsSession(); opdsPage = null; opdsUrl = ""
                                    webDavHistory = emptyList(); opdsSaved = OpdsProfiles.list(opdsPreferences)
                                }) { Text("OPDS") }
                                TextButton(enabled = !busy && !webDavMode, onClick = {
                                    webDavMode = true; clearOpdsSession(); opdsPage = null; opdsUrl = ""
                                    webDavHistory = emptyList(); opdsSaved = OpdsProfiles.list(opdsPreferences)
                                }) { Text("WebDAV") }
                            }
                            Text(stringResource(if (webDavMode) R.string.rc37d_notice else R.string.rc37_opds_notice),
                                style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(
                                value = opdsUrl,
                                onValueChange = { opdsUrl = it; opdsPage = null; webDavHistory = emptyList(); clearOpdsSession() },
                                label = { Text(stringResource(R.string.rc37_opds_url)) },
                                singleLine = true,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Text(stringResource(R.string.rc37c_auth_notice), style = MaterialTheme.typography.bodySmall)
                            if (opdsAuthenticated) {
                                TextButton(enabled = !busy, onClick = { clearOpdsSession(); opdsPage = null }) {
                                    Text(stringResource(R.string.rc37c_logout))
                                }
                            } else {
                                OutlinedTextField(value = opdsUsername, onValueChange = { opdsUsername = it.take(256) },
                                    label = { Text(stringResource(R.string.rc37c_username)) }, enabled = !busy,
                                    singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(value = opdsPassword, onValueChange = { opdsPassword = it.take(1024) },
                                    label = { Text(stringResource(R.string.rc37c_password)) }, enabled = !busy,
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true, modifier = Modifier.fillMaxWidth())
                            }
                            if (opdsDownloading) {
                                val progress by opdsProgress.collectAsState()
                                Text(if (progress.second > 0) {
                                    stringResource(R.string.rc37c_progress_percent, (progress.first * 100 / progress.second).coerceIn(0L, 100L).toInt())
                                } else {
                                    stringResource(R.string.rc37c_progress_bytes, progress.first / 1024)
                                })
                                TextButton(onClick = { opdsDownloadCall.get()?.cancel(); taskJob?.cancel() }) {
                                    Text(stringResource(android.R.string.cancel))
                                }
                            }
                            Button(enabled = !busy && opdsUrl.isNotBlank(), onClick = { loadOpds(opdsUrl, login = true) }) {
                                Text(stringResource(R.string.rc37_opds_load))
                            }
                            TextButton(enabled = !busy && opdsUrl.isNotBlank(), onClick = {
                                task {
                                    OpdsProfiles.save(opdsPreferences, if (webDavMode) WebDavCatalog.directory(opdsUrl).toString() else opdsUrl)
                                    opdsSaved = OpdsProfiles.list(opdsPreferences)
                                }
                            }) { Text(stringResource(R.string.rc37b_save)) }
                            opdsSaved.forEach { endpoint ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TextButton(enabled = !busy, modifier = Modifier.weight(1f), onClick = { clearOpdsSession(); opdsUrl = endpoint; opdsPage = null; webDavHistory = emptyList() }) {
                                        Text(endpoint)
                                    }
                                    TextButton(enabled = !busy, onClick = {
                                        OpdsProfiles.remove(opdsPreferences, endpoint)
                                        opdsSaved = OpdsProfiles.list(opdsPreferences)
                                    }) { Text(stringResource(R.string.rc37b_remove)) }
                                }
                            }
                            opdsPendingImport?.let { (title, link) ->
                                AlertDialog(
                                    onDismissRequest = { opdsPendingImport = null },
                                    title = { Text(stringResource(R.string.rc37b_import)) },
                                    text = { Text(stringResource(R.string.rc37b_confirm, title)) },
                                    confirmButton = {
                                        TextButton(onClick = { opdsPendingImport = null; importOpds(title, link) }) {
                                            Text(stringResource(android.R.string.ok))
                                        }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { opdsPendingImport = null }) {
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    },
                                )
                            }
                            if (webDavMode && webDavHistory.isNotEmpty()) {
                                TextButton(enabled = !busy, onClick = { loadOpds(webDavHistory.last(), back = true) }) {
                                    Text(stringResource(R.string.rc37d_parent))
                                }
                            }
                            opdsPage?.let { page ->
                                Text(page.title, style = MaterialTheme.typography.titleMedium)
                                if (page.entries.isEmpty()) Text(stringResource(R.string.rc37_opds_empty))
                                page.entries.take(opdsVisible).forEach { entry ->
                                    Text(entry.title, style = MaterialTheme.typography.titleSmall)
                                    if (entry.author.isNotBlank()) Text(entry.author, style = MaterialTheme.typography.bodySmall)
                                    entry.navigation?.let { nav ->
                                        TextButton(enabled = !busy, onClick = { loadOpds(nav.url, child = webDavMode) }) {
                                            Text(stringResource(R.string.rc37_opds_browse))
                                        }
                                    }
                                    entry.acquisitions.forEach { link ->
                                        if (OpdsDownload.extension(opdsUrl, link) != null) {
                                            TextButton(enabled = !busy, onClick = { opdsPendingImport = entry.title to link }) {
                                                Text(stringResource(R.string.rc37b_import))
                                            }
                                        }
                                        if (!webDavMode) TextButton(enabled = !busy, onClick = { openExternalSite(link.url) }) {
                                            Text(stringResource(R.string.rc37_opds_open, link.title.ifBlank { link.type.ifBlank { "HTTPS" } }))
                                        }
                                    }
                                }
                                if (page.entries.size > opdsVisible) {
                                    TextButton(enabled = !busy, onClick = { opdsVisible += 30 }) {
                                        Text(stringResource(R.string.rc37_opds_more))
                                    }
                                }
                                page.next?.let { next ->
                                    TextButton(enabled = !busy, onClick = { loadOpds(next.url) }) {
                                        Text(stringResource(R.string.rc37_opds_next))
                                    }
                                }
                            }
                        }
                        TextButton(enabled = !busy, onClick = { showWorkshop = !showWorkshop }) {
                            Text(stringResource(R.string.rc41a_title))
                        }
                        if (showWorkshop) WorkshopContent()
                        TextButton(enabled = !busy, onClick = { showMangaWorkshop = !showMangaWorkshop }) {
                            Text(stringResource(R.string.rc41e1_title))
                        }
                        if (showMangaWorkshop) MangaWorkshopContent()
                        if (integratedMangaAllowed()) {
                            TextButton(enabled = !busy, onClick = { showJsonMangaRegistry = !showJsonMangaRegistry }) {
                                Text(stringResource(R.string.rc54k_json_title))
                            }
                            if (showJsonMangaRegistry) JsonMangaRegistryContent()
                        }
                        TextButton(enabled = !busy, onClick = {
                            showMangaRegistry = !showMangaRegistry; registeredManga = null
                        }) { Text(stringResource(R.string.rc41e3_registry)) }
                        if (showMangaRegistry) {
                            val entry = registeredManga
                            if (entry == null) MangaRegistryContent()
                            else {
                                TextButton(enabled = !busy, onClick = { registeredManga = null }) {
                                    Text(stringResource(R.string.tsubaki_legado_back))
                                }
                                androidx.compose.runtime.key(entry.id) { MangaWorkshopContent(entry) }
                            }
                        }
                        TextButton(enabled = !busy, onClick = {
                            showComicOfflineLibrary = !showComicOfflineLibrary
                            if (!showComicOfflineLibrary) selectedOfflineComic = null
                        }) { Text(stringResource(R.string.rc43k_offline_library)) }
                        if (showComicOfflineLibrary) {
                            ComicOfflineLibraryContent(
                                onRecordsChanged = { offlineComicRecords = it },
                                onOpen = { selectedOfflineComic = it },
                            )
                            selectedOfflineComic?.let { record ->
                                ComicOfflineReaderContent(
                                    record = record,
                                    records = offlineComicRecords,
                                    onRecordChange = { selectedOfflineComic = it },
                                    onClose = { page ->
                                        selectedOfflineComic = null
                                        lifecycleScope.launch {
                                            offlineComicRecords = withContext(Dispatchers.IO) {
                                                comicOfflineChapterStore.checkpointOfflinePage(record.id, page)
                                                comicOfflineChapterStore.listChapters()
                                            }
                                        }
                                    },
                                )
                            }
                        }
                        TextButton(enabled = !busy, onClick = {
                            showExternalSites = !showExternalSites
                        }) {
                            Text(if (showExternalSites) {
                                stringResource(R.string.tsubaki_legado_external_hide)
                            } else {
                                stringResource(R.string.tsubaki_legado_external_show, ExternalNovelSourceCatalog.sites.size)
                            })
                        }
                        if (showExternalSites) {
                            Text(stringResource(R.string.tsubaki_legado_external_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            ExternalNovelSourceCatalog.sites.forEach { site ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(site.name)
                                        Text(site.url, style = MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(enabled = !busy, onClick = { openExternalSite(site.url) }) {
                                        Text(stringResource(R.string.tsubaki_legado_open_site))
                                    }
                                }
                            }
                        }
                        Button(onClick = { picker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                            enabled = !busy) {
                            Text(stringResource(R.string.tsubaki_legado_import))
                        }
                        TextButton(enabled = !busy, onClick = {
                            val manager = parentFragmentManager
                            if (OnlineLibraryNavigation.canOpenReader(manager)) {
                                if (manager.fragments.any { it is OnlineNovelShelfDialog }) dismiss()
                                else OnlineLibraryNavigation.openShelf(manager)
                            }
                        }) { Text(stringResource(R.string.tsubaki_online_shelf)) }
                        TextButton(enabled = !busy, onClick = {
                            OnlineLibraryNavigation.openOffline(parentFragmentManager)
                        }) { Text(stringResource(R.string.tsubaki_online_offline_library)) }
                        Button(enabled = !busy && sources.any { it.enabled && it.supportedSubset },
                            onClick = {
                                batchOpen = true
                                batchSelection = emptySet()
                                batchResult = null
                                batchSourceCount = 50
                                batchSourceQuery = ""
                                batchVisibleCount = 50
                            }) { Text(stringResource(R.string.tsubaki_online_batch_open)) }
                        if (pending.isNotEmpty()) {
                            Text(stringResource(R.string.tsubaki_legado_review, pending.size))
                            val compatiblePending = pending.count { it.supportedSubset }
                            val deferredPending = pending.size - compatiblePending
                            Text(stringResource(R.string.tsubaki_legado_batch_summary,
                                compatiblePending, deferredPending))
                            val mangaCandidates = pending.count { LegadoMediaClassification.isMangaCandidate(it.original) }
                            if (mangaCandidates > 0) {
                                Text(stringResource(R.string.tsubaki_legado_manga_import_notice, mangaCandidates))
                            }
                            TextButton(enabled = !busy, onClick = {
                                val reviewed = pending.toList()
                                task {
                                    val result = withContext(Dispatchers.IO) { store.saveAll(reviewed) }
                                    sources = withContext(Dispatchers.IO) { store.list() }
                                    pending = emptyList()
                                    pendingVisibleCount = 100
                                    message = getString(R.string.tsubaki_legado_batch_result,
                                        result.saved, result.disabled, result.duplicatesSkipped)
                                }
                            }) {
                                Text(stringResource(R.string.tsubaki_legado_save_all, pending.size))
                            }
                            pending.take(pendingVisibleCount).forEach { candidate ->
                                Surface(shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surface,
                                    modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(12.dp)) {
                                        Text(candidate.name.ifBlank { candidate.url })
                                        Text(candidate.url, style = MaterialTheme.typography.bodySmall)
                                        if (candidate.inactiveFeatures.isNotEmpty()) {
                                            Text(stringResource(R.string.rc27_inactive_source_features,
                                                candidate.inactiveFeatures.joinToString(", ")),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (candidate.supportedSubset) {
                                            TextButton(enabled = !busy, onClick = {
                                                task {
                                                    sources = withContext(Dispatchers.IO) {
                                                        store.save(candidate)
                                                        store.list()
                                                    }
                                                    pending = pending.filterNot { it === candidate }
                                                }
                                            }) { Text(stringResource(R.string.tsubaki_legado_save)) }
                                        } else {
                                            Text(candidate.issues.joinToString("\n").take(1000),
                                                color = MaterialTheme.colorScheme.error,
                                                style = MaterialTheme.typography.bodySmall)
                                            TextButton(enabled = !busy, onClick = {
                                                task {
                                                    withContext(Dispatchers.IO) { store.saveForLater(candidate) }
                                                    sources = withContext(Dispatchers.IO) { store.list() }
                                                    pending = pending.filterNot { it === candidate }
                                                }
                                            }) {
                                                Text(stringResource(R.string.tsubaki_legado_save_disabled))
                                            }
                                        }
                                    }
                                }
                            }
                            if (pending.size > pendingVisibleCount) {
                                TextButton(onClick = {
                                    pendingVisibleCount = (pendingVisibleCount + 100).coerceAtMost(pending.size)
                                }, enabled = !busy) {
                                    Text(stringResource(R.string.tsubaki_legado_show_more, pending.size - pendingVisibleCount))
                                }
                            }
                            TextButton(onClick = { pending = emptyList(); pendingVisibleCount = 100 }, enabled = !busy) {
                                Text(stringResource(R.string.tsubaki_legado_clear))
                            }
                        }
                        Text(stringResource(R.string.tsubaki_legado_saved, sources.size),
                            modifier = Modifier.semantics { heading() })
                        TextButton(enabled = !busy, onClick = ::reloadSources) {
                            Text(stringResource(R.string.tsubaki_online_discovery_reload))
                        }
                        OutlinedTextField(value = sourceQuery, onValueChange = {
                            sourceQuery = it.take(128); savedVisibleCount = 100
                        }, enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.tsubaki_online_source_filter)) })
                        val statuses = listOf(
                            LegadoSourceDiscovery.Status.ALL to R.string.tsubaki_online_source_all,
                            LegadoSourceDiscovery.Status.READY to R.string.tsubaki_online_source_ready,
                            LegadoSourceDiscovery.Status.DISABLED to R.string.tsubaki_online_source_disabled,
                            LegadoSourceDiscovery.Status.UNSUPPORTED to R.string.tsubaki_online_source_unsupported,
                            LegadoSourceDiscovery.Status.MANGA_REVIEW to R.string.tsubaki_legado_manga_review,
                        )
                        var statusMenu by remember { mutableStateOf(false) }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Box {
                                TextButton(enabled = !busy, onClick = { statusMenu = true }) {
                                    Text(stringResource(statuses.first { it.first == sourceStatus }.second))
                                }
                                DropdownMenu(expanded = statusMenu, onDismissRequest = { statusMenu = false }) {
                                    statuses.forEach { (status, label) ->
                                        DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                                            statusMenu = false; sourceStatus = status; savedVisibleCount = 100
                                        })
                                    }
                                }
                            }
                            if (sourceQuery.isNotEmpty() || sourceStatus != LegadoSourceDiscovery.Status.ALL) {
                                TextButton(enabled = !busy, onClick = {
                                    sourceQuery = ""; sourceStatus = LegadoSourceDiscovery.Status.ALL; savedVisibleCount = 100
                                }) { Text(stringResource(R.string.tsubaki_online_source_reset)) }
                            }
                        }
                        TextButton(enabled = !busy && sources.isNotEmpty(), onClick = {
                            task {
                                mangaBatchReview = withContext(Dispatchers.IO) {
                                    MangaBatchConversionReview.inspect(store.list())
                                }
                            }
                        }) { Text(stringResource(R.string.rc55f_audit)) }
                        val matching = remember(sources, sourceQuery, sourceStatus) {
                            LegadoSourceDiscovery.select(sources, sourceQuery, sourceStatus)
                        }
                        Text(stringResource(R.string.tsubaki_online_source_count, matching.size, sources.size))
                        if (matching.isEmpty()) Text(stringResource(R.string.tsubaki_online_source_no_matches))
                        matching.take(savedVisibleCount).forEach { source ->
                            Surface(shape = MaterialTheme.shapes.medium,
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(12.dp)) {
                                    Text(source.name, style = MaterialTheme.typography.titleMedium)
                                    Text(source.url, style = MaterialTheme.typography.bodySmall)
                                    val group = LegadoSourceDiscovery.group(source)
                                    if (group.isNotBlank()) Text(group, style = MaterialTheme.typography.bodySmall)
                                    Text(stringResource(when {
                                        LegadoMediaClassification.isMangaCandidate(source.original) -> R.string.tsubaki_legado_manga_review
                                        !source.supportedSubset -> R.string.tsubaki_online_source_unsupported
                                        !source.enabled -> R.string.tsubaki_online_source_disabled
                                        else -> R.string.tsubaki_online_source_ready
                                    }), style = MaterialTheme.typography.labelSmall)
                                    if (source.inactiveFeatures.isNotEmpty()) {
                                        Text(stringResource(R.string.rc27_inactive_source_features,
                                            source.inactiveFeatures.joinToString(", ")),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (LegadoMediaClassification.isMangaCandidate(source.original)) {
                                            TextButton(enabled = !busy, onClick = { mangaConversionReview = source }) {
                                                Text(stringResource(R.string.rc55d_convert))
                                            }
                                        }
                                        TextButton(enabled = !busy && source.enabled && source.supportedSubset,
                                            onClick = { active = source; resetSearch(); cachedBooks = null }) {
                                            Text(stringResource(R.string.tsubaki_legado_search))
                                        }
                                        TextButton(enabled = !busy, onClick = {
                                            maintenance = MaintenanceRequest(source, Maintenance.CACHE_AND_COOKIES)
                                        }) { Text(stringResource(R.string.tsubaki_legado_cookies_clear)) }
                                        TextButton(enabled = !busy, onClick = {
                                            maintenance = MaintenanceRequest(source, Maintenance.REMOVE)
                                        }) { Text(stringResource(R.string.tsubaki_legado_remove)) }
                                    }
                                }
                            }
                        }
                        if (matching.size > savedVisibleCount) {
                            TextButton(onClick = {
                                savedVisibleCount = (savedVisibleCount + 100).coerceAtMost(matching.size)
                            }, enabled = !busy) {
                                Text(stringResource(R.string.tsubaki_legado_show_more, matching.size - savedVisibleCount))
                            }
                        }
                    }
                }
            }
        }
        mangaBatchReview?.let { rows ->
            androidx.compose.runtime.key(rows) { MangaBatchReviewContent(rows) }
        }
        mangaConversionReview?.let { source ->
            androidx.compose.runtime.key(source) { MangaConversionReview(source) }
        }
        if (cacheBatchOpen) {
            val range = OnlineNovelCacheBatch.range(cacheStart.toIntOrNull() ?: 0,
                cacheEnd.toIntOrNull() ?: 0, chapters.size)
            AlertDialog(
                onDismissRequest = { if (!busy) cacheBatchOpen = false },
                title = { Text(stringResource(R.string.tsubaki_online_cache_batch_open)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.tsubaki_online_cache_batch_notice))
                        OutlinedTextField(value = cacheStart, onValueChange = {
                            cacheStart = it.filter(Char::isDigit).take(5)
                            cacheBatchProgress = null
                            cacheBatchReport = null
                        }, enabled = !busy, singleLine = true,
                            label = { Text(stringResource(R.string.tsubaki_online_cache_batch_start)) })
                        OutlinedTextField(value = cacheEnd, onValueChange = {
                            cacheEnd = it.filter(Char::isDigit).take(5)
                            cacheBatchProgress = null
                            cacheBatchReport = null
                        }, enabled = !busy, singleLine = true,
                            label = { Text(stringResource(R.string.tsubaki_online_cache_batch_end)) })
                        if (range == null) Text(stringResource(R.string.tsubaki_online_cache_batch_invalid,
                            chapters.size, OnlineNovelCacheBatch.MAX_CHAPTERS))
                        cacheBatchProgress?.let { p ->
                            Text(stringResource(R.string.tsubaki_online_cache_batch_progress,
                                p.processed, p.total, p.written, p.reused, p.failed),
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        }
                        cacheBatchReport?.let { report ->
                            Text(stringResource(R.string.tsubaki_online_cache_batch_retained,
                                report.retained, report.progress.total))
                            if (report.stopped) Text(stringResource(R.string.tsubaki_online_cache_batch_stopped))
                            if (!report.directoryRetained) Text(stringResource(R.string.tsubaki_online_cache_batch_no_directory))
                            if (report.missingUrls.isNotEmpty()) {
                                TextButton(enabled = !busy, onClick = { startCacheBatchUrls(report.missingUrls) }) {
                                    Text(stringResource(R.string.rc31_retry_missing, report.missingUrls.size))
                                }
                            }
                        }
                        message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                },
                confirmButton = {
                    if (cacheBatchRunning) {
                        TextButton(enabled = !cacheBatchStop, onClick = { cacheBatchStop = true }) {
                            Text(stringResource(R.string.tsubaki_online_cache_batch_stop))
                        }
                    } else {
                        TextButton(enabled = !busy && range != null, onClick = {
                            range?.let(::startCacheBatch)
                        }) { Text(stringResource(R.string.tsubaki_online_cache_batch_run)) }
                    }
                },
                dismissButton = {
                    TextButton(enabled = !busy, onClick = { cacheBatchOpen = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }
        maintenance?.let { request ->
            AlertDialog(
                onDismissRequest = { if (!busy) maintenance = null },
                title = { Text(stringResource(when (request.action) {
                    Maintenance.CACHE -> R.string.tsubaki_online_clear_cache
                    Maintenance.CACHE_AND_COOKIES -> R.string.tsubaki_legado_cookies_clear
                    Maintenance.REMOVE -> R.string.tsubaki_legado_remove
                })) },
                text = {
                    Column {
                        Text(request.source.name)
                        Text(stringResource(when (request.action) {
                            Maintenance.CACHE -> R.string.tsubaki_online_discovery_confirm_cache
                            Maintenance.CACHE_AND_COOKIES -> R.string.tsubaki_online_discovery_confirm_cookies
                            Maintenance.REMOVE -> R.string.tsubaki_online_discovery_confirm_remove
                        }))
                    }
                },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = { performMaintenance(request) }) {
                        Text(stringResource(android.R.string.ok))
                    }
                },
                dismissButton = {
                    TextButton(enabled = !busy, onClick = { maintenance = null }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }
    }

    @Composable
    private fun WorkshopField(value: String, label: Int, limit: Int, onChange: (String) -> Unit) {
        OutlinedTextField(value = value, onValueChange = { onChange(it.take(limit)) },
            label = { Text(stringResource(label)) }, enabled = !busy, singleLine = true,
            modifier = Modifier.fillMaxWidth())
    }

    private fun integratedMangaAllowed(): Boolean =
        !settings.isNsfwContentDisabled && !settings.isIncognitoModeEnabled(false)

    @Composable
    private fun MangaIntegratedContent() {
        val searchMode = arguments?.getString(ARG_MANGA_MODE) == "search"
        var query by remember { mutableStateOf(arguments?.getString(ARG_MANGA_QUERY).orEmpty()) }
        var entries by remember { mutableStateOf<List<MangaWorkshopRegistry.Entry>>(emptyList()) }
        var shelf by remember { mutableStateOf<List<MangaWorkshopRegistry.ShelfRow>>(emptyList()) }
        var descriptors by remember { mutableStateOf<List<ComicSourceDescriptor>>(emptyList()) }
        var engine by remember { mutableStateOf<ComicSourceEngine?>(null) }
        var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
        var sections by remember { mutableStateOf<List<ComicSourcePageResult>>(emptyList()) }
        var target by remember { mutableStateOf<MangaWorkshopBatch.Hit?>(null) }
        var jsonTarget by remember { mutableStateOf<ComicWork?>(null) }
        var dumanwuTarget by remember { mutableStateOf<ComicWork?>(null) }
        var shenshiTarget by remember { mutableStateOf<ComicWork?>(null) }
        var jsonEntries by remember { mutableStateOf<List<MangaJsonRegistry.Entry>>(emptyList()) }
        var jsonShelf by remember { mutableStateOf<List<MangaJsonRegistry.ShelfRow>>(emptyList()) }
        var confirm by remember { mutableStateOf(false) }
        var healthConfirm by remember { mutableStateOf(false) }
        var healthReports by remember { mutableStateOf<List<ComicSourceHealthReport>>(emptyList()) }
        var reload by remember { mutableIntStateOf(0) }
        var error by remember { mutableStateOf(false) }
        var dumanwuEnabled by remember { mutableStateOf(comicSourceRegistry.isDumanwuEnabled()) }
        var dumanwuBaseUrl by remember { mutableStateOf(comicSourceRegistry.getDumanwuBaseUrl()) }
        var dumanwuEnableConfirm by remember { mutableStateOf(false) }
        var dumanwuConfigOpen by remember { mutableStateOf(false) }
        var dumanwuConfigError by remember { mutableStateOf(false) }
        var shenshiEnabled by remember { mutableStateOf(comicSourceRegistry.isShenshiEnabled()) }
        var shenshiBaseUrl by remember { mutableStateOf(comicSourceRegistry.getShenshiBaseUrl()) }
        var shenshiEnableConfirm by remember { mutableStateOf(false) }
        var shenshiConfigOpen by remember { mutableStateOf(false) }
        var shenshiConfigError by remember { mutableStateOf(false) }
        var zaiMangaV4Target by remember { mutableStateOf<ComicWork?>(null) }
        var zaiMangaV4Enabled by remember { mutableStateOf(comicSourceRegistry.isZaiMangaV4Enabled()) }
        var zaiMangaV4EnableConfirm by remember { mutableStateOf(false) }
        var zaiMangaV4TokenDialog by remember { mutableStateOf(false) }
        var zaiMangaV4Token by remember { mutableStateOf("") }
        val customSourcesAllowed = integratedMangaAllowed()
        val allowed = !settings.isIncognitoModeEnabled(false) && (searchMode || customSourcesAllowed)
        LaunchedEffect(reload, allowed, customSourcesAllowed, jsonMangaRevision) {
            jsonTarget = null
            dumanwuTarget = null
            shenshiTarget = null
            zaiMangaV4Target = null
            zaiMangaV4EnableConfirm = false
            zaiMangaV4TokenDialog = false
            dumanwuEnableConfirm = false
            shenshiEnableConfirm = false
            shenshiConfigOpen = false
            shenshiConfigError = false
            dumanwuConfigOpen = false
            dumanwuConfigError = false
            jsonEntries = emptyList()
            jsonShelf = emptyList()
            entries = emptyList()
            shelf = emptyList()
            descriptors = emptyList()
            engine = null
            sections = emptyList()
            selected = emptySet()
            confirm = false
            healthConfirm = false
            healthReports = emptyList()
            message = null
            if (allowed) try {
                // The unified registry combines active Mihon manga sources with registered CSS rules.
                val loadedEngine = withContext(Dispatchers.Default) {
                    comicSourceRegistry.createEngine(::integratedMangaAllowed, includeJson = true)
                }
                if (customSourcesAllowed) {
                    jsonEntries = withContext(Dispatchers.IO) { jsonMangaRegistry.list() }
                    jsonShelf = withContext(Dispatchers.IO) { jsonMangaRegistry.shelf() }
                }
                val data = withContext(Dispatchers.IO) { mangaRegistry.list() to mangaRegistry.shelf() }
                engine = loadedEngine
                descriptors = loadedEngine.sources().sortedBy { it.name.lowercase() }
                dumanwuEnabled = comicSourceRegistry.isDumanwuEnabled()
                dumanwuBaseUrl = comicSourceRegistry.getDumanwuBaseUrl()
                shenshiEnabled = comicSourceRegistry.isShenshiEnabled()
                shenshiBaseUrl = comicSourceRegistry.getShenshiBaseUrl()
                zaiMangaV4Enabled = comicSourceRegistry.isZaiMangaV4Enabled()
                entries = data.first
                shelf = data.second
                error = false
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
        }
        ExpressiveDialogCard(icon = null,
            title = stringResource(if (searchMode) R.string.rc41e6_search else R.string.rc41e6_shelf),
            cornerAction = DialogCornerAction(icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel), onClick = ::dismiss)) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!allowed) {
                    Text(stringResource(R.string.rc41e6_restricted))
                } else {
                    if (busy) Text(stringResource(R.string.tsubaki_legado_loading))
                    if (error) Text(stringResource(R.string.rc41e3_storage_error), color = MaterialTheme.colorScheme.error)
                    message?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (customSourcesAllowed) {
                        TextButton(enabled = !busy, onClick = { showJsonMangaRegistry = !showJsonMangaRegistry }) {
                            Text(stringResource(R.string.rc54k_json_title))
                        }
                        if (showJsonMangaRegistry) JsonMangaRegistryContent()
                        TextButton(enabled = !busy, onClick = {
                            showComicOfflineLibrary = !showComicOfflineLibrary
                            if (!showComicOfflineLibrary) selectedOfflineComic = null
                        }) { Text(stringResource(R.string.rc43k_offline_library)) }
                        if (showComicOfflineLibrary) {
                            ComicOfflineLibraryContent(
                                onRecordsChanged = { offlineComicRecords = it },
                                onOpen = { selectedOfflineComic = it },
                            )
                            selectedOfflineComic?.let { record ->
                                ComicOfflineReaderContent(
                                    record = record,
                                    records = offlineComicRecords,
                                    onRecordChange = { selectedOfflineComic = it },
                                    onClose = { page ->
                                        selectedOfflineComic = null
                                        lifecycleScope.launch {
                                            offlineComicRecords = withContext(Dispatchers.IO) {
                                                comicOfflineChapterStore.checkpointOfflinePage(record.id, page)
                                                comicOfflineChapterStore.listChapters()
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                    val opened = target
                    val jsonWork = jsonTarget
                    val dumanwuWork = dumanwuTarget
                    val shenshiWork = shenshiTarget
                    val zaiMangaV4Work = zaiMangaV4Target
                    if (zaiMangaV4Work != null && customSourcesAllowed) {
                        TextButton(enabled = !busy, onClick = { zaiMangaV4Target = null; reload++ }) {
                            Text(stringResource(R.string.tsubaki_legado_back))
                        }
                        val activeEngine = engine
                        if (activeEngine != null && zaiMangaV4Enabled &&
                            descriptors.any { it.id == ZAI_MANGA_V4_SOURCE_ID && it.enabled }) {
                            androidx.compose.runtime.key(zaiMangaV4Work.sourceId, zaiMangaV4Work.url) {
                                ZaiMangaV4WorkContent(zaiMangaV4Work, activeEngine)
                            }
                        } else Text(stringResource(R.string.rc42e_stale_result))
                    } else if (dumanwuWork != null && customSourcesAllowed) {
                        TextButton(enabled = !busy, onClick = { dumanwuTarget = null; reload++ }) {
                            Text(stringResource(R.string.tsubaki_legado_back))
                        }
                        val activeEngine = engine
                        if (activeEngine != null && dumanwuEnabled &&
                            descriptors.any { it.id == DUMANWU_SOURCE_ID && it.enabled }) {
                            androidx.compose.runtime.key(dumanwuWork.sourceId, dumanwuWork.url) {
                                DumanwuWorkContent(dumanwuWork, activeEngine)
                            }
                        } else Text(stringResource(R.string.rc42e_stale_result))
                    } else if (shenshiWork != null && customSourcesAllowed) {
                        TextButton(enabled = !busy, onClick = { shenshiTarget = null; reload++ }) {
                            Text(stringResource(R.string.tsubaki_legado_back))
                        }
                        val activeEngine = engine
                        if (activeEngine != null && shenshiEnabled &&
                            descriptors.any { it.id == SHENSHI_SOURCE_ID && it.enabled }) {
                            androidx.compose.runtime.key(shenshiWork.sourceId, shenshiWork.url) {
                                ShenshiWorkContent(shenshiWork, activeEngine)
                            }
                        } else Text(stringResource(R.string.rc42e_stale_result))
                    } else if (jsonWork != null && customSourcesAllowed) {
                        TextButton(enabled = !busy, onClick = { jsonTarget = null; reload++ }) {
                            Text(stringResource(R.string.tsubaki_legado_back))
                        }
                        val jsonEntry = jsonEntries.firstOrNull { it.sourceId == jsonWork.sourceId && it.enabled }
                        val activeEngine = engine
                        if (jsonEntry != null && activeEngine != null) {
                            androidx.compose.runtime.key(jsonEntry.id, jsonWork.url) {
                                JsonMangaWorkContent(jsonEntry, jsonWork, activeEngine)
                            }
                        } else Text(stringResource(R.string.rc42e_stale_result))
                    } else if (opened != null) {
                        TextButton(enabled = !busy, onClick = { target = null; reload++ }) {
                            Text(stringResource(R.string.tsubaki_legado_back))
                        }
                        androidx.compose.runtime.key(opened.entry.id, opened.item.url) {
                            MangaWorkshopContent(opened.entry, query, opened.item)
                        }
                    } else {
                        TextButton(enabled = !busy, onClick = { reload++ }) { Text(stringResource(R.string.rc41e3_refresh)) }
                        if (searchMode) {
                            Text(stringResource(R.string.rc42e_notice), style = MaterialTheme.typography.bodySmall)
                            if (!customSourcesAllowed) {
                                Text(
                                    stringResource(R.string.rc42e_custom_filtered),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            WorkshopField(query, R.string.rc41d3_query, 256) {
                                query = it
                                sections = emptyList()
                                healthReports = emptyList()
                            }
                            val eligible = descriptors.filter { ComicSourceCapability.SEARCH in it.capabilities }
                            if (eligible.none { it.enabled }) Text(stringResource(R.string.rc41e6_no_enabled))
                            eligible.forEach { source ->
                                val checked = source.id in selected
                                val kindLabel = stringResource(
                                    when (source.kind) {
                                        ComicSourceKind.MIHON_EXTENSION -> R.string.rc42e_source_mihon
                                        ComicSourceKind.CUSTOM_JSON -> R.string.rc54k_json_title
                                        ComicSourceKind.LEGADO_RULE -> R.string.rc56m_dumanwu_kind
                                        ComicSourceKind.KOTATSU_PARSER -> R.string.rc58v_zaimanhua_v4_kind
                                        else -> R.string.rc42e_source_custom
                                    },
                                )
                                val languageLabel = source.language?.takeIf { it.isNotBlank() }?.uppercase()
                                val trustLabel = if ((source.id == DUMANWU_SOURCE_ID || source.id == SHENSHI_SOURCE_ID ||
                                    source.id == ZAI_MANGA_V4_SOURCE_ID) &&
                                    source.trust == org.koitharu.kotatsu.comic.source.ComicSourceTrust.UNVERIFIED) {
                                    stringResource(R.string.rc56m_dumanwu_unverified)
                                } else {
                                    null
                                }
                                val disabledLabel = if (!source.enabled) {
                                    stringResource(R.string.rc41e6_disabled)
                                } else {
                                    null
                                }
                                val subtitle = listOfNotNull(kindLabel, languageLabel, trustLabel, disabledLabel)
                                    .joinToString(" · ")
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = checked,
                                        enabled = !busy && source.enabled &&
                                            (checked || selected.size < MAX_SELECTED_COMIC_SOURCES),
                                        onCheckedChange = { isChecked ->
                                            selected = if (isChecked) selected + source.id else selected - source.id
                                            sections = emptyList()
                                            healthReports = emptyList()
                                        },
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(source.name, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (source.id == DUMANWU_SOURCE_ID) {
                                        TextButton(
                                            enabled = !busy && customSourcesAllowed,
                                            onClick = { dumanwuConfigOpen = true },
                                        ) { Text(stringResource(R.string.rc56m_dumanwu_address)) }
                                        Switch(
                                            checked = dumanwuEnabled,
                                            enabled = !busy && customSourcesAllowed,
                                            onCheckedChange = { enabled ->
                                                if (enabled) {
                                                    dumanwuEnableConfirm = true
                                                } else {
                                                    comicSourceRegistry.setDumanwuEnabled(false)
                                                    dumanwuEnabled = false
                                                    selected = selected - source.id
                                                    sections = emptyList()
                                                    reload++
                                                }
                                            },
                                        )
                                    } else if (source.id == SHENSHI_SOURCE_ID) {
                                        TextButton(
                                            enabled = !busy && customSourcesAllowed,
                                            onClick = { shenshiConfigOpen = true },
                                        ) { Text(stringResource(R.string.rc57s_shenshi_address)) }
                                        Switch(
                                            checked = shenshiEnabled,
                                            enabled = !busy && customSourcesAllowed,
                                            onCheckedChange = { enabled ->
                                                if (enabled) {
                                                    shenshiEnableConfirm = true
                                                } else {
                                                    comicSourceRegistry.setShenshiEnabled(false)
                                                    shenshiEnabled = false
                                                    selected = selected - source.id
                                                    sections = emptyList()
                                                    reload++
                                                }
                                            },
                                        )
                                    } else if (source.id == ZAI_MANGA_V4_SOURCE_ID) {
                                        TextButton(
                                            enabled = !busy && customSourcesAllowed,
                                            onClick = {
                                                zaiMangaV4Token = comicSourceRegistry.readZaiMangaV4Token().orEmpty()
                                                zaiMangaV4TokenDialog = true
                                            },
                                        ) { Text(stringResource(R.string.rc58v_zaimanhua_v4_token)) }
                                        Switch(
                                            checked = zaiMangaV4Enabled,
                                            enabled = !busy && customSourcesAllowed,
                                            onCheckedChange = { enabled ->
                                                if (enabled) {
                                                    zaiMangaV4EnableConfirm = true
                                                } else {
                                                    comicSourceRegistry.setZaiMangaV4Enabled(false)
                                                    zaiMangaV4Enabled = false
                                                    selected = selected - source.id
                                                    sections = emptyList()
                                                    reload++
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            if (dumanwuConfigOpen) {
                                AlertDialog(
                                    onDismissRequest = { dumanwuConfigOpen = false },
                                    title = { Text(stringResource(R.string.rc56m_dumanwu_address_title)) },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(stringResource(R.string.rc56m_dumanwu_address_notice))
                                            OutlinedTextField(
                                                value = dumanwuBaseUrl,
                                                onValueChange = { dumanwuBaseUrl = it; dumanwuConfigError = false },
                                                singleLine = true,
                                                label = { Text(stringResource(R.string.rc56m_dumanwu_address)) },
                                            )
                                            if (dumanwuConfigError) {
                                                Text(
                                                    stringResource(R.string.rc56m_dumanwu_address_invalid),
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                    },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            val saved = runCatching {
                                                comicSourceRegistry.setDumanwuBaseUrl(dumanwuBaseUrl)
                                            }.isSuccess
                                            if (saved) {
                                                dumanwuBaseUrl = comicSourceRegistry.getDumanwuBaseUrl()
                                                dumanwuConfigOpen = false
                                                reload++
                                            } else {
                                                dumanwuConfigError = true
                                            }
                                        }) { Text(stringResource(android.R.string.ok)) }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { dumanwuConfigOpen = false }) {
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    },
                                )
                            }
                            if (dumanwuEnableConfirm) {
                                AlertDialog(
                                    onDismissRequest = { dumanwuEnableConfirm = false },
                                    title = { Text(stringResource(R.string.rc56m_dumanwu_enable_title)) },
                                    text = { Text(stringResource(R.string.rc56m_dumanwu_enable_confirm, dumanwuBaseUrl)) },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            dumanwuEnableConfirm = false
                                            comicSourceRegistry.setDumanwuEnabled(true)
                                            dumanwuEnabled = true
                                            reload++
                                        }) { Text(stringResource(android.R.string.ok)) }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { dumanwuEnableConfirm = false }) {
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    },
                                )
                            }
                            if (shenshiConfigOpen) {
                                AlertDialog(
                                    onDismissRequest = { shenshiConfigOpen = false },
                                    title = { Text(stringResource(R.string.rc57s_shenshi_address_title)) },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(stringResource(R.string.rc57s_shenshi_address_notice))
                                            OutlinedTextField(
                                                value = shenshiBaseUrl,
                                                onValueChange = { shenshiBaseUrl = it; shenshiConfigError = false },
                                                singleLine = true,
                                                label = { Text(stringResource(R.string.rc57s_shenshi_address)) },
                                            )
                                            if (shenshiConfigError) {
                                                Text(
                                                    stringResource(R.string.rc57s_shenshi_address_invalid),
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            }
                                        }
                                    },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            val saved = runCatching {
                                                comicSourceRegistry.setShenshiBaseUrl(shenshiBaseUrl)
                                            }.isSuccess
                                            if (saved) {
                                                shenshiBaseUrl = comicSourceRegistry.getShenshiBaseUrl()
                                                shenshiConfigOpen = false
                                                reload++
                                            } else {
                                                shenshiConfigError = true
                                            }
                                        }) { Text(stringResource(android.R.string.ok)) }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { shenshiConfigOpen = false }) {
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    },
                                )
                            }
                            if (shenshiEnableConfirm) {
                                AlertDialog(
                                    onDismissRequest = { shenshiEnableConfirm = false },
                                    title = { Text(stringResource(R.string.rc57s_shenshi_enable_title)) },
                                    text = { Text(stringResource(R.string.rc57s_shenshi_enable_confirm, shenshiBaseUrl)) },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            shenshiEnableConfirm = false
                                            comicSourceRegistry.setShenshiEnabled(true)
                                            shenshiEnabled = true
                                            reload++
                                        }) { Text(stringResource(android.R.string.ok)) }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { shenshiEnableConfirm = false }) {
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    },
                                )
                            }
                            if (zaiMangaV4EnableConfirm) {
                                AlertDialog(
                                    onDismissRequest = { zaiMangaV4EnableConfirm = false },
                                    title = { Text(stringResource(R.string.rc58v_zaimanhua_v4_enable_title)) },
                                    text = { Text(stringResource(R.string.rc58v_zaimanhua_v4_enable_confirm)) },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            zaiMangaV4EnableConfirm = false
                                            comicSourceRegistry.setZaiMangaV4Enabled(true)
                                            zaiMangaV4Enabled = true
                                            reload++
                                        }) { Text(stringResource(android.R.string.ok)) }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { zaiMangaV4EnableConfirm = false }) {
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    },
                                )
                            }
                            if (zaiMangaV4TokenDialog) {
                                AlertDialog(
                                    onDismissRequest = { zaiMangaV4TokenDialog = false },
                                    title = { Text(stringResource(R.string.rc58v_zaimanhua_v4_token)) },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text(stringResource(R.string.rc58v_zaimanhua_v4_token_notice))
                                            OutlinedTextField(
                                                value = zaiMangaV4Token,
                                                onValueChange = { value -> if (value.length <= 4096) zaiMangaV4Token = value },
                                                singleLine = true,
                                                visualTransformation = PasswordVisualTransformation(),
                                                label = { Text(stringResource(R.string.rc58v_zaimanhua_v4_token)) },
                                            )
                                        }
                                    },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            val saved = runCatching {
                                                if (zaiMangaV4Token.isBlank()) comicSourceRegistry.clearZaiMangaV4Token()
                                                else comicSourceRegistry.saveZaiMangaV4Token(zaiMangaV4Token.trim())
                                            }.isSuccess
                                            if (saved) {
                                                zaiMangaV4TokenDialog = false
                                                zaiMangaV4Token = ""
                                                reload++
                                            } else {
                                                message = getString(R.string.rc58v_zaimanhua_v4_token_invalid)
                                            }
                                        }) { Text(stringResource(android.R.string.ok)) }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { zaiMangaV4TokenDialog = false; zaiMangaV4Token = "" }) {
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    },
                                )
                            }
                            val chosen = eligible.filter { it.enabled && it.id in selected }
                            val confirmationTargets = chosen.joinToString("\n") { source ->
                                val destination = if (source.kind == ComicSourceKind.CUSTOM_CSS) {
                                    entries.firstOrNull { "custom-css:${it.id}" == source.id }?.let {
                                        MangaWorkshopSource.searchUrl(it.source(), query.trim())
                                    }
                                } else if (source.kind == ComicSourceKind.CUSTOM_JSON) {
                                    jsonEntries.firstOrNull { it.sourceId == source.id }?.config()?.let {
                                        runCatching { it.searchPreview(query.trim()) }.getOrNull()
                                    }
                                } else {
                                    source.homepage
                                }
                                "${source.name} — ${destination ?: getString(R.string.rc42e_mihon_endpoint)}"
                            }
                            Button(
                                enabled = !busy && engine != null && chosen.isNotEmpty() && query.isNotBlank(),
                                onClick = { confirm = true },
                            ) { Text(stringResource(R.string.rc41e2_search)) }
                            TextButton(
                                enabled = !busy && engine != null && chosen.isNotEmpty() && query.isNotBlank(),
                                onClick = { healthConfirm = true },
                            ) { Text(stringResource(R.string.rc59_comic_health_check)) }
                            Text(
                                stringResource(R.string.rc59_comic_health_notice),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            healthReports.forEach { report ->
                                Surface(
                                    shape = MaterialTheme.shapes.medium,
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column(
                                        Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        val overallLabel = when (report.overall) {
                                            ComicHealthOverall.PASS -> stringResource(R.string.rc59_comic_health_complete)
                                            ComicHealthOverall.PARTIAL -> stringResource(R.string.rc59_comic_health_partial)
                                            ComicHealthOverall.FAIL -> stringResource(R.string.rc59_comic_health_failed)
                                        }
                                        Text(
                                            stringResource(R.string.rc59_comic_health_report, report.sourceName, overallLabel),
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        report.stages.forEach { stage ->
                                            val stageLabel = when (stage.name) {
                                                "search" -> stringResource(R.string.rc59_comic_health_search)
                                                "chapters" -> stringResource(R.string.rc59_comic_health_chapters)
                                                "pages" -> stringResource(R.string.rc59_comic_health_pages)
                                                "image" -> stringResource(R.string.rc59_comic_health_image)
                                                else -> stage.name
                                            }
                                            val statusLabel = when (stage.status) {
                                                ComicHealthStatus.PASS -> stringResource(R.string.rc59_comic_health_pass)
                                                ComicHealthStatus.EMPTY -> stringResource(R.string.rc59_comic_health_empty)
                                                ComicHealthStatus.FAIL -> stringResource(R.string.rc59_comic_health_stage_fail)
                                                ComicHealthStatus.RESOLVED_ONLY -> stringResource(R.string.rc59_comic_health_resolved)
                                            }
                                            val stageText = if (stage.itemCount > 0) {
                                                stringResource(
                                                    R.string.rc59_comic_health_stage_count,
                                                    stageLabel,
                                                    statusLabel,
                                                    stage.itemCount,
                                                )
                                            } else {
                                                stringResource(R.string.rc59_comic_health_stage, stageLabel, statusLabel)
                                            }
                                            Text(stageText, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                            if (healthReports.isNotEmpty()) {
                                TextButton(enabled = !busy, onClick = {
                                    val context = requireContext()
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val reportJson = buildComicSourceHealthReportJson(healthReports)
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText("DropSauce comic source health report", reportJson),
                                    )
                                    Toast.makeText(
                                        context,
                                        R.string.rc63_comic_health_copied,
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }) {
                                    Text(stringResource(R.string.rc63_comic_health_copy_report))
                                }
                            }
                            if (healthConfirm) {
                                AlertDialog(
                                    onDismissRequest = { healthConfirm = false },
                                    title = { Text(stringResource(R.string.rc59_comic_health_confirm_title)) },
                                    text = {
                                        Text(
                                            stringResource(
                                                R.string.rc59_comic_health_confirm_body,
                                                chosen.size,
                                                query.trim(),
                                                chosen.joinToString(", ") { it.name },
                                            ),
                                        )
                                    },
                                    confirmButton = {
                                        TextButton(enabled = !busy && chosen.isNotEmpty(), onClick = {
                                            healthConfirm = false
                                            val sourceIds = chosen.map { it.id }
                                            val sampleQuery = query.trim()
                                            task {
                                                healthReports = emptyList()
                                                healthReports = comicSourceRegistry.checkComicSources(
                                                    sourceIds,
                                                    sampleQuery,
                                                    ::integratedMangaAllowed,
                                                )
                                            }
                                        }) { Text(stringResource(R.string.rc59_comic_health_run)) }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { healthConfirm = false }) {
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    },
                                )
                            }
                            if (confirm) {
                                AlertDialog(
                                    onDismissRequest = { confirm = false },
                                    title = { Text(stringResource(R.string.rc41e6_search)) },
                                    text = {
                                        Text(
                                            stringResource(
                                                R.string.rc42e_confirm_search,
                                                chosen.size,
                                                confirmationTargets,
                                                query.trim(),
                                            ),
                                        )
                                    },
                                    confirmButton = {
                                        TextButton(enabled = chosen.isNotEmpty(), onClick = {
                                            confirm = false
                                            task {
                                                sections = emptyList()
                                                val activeEngine = requireNotNull(engine)
                                                sections = activeEngine.searchPages(
                                                    query.trim(),
                                                    chosen.map { it.id },
                                                )
                                            }
                                        }) { Text(stringResource(android.R.string.ok)) }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { confirm = false }) {
                                            Text(stringResource(android.R.string.cancel))
                                        }
                                    },
                                )
                            }
                            sections.forEach { section ->
                                Text(section.source.name, style = MaterialTheme.typography.titleSmall)
                                val status = when (section.failure) {
                                    null -> section.totalCount?.let {
                                        getString(R.string.rc41e6_count, it)
                                    } ?: getString(R.string.rc42g_loaded_count, section.works.size)
                                    ComicSourceFailure.DISABLED -> getString(R.string.rc41e6_disabled)
                                    ComicSourceFailure.TIMEOUT -> getString(R.string.rc42e_timeout)
                                    ComicSourceFailure.REQUEST_FAILED -> getString(R.string.rc41e6_failed)
                                }
                                Text(status, style = MaterialTheme.typography.bodySmall)
                                section.works.forEach { work ->
                                    TextButton(enabled = !busy, onClick = {
                                        val native = engine?.nativeManga(work)
                                        if (native != null) {
                                            AppRouter(this@LegadoSourcesDialog).openDetails(native)
                                            dismiss()
                                        } else if (section.source.kind == ComicSourceKind.CUSTOM_JSON) {
                                            if (customSourcesAllowed && jsonEntries.any { it.sourceId == work.sourceId && it.enabled }) {
                                                jsonTarget = work
                                            } else message = getString(R.string.rc42e_stale_result)
                                        } else if (section.source.kind == ComicSourceKind.LEGADO_RULE &&
                                            work.sourceId == DUMANWU_SOURCE_ID &&
                                            dumanwuEnabled && comicSourceRegistry.isDumanwuEnabled()) {
                                            dumanwuTarget = work
                                        } else if (section.source.kind == ComicSourceKind.LEGADO_RULE &&
                                            work.sourceId == SHENSHI_SOURCE_ID &&
                                            shenshiEnabled && comicSourceRegistry.isShenshiEnabled()) {
                                            shenshiTarget = work
                                        } else if (section.source.kind == ComicSourceKind.KOTATSU_PARSER &&
                                            work.sourceId == ZAI_MANGA_V4_SOURCE_ID &&
                                            zaiMangaV4Enabled && comicSourceRegistry.isZaiMangaV4Enabled()) {
                                            zaiMangaV4Target = work
                                        } else {
                                            val entry = entries.firstOrNull {
                                                "custom-css:${it.id}" == work.sourceId && it.enabled
                                            }
                                            if (entry != null) {
                                                target = MangaWorkshopBatch.Hit(
                                                    entry,
                                                    MangaWorkshopSource.Item(work.title, work.url),
                                                )
                                            } else {
                                                message = getString(R.string.rc42e_stale_result)
                                            }
                                        }
                                    }) { Text(work.title) }
                                }
                                section.next?.let { continuation ->
                                    TextButton(enabled = !busy, onClick = {
                                        val sourceId = section.source.id
                                        task {
                                            val activeEngine = requireNotNull(engine)
                                            val nextPage = activeEngine.searchPage(
                                                sourceId = sourceId,
                                                query = query.trim(),
                                                continuation = continuation,
                                            )
                                            sections = sections.map { current ->
                                                if (current.source.id != sourceId) {
                                                    current
                                                } else if (nextPage.failure != null) {
                                                    current.copy(failure = nextPage.failure)
                                                } else {
                                                    current.copy(
                                                        works = current.works + nextPage.works,
                                                        next = nextPage.next,
                                                        totalCount = nextPage.totalCount ?: current.totalCount,
                                                        failure = null,
                                                    )
                                                }
                                            }
                                        }
                                    }) {
                                        Text(
                                            stringResource(
                                                if (section.failure == null) R.string.rc42g_load_more
                                                else R.string.rc42g_retry,
                                            ),
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(stringResource(R.string.rc41e6_shelf_notice), style = MaterialTheme.typography.bodySmall)
                            if (shelf.isEmpty() && jsonShelf.isEmpty()) Text(stringResource(R.string.rc41e6_empty))
                            jsonShelf.forEach { row ->
                                Text(row.book.title, style = MaterialTheme.typography.titleSmall)
                                Text(row.entry.config().name, style = MaterialTheme.typography.bodySmall)
                                if (row.book.pageUrl != null) Text(stringResource(R.string.rc41e3_checkpoint_exists))
                                TextButton(enabled = !busy && row.entry.enabled && customSourcesAllowed, onClick = {
                                    jsonTarget = ComicWork(row.book.sourceId, row.book.title, row.book.url)
                                }) { Text(stringResource(if (row.entry.enabled) R.string.rc41e3_open else R.string.rc41e6_disabled)) }
                            }
                            shelf.forEach { row ->
                                Text(row.book.title, style = MaterialTheme.typography.titleSmall)
                                Text(row.source.source().name, style = MaterialTheme.typography.bodySmall)
                                if (row.book.pageUrl != null) Text(stringResource(R.string.rc41e3_checkpoint_exists))
                                TextButton(enabled = !busy && row.source.enabled, onClick = {
                                    target = MangaWorkshopBatch.Hit(
                                        row.source,
                                        MangaWorkshopSource.Item(row.book.title, row.book.url),
                                    )
                                }) {
                                    Text(stringResource(if (row.source.enabled) R.string.rc41e3_open else R.string.rc41e6_disabled))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun JsonMangaWorkContent(entry: MangaJsonRegistry.Entry, work: ComicWork, engine: ComicSourceEngine) {
        var chapters by remember { mutableStateOf<List<ComicChapter>>(emptyList()) }
        var selectedChapter by remember { mutableStateOf<ComicChapter?>(null) }
        var pages by remember { mutableStateOf<List<ComicPage>>(emptyList()) }
        var confirmDirectory by remember { mutableStateOf(false) }
        var confirmChapter by remember { mutableStateOf<ComicChapter?>(null) }
        var confirmImages by remember { mutableStateOf(false) }
        var readerOpen by remember { mutableStateOf(false) }
        var index by remember { mutableIntStateOf(0) }
        val config = remember(entry.raw) { entry.config() }
        var savedBook by remember { mutableStateOf<MangaJsonRegistry.Book?>(null) }
        var removeBook by remember { mutableStateOf(false) }
        LaunchedEffect(entry, work) {
            try {
                savedBook = withContext(Dispatchers.IO) { jsonMangaRegistry.shelf().firstOrNull {
                    it.entry == entry && it.book.url == work.url
                }?.book }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = getString(R.string.rc41e3_storage_error) }
        }
        suspend fun checkSource() {
            check(integratedMangaAllowed())
            withContext(Dispatchers.IO) { jsonMangaRegistry.requireEnabled(entry) }
        }
        Text(work.title, style = MaterialTheme.typography.titleMedium)
        Text(config.name, style = MaterialTheme.typography.bodySmall)
        if (savedBook == null) TextButton(enabled = !busy, onClick = {
            task { checkSource(); savedBook = withContext(Dispatchers.IO) { jsonMangaRegistry.saveBook(entry, work) } }
        }) { Text(stringResource(R.string.rc41e3_save_book)) }
        else {
            if (savedBook?.pageUrl != null) Text(stringResource(R.string.rc41e3_checkpoint_exists))
            TextButton(enabled = !busy, onClick = { removeBook = true }) { Text(stringResource(R.string.rc41e3_remove)) }
        }
        if (removeBook) AlertDialog(onDismissRequest = { removeBook = false },
            title = { Text(stringResource(R.string.rc41e3_remove)) },
            text = { Text(stringResource(R.string.rc41e3_book_remove_confirm, work.title)) },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                removeBook = false
                task {
                    val book = requireNotNull(savedBook)
                    withContext(Dispatchers.IO) { jsonMangaRegistry.removeBook(entry, book) }
                    savedBook = null
                }
            }) { Text(stringResource(android.R.string.ok)) } },
            dismissButton = { TextButton(onClick = { removeBook = false }) { Text(stringResource(android.R.string.cancel)) } })
        TextButton(enabled = !busy, onClick = { confirmDirectory = true }) {
            Text(stringResource(R.string.rc54l_json_directory))
        }
        if (confirmDirectory) AlertDialog(onDismissRequest = { confirmDirectory = false },
            title = { Text(stringResource(R.string.rc54l_json_directory)) },
            text = { Text(work.url) },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                confirmDirectory = false
                task {
                    checkSource()
                    chapters = engine.chapters(work)
                    checkSource()
                    selectedChapter = null; pages = emptyList(); readerOpen = false
                }
            }) { Text(stringResource(android.R.string.ok)) } },
            dismissButton = { TextButton(onClick = { confirmDirectory = false }) { Text(stringResource(android.R.string.cancel)) } })
        chapters.firstOrNull { it.url == savedBook?.chapterUrl }?.let { chapter ->
            TextButton(enabled = !busy, onClick = { confirmChapter = chapter }) {
                Text(stringResource(R.string.rc54m_json_resume))
            }
        }
        chapters.forEach { chapter ->
            TextButton(enabled = !busy, onClick = { confirmChapter = chapter }) { Text(chapter.title) }
        }
        confirmChapter?.let { chapter ->
            AlertDialog(onDismissRequest = { confirmChapter = null },
                title = { Text(chapter.title) }, text = { Text(chapter.url) },
                confirmButton = { TextButton(enabled = !busy, onClick = {
                    confirmChapter = null
                    task {
                        checkSource()
                        val result = engine.pages(chapter)
                        checkSource()
                        selectedChapter = chapter; pages = result
                        index = jsonMangaRegistry.resumeIndex(savedBook, chapter, result) ?: 0
                        confirmImages = true
                    }
                }) { Text(stringResource(android.R.string.ok)) } },
                dismissButton = { TextButton(onClick = { confirmChapter = null }) { Text(stringResource(android.R.string.cancel)) } })
        }
        if (confirmImages) AlertDialog(onDismissRequest = { confirmImages = false },
            title = { Text(stringResource(R.string.rc54l_json_read)) },
            text = { Text(stringResource(R.string.rc54l_json_images_confirm, pages.size,
                pages.map { LegadoUrl.parse(it.url).host }.distinct().joinToString(", "))) },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                confirmImages = false
                task { checkSource(); readerOpen = true }
            }) { Text(stringResource(android.R.string.ok)) } },
            dismissButton = { TextButton(onClick = { confirmImages = false }) { Text(stringResource(android.R.string.cancel)) } })
        val chapter = selectedChapter
        if (chapter != null && pages.isNotEmpty()) {
            TextButton(enabled = !busy, onClick = { confirmImages = true }) {
                Text(stringResource(R.string.rc54l_json_read))
            }
            if (readerOpen && integratedMangaAllowed()) {
                // The reader's legacy Chapter carrier is metadata-only here; all requests go via the JSON adapter.
                val carrier = remember(chapter, pages) {
                    MangaWorkshopOnline.Chapter(MangaWorkshopSource.parse(MangaWorkshopSource.template),
                        chapter.url, null, pages.map { it.url })
                }
                MangaWorkshopReader(chapter = carrier, comicPages = pages,
                    pageContentLoader = ComicPageContentLoader(engine), diskCache = comicPageDiskCache,
                    offlineStore = comicOfflineChapterStore, initialIndex = index,
                    registry = null, entry = null, savedBook = null,
                    rightToLeft = comicReaderRightToLeft, onRightToLeftChange = { comicReaderRightToLeft = it },
                    autoSave = false, onAutoSaveChange = {},
                    offlineWorkUrl = work.url, offlineWorkTitle = work.title,
                    offlineChapterTitle = chapter.title, offlineChapterOrdinal = chapter.ordinal,
                    customSourceScope = entry.cacheScope,
                    checkCustomSource = { checkSource() },
                    onCustomDecodedPage = if (savedBook != null) { page ->
                        checkSource()
                        savedBook = withContext(Dispatchers.IO) { jsonMangaRegistry.checkpoint(entry, work, chapter, page) }
                    } else null,
                    canOpenPreviousChapter = chapters.indexOf(chapter) > 0,
                    canOpenNextChapter = chapters.indexOf(chapter) in 0 until chapters.lastIndex,
                    onChapterBoundary = { direction ->
                        chapters.getOrNull(chapters.indexOf(chapter) + direction)?.let {
                            readerOpen = false; confirmChapter = it
                        }
                    },
                    onClose = { page -> index = page; readerOpen = false })
            }
        }
    }

    @Composable
    private fun DumanwuWorkContent(work: ComicWork, engine: ComicSourceEngine) {
        var chapters by remember { mutableStateOf<List<ComicChapter>>(emptyList()) }
        var selectedChapter by remember { mutableStateOf<ComicChapter?>(null) }
        var pages by remember { mutableStateOf<List<ComicPage>>(emptyList()) }
        var confirmDirectory by remember { mutableStateOf(false) }
        var confirmChapter by remember { mutableStateOf<ComicChapter?>(null) }
        var confirmImages by remember { mutableStateOf(false) }
        var readerOpen by remember { mutableStateOf(false) }
        var index by remember { mutableIntStateOf(0) }

        suspend fun checkSource() {
            check(integratedMangaAllowed()) { "漫画来源当前受内容或隐身设置限制" }
            check(comicSourceRegistry.isDumanwuEnabled()) { "读漫屋来源已关闭" }
        }

        Text(work.title, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.rc56m_dumanwu_unverified), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        TextButton(enabled = !busy, onClick = { confirmDirectory = true }) {
            Text(stringResource(R.string.rc54l_json_directory))
        }
        if (confirmDirectory) {
            AlertDialog(
                onDismissRequest = { confirmDirectory = false },
                title = { Text(stringResource(R.string.rc54l_json_directory)) },
                text = { Text(work.url) },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        confirmDirectory = false
                        task {
                            checkSource()
                            chapters = engine.chapters(work)
                            checkSource()
                            selectedChapter = null
                            pages = emptyList()
                            readerOpen = false
                        }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDirectory = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        val resumeChapter = chapters.firstOrNull {
            comicSourceRegistry.getDumanwuProgress(work.url, it.url) != null
        }
        resumeChapter?.let { chapter ->
            TextButton(enabled = !busy, onClick = { confirmChapter = chapter }) {
                Text(stringResource(R.string.rc54m_json_resume))
            }
        }
        chapters.forEach { chapter ->
            val hasProgress = comicSourceRegistry.getDumanwuProgress(work.url, chapter.url) != null
            TextButton(enabled = !busy, onClick = { confirmChapter = chapter }) {
                Text(if (hasProgress) "↻ ${chapter.title}" else chapter.title)
            }
        }

        confirmChapter?.let { chapter ->
            AlertDialog(
                onDismissRequest = { confirmChapter = null },
                title = { Text(chapter.title) },
                text = { Text(chapter.url) },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        confirmChapter = null
                        task {
                            checkSource()
                            val result = engine.pages(chapter)
                            checkSource()
                            selectedChapter = chapter
                            pages = result
                            index = comicSourceRegistry.getDumanwuProgress(work.url, chapter.url)
                                ?.coerceIn(result.indices) ?: 0
                            confirmImages = true
                        }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmChapter = null }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        if (confirmImages) {
            val hosts = pages.mapNotNull { page ->
                runCatching { LegadoUrl.parse(page.url).host }.getOrNull()
            }.distinct().joinToString(", ")
            AlertDialog(
                onDismissRequest = { confirmImages = false },
                title = { Text(stringResource(R.string.rc54l_json_read)) },
                text = { Text(stringResource(R.string.rc54l_json_images_confirm, pages.size, hosts)) },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        confirmImages = false
                        task { checkSource(); readerOpen = true }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmImages = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        val chapter = selectedChapter
        if (chapter != null && pages.isNotEmpty()) {
            TextButton(enabled = !busy, onClick = { confirmImages = true }) {
                Text(stringResource(R.string.rc54l_json_read))
            }
            if (readerOpen && integratedMangaAllowed()) {
                val carrier = remember(chapter, pages) {
                    MangaWorkshopOnline.Chapter(
                        source = MangaWorkshopSource.parse(MangaWorkshopSource.template),
                        url = chapter.url,
                        cdn = null,
                        pages = pages.map { it.url },
                    )
                }
                val chapterPosition = chapters.indexOfFirst { it.url == chapter.url }
                MangaWorkshopReader(
                    chapter = carrier,
                    comicPages = pages,
                    pageContentLoader = ComicPageContentLoader(engine),
                    diskCache = comicPageDiskCache,
                    offlineStore = comicOfflineChapterStore,
                    initialIndex = index,
                    registry = null,
                    entry = null,
                    savedBook = null,
                    rightToLeft = comicReaderRightToLeft,
                    onRightToLeftChange = { comicReaderRightToLeft = it },
                    autoSave = false,
                    onAutoSaveChange = {},
                    canOpenPreviousChapter = chapterPosition > 0,
                    canOpenNextChapter = chapterPosition >= 0 && chapterPosition < chapters.lastIndex,
                    offlineWorkUrl = work.url,
                    offlineWorkTitle = work.title,
                    offlineChapterTitle = chapter.title,
                    offlineChapterOrdinal = chapter.ordinal,
                    customSourceScope = "builtin:dumanwu-v1\n${comicSourceRegistry.getDumanwuBaseUrl()}",
                    checkCustomSource = { checkSource() },
                    onCustomDecodedPage = { page ->
                        checkSource()
                        comicSourceRegistry.saveDumanwuProgress(work.url, chapter.url, page.index)
                    },
                    onChapterBoundary = { direction ->
                        chapters.getOrNull(chapterPosition + direction)?.let { next ->
                            readerOpen = false
                            confirmChapter = next
                        }
                    },
                    onClose = { page ->
                        index = page
                        readerOpen = false
                    },
                )
            }
        }
    }

    @Composable
    private fun ShenshiWorkContent(work: ComicWork, engine: ComicSourceEngine) {
        var chapters by remember { mutableStateOf<List<ComicChapter>>(emptyList()) }
        var selectedChapter by remember { mutableStateOf<ComicChapter?>(null) }
        var pages by remember { mutableStateOf<List<ComicPage>>(emptyList()) }
        var confirmDirectory by remember { mutableStateOf(false) }
        var confirmChapter by remember { mutableStateOf<ComicChapter?>(null) }
        var confirmImages by remember { mutableStateOf(false) }
        var readerOpen by remember { mutableStateOf(false) }
        var index by remember { mutableIntStateOf(0) }
        val configuredBaseUrl = remember(work.sourceId, work.url) {
            comicSourceRegistry.getShenshiBaseUrl()
        }

        suspend fun checkSource() {
            check(integratedMangaAllowed()) { "漫画来源当前受内容或隐身设置限制" }
            check(comicSourceRegistry.isShenshiEnabled()) { "绅士漫画来源已关闭" }
            check(comicSourceRegistry.getShenshiBaseUrl() == configuredBaseUrl) {
                "绅士漫画站点地址已更改，请重新打开作品"
            }
        }

        Text(work.title, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.rc57s_shenshi_unverified), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        TextButton(enabled = !busy, onClick = { confirmDirectory = true }) {
            Text(stringResource(R.string.rc54l_json_directory))
        }
        if (confirmDirectory) {
            AlertDialog(
                onDismissRequest = { confirmDirectory = false },
                title = { Text(stringResource(R.string.rc54l_json_directory)) },
                text = { Text(work.url) },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        confirmDirectory = false
                        task {
                            checkSource()
                            chapters = engine.chapters(work)
                            checkSource()
                            selectedChapter = null
                            pages = emptyList()
                            readerOpen = false
                        }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDirectory = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        val resumeChapter = chapters.firstOrNull {
            comicSourceRegistry.getShenshiProgress(work.url, it.url) != null
        }
        resumeChapter?.let { chapter ->
            TextButton(enabled = !busy, onClick = { confirmChapter = chapter }) {
                Text(stringResource(R.string.rc54m_json_resume))
            }
        }
        chapters.forEach { chapter ->
            val hasProgress = comicSourceRegistry.getShenshiProgress(work.url, chapter.url) != null
            TextButton(enabled = !busy, onClick = { confirmChapter = chapter }) {
                Text(if (hasProgress) "↻ ${chapter.title}" else chapter.title)
            }
        }

        confirmChapter?.let { chapter ->
            AlertDialog(
                onDismissRequest = { confirmChapter = null },
                title = { Text(chapter.title) },
                text = { Text(chapter.url) },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        confirmChapter = null
                        task {
                            checkSource()
                            val result = engine.pages(chapter)
                            checkSource()
                            selectedChapter = chapter
                            pages = result
                            index = comicSourceRegistry.getShenshiProgress(work.url, chapter.url)
                                ?.coerceIn(result.indices) ?: 0
                            confirmImages = true
                        }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmChapter = null }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        if (confirmImages) {
            val hosts = pages.mapNotNull { page ->
                runCatching { LegadoUrl.parse(page.url).host }.getOrNull()
            }.distinct().joinToString(", ")
            AlertDialog(
                onDismissRequest = { confirmImages = false },
                title = { Text(stringResource(R.string.rc54l_json_read)) },
                text = { Text(stringResource(R.string.rc54l_json_images_confirm, pages.size, hosts)) },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        confirmImages = false
                        task { checkSource(); readerOpen = true }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmImages = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        val chapter = selectedChapter
        if (chapter != null && pages.isNotEmpty()) {
            TextButton(enabled = !busy, onClick = { confirmImages = true }) {
                Text(stringResource(R.string.rc54l_json_read))
            }
            if (readerOpen && integratedMangaAllowed()) {
                val carrier = remember(chapter, pages) {
                    MangaWorkshopOnline.Chapter(
                        source = MangaWorkshopSource.parse(MangaWorkshopSource.template),
                        url = chapter.url,
                        cdn = null,
                        pages = pages.map { it.url },
                    )
                }
                val chapterPosition = chapters.indexOfFirst { it.url == chapter.url }
                MangaWorkshopReader(
                    chapter = carrier,
                    comicPages = pages,
                    pageContentLoader = ComicPageContentLoader(engine),
                    diskCache = comicPageDiskCache,
                    offlineStore = comicOfflineChapterStore,
                    initialIndex = index,
                    registry = null,
                    entry = null,
                    savedBook = null,
                    rightToLeft = comicReaderRightToLeft,
                    onRightToLeftChange = { comicReaderRightToLeft = it },
                    autoSave = false,
                    onAutoSaveChange = {},
                    canOpenPreviousChapter = chapterPosition > 0,
                    canOpenNextChapter = chapterPosition >= 0 && chapterPosition < chapters.lastIndex,
                    offlineWorkUrl = work.url,
                    offlineWorkTitle = work.title,
                    offlineChapterTitle = chapter.title,
                    offlineChapterOrdinal = chapter.ordinal,
                    customSourceScope = "builtin:shenshi-v1\n${comicSourceRegistry.getShenshiBaseUrl()}",
                    checkCustomSource = { checkSource() },
                    onCustomDecodedPage = { page ->
                        checkSource()
                        comicSourceRegistry.saveShenshiProgress(work.url, chapter.url, page.index)
                    },
                    onChapterBoundary = { direction ->
                        chapters.getOrNull(chapterPosition + direction)?.let { next ->
                            readerOpen = false
                            confirmChapter = next
                        }
                    },
                    onClose = { page ->
                        index = page
                        readerOpen = false
                    },
                )
            }
        }
    }

    @Composable
    private fun ZaiMangaV4WorkContent(work: ComicWork, engine: ComicSourceEngine) {
        var chapters by remember { mutableStateOf<List<ComicChapter>>(emptyList()) }
        var selectedChapter by remember { mutableStateOf<ComicChapter?>(null) }
        var pages by remember { mutableStateOf<List<ComicPage>>(emptyList()) }
        var confirmDirectory by remember { mutableStateOf(false) }
        var confirmChapter by remember { mutableStateOf<ComicChapter?>(null) }
        var confirmImages by remember { mutableStateOf(false) }
        var readerOpen by remember { mutableStateOf(false) }
        var index by remember { mutableIntStateOf(0) }
        suspend fun checkSource() {
            check(integratedMangaAllowed()) { "漫画来源当前受内容或隐身设置限制" }
            check(comicSourceRegistry.isZaiMangaV4Enabled()) { "再漫画 V4 来源已关闭" }
        }

        Text(work.title, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.rc58v_zaimanhua_v4_unverified), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        TextButton(enabled = !busy, onClick = { confirmDirectory = true }) {
            Text(stringResource(R.string.rc54l_json_directory))
        }
        if (confirmDirectory) {
            AlertDialog(
                onDismissRequest = { confirmDirectory = false },
                title = { Text(stringResource(R.string.rc54l_json_directory)) },
                text = { Text(work.url) },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        confirmDirectory = false
                        task {
                            checkSource()
                            chapters = engine.chapters(work)
                            checkSource()
                            selectedChapter = null
                            pages = emptyList()
                            readerOpen = false
                        }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDirectory = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        val resumeChapter = chapters.firstOrNull {
            comicSourceRegistry.getZaiMangaV4Progress(work.url, it.url) != null
        }
        resumeChapter?.let { chapter ->
            TextButton(enabled = !busy, onClick = { confirmChapter = chapter }) {
                Text(stringResource(R.string.rc54m_json_resume))
            }
        }
        chapters.forEach { chapter ->
            val hasProgress = comicSourceRegistry.getZaiMangaV4Progress(work.url, chapter.url) != null
            TextButton(enabled = !busy, onClick = { confirmChapter = chapter }) {
                Text(if (hasProgress) "↻ ${chapter.title}" else chapter.title)
            }
        }

        confirmChapter?.let { chapter ->
            AlertDialog(
                onDismissRequest = { confirmChapter = null },
                title = { Text(chapter.title) },
                text = { Text(chapter.url) },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        confirmChapter = null
                        task {
                            checkSource()
                            val result = engine.pages(chapter)
                            checkSource()
                            selectedChapter = chapter
                            pages = result
                            index = comicSourceRegistry.getZaiMangaV4Progress(work.url, chapter.url)
                                ?.coerceIn(result.indices) ?: 0
                            confirmImages = true
                        }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmChapter = null }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        if (confirmImages) {
            val hosts = pages.mapNotNull { page ->
                runCatching { LegadoUrl.parse(page.url).host }.getOrNull()
            }.distinct().joinToString(", ")
            AlertDialog(
                onDismissRequest = { confirmImages = false },
                title = { Text(stringResource(R.string.rc54l_json_read)) },
                text = { Text(stringResource(R.string.rc54l_json_images_confirm, pages.size, hosts)) },
                confirmButton = {
                    TextButton(enabled = !busy, onClick = {
                        confirmImages = false
                        task { checkSource(); readerOpen = true }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmImages = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        val chapter = selectedChapter
        if (chapter != null && pages.isNotEmpty()) {
            TextButton(enabled = !busy, onClick = { confirmImages = true }) {
                Text(stringResource(R.string.rc54l_json_read))
            }
            if (readerOpen && integratedMangaAllowed()) {
                val carrier = remember(chapter, pages) {
                    MangaWorkshopOnline.Chapter(
                        source = MangaWorkshopSource.parse(MangaWorkshopSource.template),
                        url = chapter.url,
                        cdn = null,
                        pages = pages.map { it.url },
                    )
                }
                val chapterPosition = chapters.indexOfFirst { it.url == chapter.url }
                MangaWorkshopReader(
                    chapter = carrier,
                    comicPages = pages,
                    pageContentLoader = ComicPageContentLoader(engine),
                    diskCache = comicPageDiskCache,
                    offlineStore = comicOfflineChapterStore,
                    initialIndex = index,
                    registry = null,
                    entry = null,
                    savedBook = null,
                    rightToLeft = comicReaderRightToLeft,
                    onRightToLeftChange = { comicReaderRightToLeft = it },
                    autoSave = false,
                    onAutoSaveChange = {},
                    canOpenPreviousChapter = chapterPosition > 0,
                    canOpenNextChapter = chapterPosition >= 0 && chapterPosition < chapters.lastIndex,
                    offlineWorkUrl = work.url,
                    offlineWorkTitle = work.title,
                    offlineChapterTitle = chapter.title,
                    offlineChapterOrdinal = chapter.ordinal,
                    customSourceScope = "builtin:zaimanhua-v4",
                    checkCustomSource = { checkSource() },
                    onCustomDecodedPage = { page ->
                        checkSource()
                        comicSourceRegistry.saveZaiMangaV4Progress(work.url, chapter.url, page.index)
                    },
                    onChapterBoundary = { direction ->
                        chapters.getOrNull(chapterPosition + direction)?.let { next ->
                            readerOpen = false
                            confirmChapter = next
                        }
                    },
                    onClose = { page ->
                        index = page
                        readerOpen = false
                    },
                )
            }
        }
    }


    @Composable
    private fun ComicOfflineReaderContent(
        record: ComicOfflineChapterRecord,
        records: List<ComicOfflineChapterRecord>,
        onRecordChange: (ComicOfflineChapterRecord) -> Unit,
        onClose: (Int) -> Unit,
    ) {
        val offlineChapter = remember(record.id) {
            MangaWorkshopOnline.Chapter(
                source = MangaWorkshopSource.parse(MangaWorkshopSource.template),
                url = "offline://${record.id}",
                cdn = null,
                pages = record.pages.map { it.url },
            )
        }
        val sameWork = records.filter {
            it.workKey == record.workKey &&
                it.sourceId == record.sourceId &&
                it.sourceScopeHash == record.sourceScopeHash &&
                it.isComplete
        }.sortedBy { it.chapterOrdinal }
        val currentOfflineIndex = sameWork.indexOfFirst { it.id == record.id }
        MangaWorkshopReader(
            chapter = offlineChapter,
            comicPages = record.pages,
            pageContentLoader = null,
            diskCache = comicPageDiskCache,
            offlineStore = comicOfflineChapterStore,
            initialIndex = record.lastPageIndex,
            registry = null,
            entry = null,
            savedBook = null,
            rightToLeft = comicReaderRightToLeft,
            onRightToLeftChange = { comicReaderRightToLeft = it },
            autoSave = false,
            onAutoSaveChange = {},
            canOpenPreviousChapter = currentOfflineIndex > 0,
            canOpenNextChapter = currentOfflineIndex >= 0 && currentOfflineIndex < sameWork.lastIndex,
            onChapterBoundary = { direction ->
                sameWork.getOrNull(currentOfflineIndex + direction)?.let(onRecordChange)
            },
            offlineOnly = true,
            offlineChapterId = record.id,
            onClose = onClose,
        )
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun ComicOfflineLibraryContent(
        onRecordsChanged: (List<ComicOfflineChapterRecord>) -> Unit,
        onOpen: (ComicOfflineChapterRecord) -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        var records by remember { mutableStateOf<List<ComicOfflineChapterRecord>>(emptyList()) }
        var totalBytes by remember { mutableStateOf(0L) }
        var budgetBytes by remember { mutableStateOf(0L) }
        var reload by remember { mutableIntStateOf(0) }
        var loadError by remember { mutableStateOf(false) }
        var removal by remember { mutableStateOf<ComicOfflineChapterRecord?>(null) }
        var filter by remember { mutableStateOf("all") }
        var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
        var deleteSelectedConfirm by remember { mutableStateOf(false) }
        var auditMessage by remember { mutableStateOf<String?>(null) }
        var auditRunning by remember { mutableStateOf(false) }
        var auditCancelled by remember { mutableStateOf(false) }
        var auditCancelRequested by remember { mutableStateOf(false) }
        var auditError by remember { mutableStateOf(false) }
        var auditProgress by remember { mutableStateOf<ComicOfflineAuditProgress?>(null) }
        var auditJob by remember { mutableStateOf<Job?>(null) }
        var searchQuery by remember { mutableStateOf("") }
        var sortOrder by remember { mutableStateOf(ComicOfflineLibrarySortOrder.RECENT) }
        var sortMenuExpanded by remember { mutableStateOf(false) }
        var visiblePageIndex by remember { mutableIntStateOf(0) }
        var visibleRecords by remember { mutableStateOf<List<ComicOfflineChapterRecord>>(emptyList()) }
        var filtering by remember { mutableStateOf(false) }

        suspend fun refreshLibrary() {
            val snapshot = withContext(Dispatchers.IO) {
                Triple(
                    comicOfflineChapterStore.listChapters(),
                    comicOfflineChapterStore.totalBytes(),
                    comicOfflineChapterStore.storageBudgetBytes(),
                )
            }
            val previousSelection = selectedIds
            val retainedSelection = withContext(Dispatchers.Default) {
                val validIds = snapshot.first.mapTo(mutableSetOf()) { it.id }
                previousSelection.intersect(validIds)
            }
            records = snapshot.first
            totalBytes = snapshot.second
            budgetBytes = snapshot.third
            selectedIds = retainedSelection
            onRecordsChanged(snapshot.first)
            loadError = false
        }

        LaunchedEffect(reload, offlineLibraryRefreshVersion) {
            try {
                refreshLibrary()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                loadError = true
            }
        }

        val sourceRecords = records
        val selectedFilter = filter
        val query = searchQuery
        val selectedSortOrder = sortOrder
        LaunchedEffect(sourceRecords, selectedFilter, query, selectedSortOrder) {
            visiblePageIndex = 0
            visibleRecords = emptyList()
            filtering = true
            try {
                kotlinx.coroutines.delay(120)
                val result = withContext(Dispatchers.Default) {
                    val statusFilteredRecords = when (selectedFilter) {
                        "complete" -> sourceRecords.filter { it.isComplete }
                        "partial" -> sourceRecords.filterNot { it.isComplete }
                        else -> sourceRecords
                    }
                    filterAndSortComicOfflineChapters(statusFilteredRecords, query, selectedSortOrder)
                }
                visibleRecords = result
                visiblePageIndex = 0
            } finally {
                filtering = false
            }
        }
        val currentPage = remember(visibleRecords, visiblePageIndex) {
            paginateComicOfflineLibrary(
                items = visibleRecords,
                requestedPage = visiblePageIndex,
                pageSize = 60,
            )
        }
        val allWorkGroups = remember(records) {
            groupComicOfflineChaptersByWork(records)
        }
        val selectedWorkCount = remember(allWorkGroups, selectedIds) {
            countSelectedComicOfflineWorks(allWorkGroups, selectedIds)
        }
        val pageWorkGroups = remember(currentPage.items) {
            groupComicOfflineChaptersByWork(currentPage.items)
        }
        val storageOverview = remember(records, totalBytes, budgetBytes) {
            if (budgetBytes > 0L) {
                buildComicOfflineStorageOverview(records, totalBytes, budgetBytes)
            } else {
                null
            }
        }
        val sortOptions = listOf(
            ComicOfflineLibrarySortOrder.RECENT to R.string.rc43p_sort_recent,
            ComicOfflineLibrarySortOrder.LARGEST to R.string.rc43p_sort_largest,
            ComicOfflineLibrarySortOrder.TITLE to R.string.rc43p_sort_title,
        )
        val totalMb = String.format(java.util.Locale.ROOT, "%.1f", totalBytes / (1024f * 1024f))
        storageOverview?.let { overview ->
            val usedMb = String.format(java.util.Locale.ROOT, "%.1f", overview.usedBytes / (1024f * 1024f))
            val budgetMb = String.format(java.util.Locale.ROOT, "%.1f", overview.budgetBytes / (1024f * 1024f))
            val remainingMb = String.format(java.util.Locale.ROOT, "%.1f", overview.remainingBytes / (1024f * 1024f))
            val percent = (overview.usedFraction * 100f).toInt()
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(stringResource(R.string.rc46_storage_center_title), style = MaterialTheme.typography.titleSmall)
                    Text(
                        stringResource(
                            R.string.rc46_storage_usage,
                            usedMb,
                            budgetMb,
                            percent,
                            remainingMb,
                            overview.workCount,
                            overview.chapterCount,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    when (overview.warning) {
                        ComicOfflineStorageWarning.NORMAL -> Unit
                        ComicOfflineStorageWarning.APPROACHING_LIMIT -> Text(
                            stringResource(R.string.rc46_storage_warning_approaching),
                            color = MaterialTheme.colorScheme.tertiary,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        ComicOfflineStorageWarning.CRITICAL -> Text(
                            stringResource(R.string.rc46_storage_warning_critical),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    if (overview.largestWorks.isNotEmpty()) {
                        Text(stringResource(R.string.rc46_largest_works_title), style = MaterialTheme.typography.labelLarge)
                        overview.largestWorks.forEach { work ->
                            val workMb = String.format(
                                java.util.Locale.ROOT,
                                "%.1f",
                                work.pageBytes / (1024f * 1024f),
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(work.title, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        stringResource(R.string.rc46_largest_work_details, work.chapterCount, workMb),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    enabled = !auditRunning,
                                    onClick = { selectedIds = selectedIds + work.chapterIds },
                                ) {
                                    Text(stringResource(R.string.rc46_select_for_cleanup))
                                }
                            }
                        }
                    }
                }
            }
        }
        Text(stringResource(R.string.rc43k_offline_summary, records.size, totalMb),
            style = MaterialTheme.typography.bodySmall)
        if (filtering) {
            Text(
                stringResource(R.string.rc44_filtering),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        OutlinedTextField(
            value = searchQuery,
            onValueChange = {
                searchQuery = it
                selectedIds = emptySet()
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.rc43p_search_hint)) },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { filter = "all"; selectedIds = emptySet() }) {
                Text(stringResource(R.string.rc43l_filter_all))
            }
            TextButton(onClick = { filter = "complete"; selectedIds = emptySet() }) {
                Text(stringResource(R.string.rc43l_filter_complete))
            }
            TextButton(onClick = { filter = "partial"; selectedIds = emptySet() }) {
                Text(stringResource(R.string.rc43l_filter_partial))
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(
                enabled = records.isNotEmpty() && !auditRunning && !busy,
                onClick = {
                    pendingOfflineBackupIds = records.mapTo(linkedSetOf()) { it.id }
                    offlineBackupCreator.launch("DropSauce-Comic-Library-Backup.zip")
                },
            ) { Text(stringResource(R.string.rc48_backup_all)) }
            TextButton(
                enabled = selectedIds.isNotEmpty() && !auditRunning && !busy,
                onClick = {
                    pendingOfflineBackupIds = selectedIds.intersect(records.map { it.id }.toSet())
                    if (!pendingOfflineBackupIds.isNullOrEmpty()) {
                        offlineBackupCreator.launch("DropSauce-Comic-Selected-Backup.zip")
                    }
                },
            ) { Text(stringResource(R.string.rc48_backup_selected)) }
            TextButton(
                enabled = !auditRunning && !busy,
                onClick = {
                    offlineBackupRestorer.launch(arrayOf("application/zip", "application/octet-stream"))
                },
            ) { Text(stringResource(R.string.rc48_restore)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = !auditRunning, onClick = { reload++ }) {
                Text(stringResource(R.string.rc43k_offline_refresh))
            }
            TextButton(enabled = currentPage.items.isNotEmpty(), onClick = {
                selectedIds = currentPage.items.map { it.id }.toSet()
            }) {
                Text(stringResource(R.string.rc43l_select_visible))
            }
            TextButton(enabled = selectedIds.isNotEmpty(), onClick = { selectedIds = emptySet() }) {
                Text(stringResource(R.string.rc43l_clear_selection))
            }
            Box {
                TextButton(onClick = { sortMenuExpanded = true }) {
                    Text(
                        stringResource(
                            R.string.rc43p_sort_label,
                            stringResource(sortOptions.first { it.first == sortOrder }.second),
                        ),
                    )
                }
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false },
                ) {
                    sortOptions.forEach { (sort, label) ->
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            onClick = {
                                sortOrder = sort
                                sortMenuExpanded = false
                            },
                        )
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = !auditRunning && selectedIds.isNotEmpty(), onClick = { deleteSelectedConfirm = true }) {
                Text(stringResource(R.string.rc45_delete_selected, selectedIds.size, selectedWorkCount))
            }
            TextButton(enabled = !auditRunning, onClick = {
                auditJob = scope.launch(start = CoroutineStart.LAZY) {
                    auditRunning = true
                    auditCancelled = false
                    auditCancelRequested = false
                    auditError = false
                    auditMessage = null
                    auditProgress = null
                    try {
                        val report = comicOfflineChapterStore.auditAndRepairCancellable { progress ->
                            auditProgress = progress
                        }
                        auditMessage = getString(
                            R.string.rc43l_audit_result,
                            report.chaptersScanned,
                            report.verifiedPages,
                            report.removedCorruptPages,
                            report.removedOrphanFiles,
                            report.unreadableManifests,
                        )
                        auditProgress = null
                        refreshLibrary()
                    } catch (e: CancellationException) {
                        if (auditCancelRequested) {
                            auditCancelled = true
                            withContext(NonCancellable) {
                                try {
                                    refreshLibrary()
                                } catch (_: Exception) {
                                    loadError = true
                                }
                            }
                        }
                        throw e
                    } catch (_: Exception) {
                        auditError = true
                        try {
                            refreshLibrary()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            loadError = true
                        }
                    } finally {
                        auditRunning = false
                        auditJob = null
                        auditCancelRequested = false
                    }
                }
                auditJob?.start()
            }) {
                Text(stringResource(R.string.rc43l_verify_repair))
            }
            if (auditRunning) {
                TextButton(onClick = {
                    auditCancelRequested = true
                    auditJob?.cancel()
                }) {
                    Text(stringResource(R.string.rc43y_cancel_audit))
                }
            }
        }
        Text(
            stringResource(R.string.rc45_selection_count, selectedIds.size, selectedWorkCount),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (auditRunning || auditCancelled) {
            auditProgress?.let { progress ->
                Text(
                    stringResource(
                        R.string.rc43y_audit_progress,
                        progress.processedChapters,
                        progress.totalChapters,
                        progress.removedCorruptPages,
                        progress.removedOrphanFiles,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }
        if (auditCancelled) {
            Text(
                stringResource(R.string.rc43y_audit_cancelled),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (auditError) {
            Text(
                stringResource(R.string.rc43x_audit_error),
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        auditMessage?.let {
            Text(it, style = MaterialTheme.typography.bodySmall)
        }
        if (currentPage.totalItems > 0) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    enabled = currentPage.pageIndex > 0,
                    onClick = { visiblePageIndex = currentPage.pageIndex - 1 },
                ) { Text(stringResource(R.string.rc44_previous_page)) }
                Text(
                    stringResource(
                        R.string.rc44_page_status,
                        currentPage.firstItemNumber,
                        currentPage.lastItemNumber,
                        currentPage.totalItems,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(
                    enabled = currentPage.pageIndex < currentPage.pageCount - 1,
                    onClick = { visiblePageIndex = currentPage.pageIndex + 1 },
                ) { Text(stringResource(R.string.rc44_next_page)) }
            }
        }
        if (loadError) {
            Text(stringResource(R.string.rc43k_offline_load_error), color = MaterialTheme.colorScheme.error)
        } else if (records.isEmpty()) {
            Text(stringResource(R.string.rc43k_offline_empty), style = MaterialTheme.typography.bodySmall)
        } else if (visibleRecords.isEmpty() && !filtering) {
            Text(
                stringResource(
                    if (searchQuery.isBlank()) R.string.rc43l_filter_empty
                    else R.string.rc43p_search_empty,
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }

        pageWorkGroups.forEach { (workKey, workRecords) ->
            val allWorkRecords = remember(allWorkGroups, workKey) { allWorkGroups[workKey].orEmpty() }
            val workChapterIds = remember(allWorkRecords) {
                allWorkRecords.mapTo(linkedSetOf()) { it.id }
            }
            val selectedInWork = workChapterIds.count { it in selectedIds }
            val allWorkSelected = workChapterIds.isNotEmpty() && selectedInWork == workChapterIds.size
            val workSizeMb = String.format(
                java.util.Locale.ROOT,
                "%.1f",
                allWorkRecords.sumOf { it.totalBytes } / (1024f * 1024f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = allWorkSelected,
                    onCheckedChange = { checked ->
                        selectedIds = if (checked) selectedIds + workChapterIds else selectedIds - workChapterIds
                    },
                    modifier = Modifier.semantics {
                        contentDescription = getString(
                            R.string.rc45_select_work_accessibility,
                            allWorkRecords.firstOrNull()?.workTitle.orEmpty(),
                            workChapterIds.size,
                        )
                    },
                )
                Column(Modifier.weight(1f)) {
                    Text(
                        workRecords.first().workTitle,
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        stringResource(
                            R.string.rc45_work_summary,
                            workChapterIds.size,
                            selectedInWork,
                            workSizeMb,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            workRecords.forEach { record ->
                Column(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = record.id in selectedIds,
                            onCheckedChange = { checked ->
                                selectedIds = if (checked) selectedIds + record.id else selectedIds - record.id
                            },
                        )
                        Text(record.chapterTitle, style = MaterialTheme.typography.bodyMedium)
                    }
                    val chapterMb = String.format(java.util.Locale.ROOT, "%.1f", record.totalBytes / (1024f * 1024f))
                    Text(
                        stringResource(
                            R.string.rc43k_offline_pages,
                            record.downloadedPages,
                            record.pages.size,
                            chapterMb,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = record.isComplete, onClick = { onOpen(record) }) {
                            Text(stringResource(R.string.rc43k_offline_open))
                        }
                        TextButton(
                            enabled = record.isComplete && !auditRunning && !busy,
                            onClick = {
                                pendingOfflineCbzExportId = record.id
                                offlineCbzCreator.launch(offlineCbzDisplayName(record))
                            },
                        ) {
                            Text(stringResource(R.string.rc47_export_cbz))
                        }
                        TextButton(enabled = !auditRunning, onClick = { removal = record }) {
                            Text(stringResource(R.string.rc43k_offline_delete))
                        }
                    }
                }
            }
        }

        removal?.let { record ->
            AlertDialog(
                onDismissRequest = { removal = null },
                title = { Text(stringResource(R.string.rc43k_offline_delete_title)) },
                text = { Text(stringResource(R.string.rc43k_offline_delete_message, record.workTitle, record.chapterTitle)) },
                confirmButton = {
                    TextButton(onClick = {
                        removal = null
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) {
                                comicOfflineChapterStore.deleteOfflineChapter(record.id)
                            }
                            if (deleted) reload++ else loadError = true
                        }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { removal = null }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }

        if (deleteSelectedConfirm) {
            AlertDialog(
                onDismissRequest = { deleteSelectedConfirm = false },
                title = { Text(stringResource(R.string.rc43l_delete_selected_title)) },
                text = {
                    Text(stringResource(R.string.rc45_delete_selected_message, selectedIds.size, selectedWorkCount))
                },
                confirmButton = {
                    TextButton(enabled = !auditRunning, onClick = {
                        deleteSelectedConfirm = false
                        val ids = selectedIds.toList()
                        scope.launch {
                            val deleted = withContext(Dispatchers.IO) {
                                comicOfflineChapterStore.deleteOfflineChapters(ids)
                            }
                            selectedIds = emptySet()
                            if (deleted > 0) reload++ else loadError = true
                        }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = {
                    TextButton(onClick = { deleteSelectedConfirm = false }) {
                        Text(stringResource(android.R.string.cancel))
                    }
                },
            )
        }
    }

    @Composable
    private fun JsonMangaWizardContent(onApply: (String) -> Unit) {
        var form by remember { mutableStateOf(JsonMangaWizard.Form()) }
        var query by remember { mutableStateOf("") }
        var samples by remember { mutableStateOf(List(3) { "" }) }
        var stage by remember { mutableIntStateOf(0) }
        var candidates by remember { mutableStateOf<List<String>>(emptyList()) }
        var generated by remember { mutableStateOf<String?>(null) }
        var preview by remember { mutableStateOf<JsonMangaWizard.Result?>(null) }
        var failed by remember { mutableStateOf(false) }
        fun change(next: JsonMangaWizard.Form) {
            form = next; generated = null; preview = null; failed = false
        }
        fun mapping(value: String) {
            change(when (stage) {
                0 -> form.copy(search = value)
                1 -> form.copy(chapters = value)
                else -> form.copy(pages = value)
            })
        }
        Text(stringResource(R.string.rc56d_notice), style = MaterialTheme.typography.bodySmall)
        WorkshopField(form.name, R.string.rc41b_name, 120) { change(form.copy(name = it)) }
        WorkshopField(form.base, R.string.rc41b_url, 2048) { change(form.copy(base = it)) }
        WorkshopField(form.endpoint, R.string.rc56d_endpoint, 2048) { change(form.copy(endpoint = it)) }
        WorkshopField(form.parameter, R.string.rc56d_parameter, 64) { change(form.copy(parameter = it)) }
        Row {
            TextButton(enabled = !busy && form.mode != "query", onClick = {
                change(form.copy(mode = "query"))
            }) { Text("GET") }
            TextButton(enabled = !busy && form.mode != "form", onClick = {
                change(form.copy(mode = "form"))
            }) { Text("POST") }
            Text(if (form.mode == "query") "GET" else "POST", modifier = Modifier.padding(top = 12.dp))
        }
        WorkshopField(form.cdn, R.string.rc41e2_cdn, 512) { change(form.copy(cdn = it)) }
        WorkshopField(query, R.string.rc41d3_query, 256) { query = it; preview = null }
        Text(stringResource(when (stage) {
            0 -> R.string.rc41b_search
            1 -> R.string.rc41b_toc
            else -> R.string.rc41e1_pages_sample
        }), style = MaterialTheme.typography.titleSmall)
        Row {
            TextButton(enabled = !busy && stage > 0, onClick = { stage--; candidates = emptyList() }) {
                Text(stringResource(R.string.rc41b_previous))
            }
            TextButton(enabled = !busy && stage < 2, onClick = { stage++; candidates = emptyList() }) {
                Text(stringResource(R.string.rc38d_next))
            }
        }
        OutlinedTextField(value = samples[stage], onValueChange = { value ->
            samples = samples.mapIndexed { index, old ->
                if (index == stage) value.take(WorkshopJsonAnalyzer.MAX_SAMPLE) else old
            }
            candidates = emptyList(); preview = null; failed = false
        }, label = { Text(stringResource(R.string.rc56c_sample)) }, enabled = !busy,
            minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
        TextButton(enabled = !busy && samples[stage].isNotBlank(), onClick = {
            val selected = stage
            val sample = samples[selected]
            task {
                val found = withContext(Dispatchers.Default) {
                    WorkshopJsonAnalyzer.analyze(sample).arrays.mapNotNull {
                        if (selected == 2) it.pageDraft() else it.listDraft()
                    }.distinct()
                }
                if (stage == selected && samples[selected] == sample) candidates = found
            }
        }) { Text(stringResource(R.string.rc56c_analyze)) }
        candidates.forEach { candidate ->
            Text(candidate, style = MaterialTheme.typography.bodySmall)
            TextButton(enabled = !busy, onClick = { mapping(candidate) }) {
                Text(stringResource(R.string.rc41d1_apply))
            }
        }
        val current = when (stage) { 0 -> form.search; 1 -> form.chapters; else -> form.pages }
        OutlinedTextField(value = current, onValueChange = { mapping(it.take(4096)) },
            label = { Text(stringResource(R.string.rc56d_mapping)) }, enabled = !busy,
            minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
        TextButton(enabled = !busy, onClick = {
            val snapshot = form
            task {
                val raw = withContext(Dispatchers.Default) { runCatching { snapshot.generate() }.getOrNull() }
                if (form == snapshot) { generated = raw; preview = null; failed = raw == null }
            }
        }) { Text(stringResource(R.string.rc56d_generate)) }
        generated?.let { raw ->
            OutlinedTextField(value = raw, onValueChange = {}, readOnly = true,
                label = { Text(stringResource(R.string.rc54k_json_config)) },
                minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
            TextButton(enabled = !busy && query.isNotBlank() && samples.all { it.isNotBlank() }, onClick = {
                val inputs = samples.toList()
                val keyword = query
                task {
                    val result = withContext(Dispatchers.Default) {
                        runCatching { JsonMangaWizard.preview(raw, keyword, inputs[0], inputs[1], inputs[2]) }.getOrNull()
                    }
                    if (generated == raw && query == keyword && samples == inputs) {
                        preview = result; failed = result == null
                    }
                }
            }) { Text(stringResource(R.string.rc41a_test)) }
            preview?.let {
                Text(stringResource(R.string.rc56d_result, it.works, it.chapters, it.pages))
            }
            TextButton(enabled = !busy && preview != null, onClick = { onApply(raw) }) {
                Text(stringResource(R.string.rc56d_apply))
            }
            TextButton(enabled = !busy && preview != null && pendingJsonWizardExport == null, onClick = {
                try {
                    pendingJsonWizardExport = raw
                    jsonWizardCreator.launch("manga-api-source.json")
                } catch (_: Exception) {
                    pendingJsonWizardExport = null
                    message = getString(R.string.tsubaki_online_discovery_error)
                }
            }) { Text(stringResource(R.string.rc56d_export)) }
        }
        if (failed) Text(stringResource(R.string.rc41a_failed), color = MaterialTheme.colorScheme.error)
    }

    @Composable
    private fun JsonSampleAnalyzerContent() {
        var sample by remember { mutableStateOf("") }
        var report by remember { mutableStateOf<WorkshopJsonAnalyzer.Report?>(null) }
        var failed by remember { mutableStateOf(false) }
        fun copy(value: String) {
            val clipboard = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("JSON field mapping", value))
        }
        Text(stringResource(R.string.rc56c_notice), style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = sample, onValueChange = {
            sample = it.take(WorkshopJsonAnalyzer.MAX_SAMPLE); report = null; failed = false
        }, label = { Text(stringResource(R.string.rc56c_sample)) }, enabled = !busy,
            minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
        TextButton(enabled = !busy && sample.isNotBlank(), onClick = {
            val snapshot = sample
            task {
                val found = withContext(Dispatchers.Default) {
                    runCatching { WorkshopJsonAnalyzer.analyze(snapshot) }.getOrNull()
                }
                if (sample == snapshot) { report = found; failed = found == null }
            }
        }) { Text(stringResource(R.string.rc56c_analyze)) }
        if (failed) Text(stringResource(R.string.rc41a_failed), color = MaterialTheme.colorScheme.error)
        report?.let { result ->
            OutlinedTextField(value = result.json(), onValueChange = {}, readOnly = true,
                label = { Text(stringResource(R.string.rc56c_report)) },
                minLines = 3, maxLines = 8, modifier = Modifier.fillMaxWidth())
            TextButton(enabled = !busy, onClick = { copy(result.json()) }) {
                Text(stringResource(R.string.rc56c_copy_report))
            }
            result.arrays.forEach { candidate ->
                Text("${candidate.rows} · ${candidate.count}", style = MaterialTheme.typography.bodySmall)
                candidate.listDraft()?.let { draft ->
                    TextButton(enabled = !busy, onClick = { copy(draft) }) {
                        Text(stringResource(R.string.rc56c_copy_list))
                    }
                }
                candidate.pageDraft()?.let { draft ->
                    TextButton(enabled = !busy, onClick = { copy(draft) }) {
                        Text(stringResource(R.string.rc56c_copy_pages))
                    }
                }
            }
        }
    }

    @Composable
    private fun JsonMangaRegistryContent() {
        var entries by remember { mutableStateOf<List<MangaJsonRegistry.Entry>>(emptyList()) }
        var loadError by remember { mutableStateOf(false) }
        var checked by remember { mutableStateOf<String?>(null) }
        var pendingEnable by remember { mutableStateOf<MangaJsonRegistry.Entry?>(null) }
        var pendingRemove by remember { mutableStateOf<MangaJsonRegistry.Entry?>(null) }
        LaunchedEffect(jsonMangaRevision) {
            try {
                entries = withContext(Dispatchers.IO) { jsonMangaRegistry.list() }
                loadError = false
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { loadError = true }
        }
        Text(stringResource(R.string.rc54k_json_notice), style = MaterialTheme.typography.bodySmall)
        var analyzeOpen by remember { mutableStateOf(false) }
        TextButton(enabled = !busy, onClick = { analyzeOpen = !analyzeOpen }) {
            Text(stringResource(R.string.rc56c_analyzer))
        }
        if (analyzeOpen) JsonSampleAnalyzerContent()
        var wizardOpen by remember { mutableStateOf(false) }
        TextButton(enabled = !busy, onClick = { wizardOpen = !wizardOpen }) {
            Text(stringResource(R.string.rc56d_wizard))
        }
        if (wizardOpen) JsonMangaWizardContent { raw ->
            jsonMangaDraft = raw
            jsonMangaEditingEntry = null
            checked = null
            wizardOpen = false
        }

        if (loadError) Text(stringResource(R.string.rc41e3_storage_error), color = MaterialTheme.colorScheme.error)
        TextButton(enabled = !busy, onClick = { jsonMangaRevision++ }) {
            Text(stringResource(R.string.rc41e3_refresh))
        }
        TextButton(enabled = !busy, onClick = {
            checked = null
            jsonMangaPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }) { Text(stringResource(R.string.rc54k_json_import)) }
        jsonMangaEditingEntry?.let { entry ->
            Text(stringResource(R.string.rc60_json_editing, entry.config().name),
                style = MaterialTheme.typography.bodySmall)
        }
        OutlinedTextField(
            value = jsonMangaDraft,
            onValueChange = { jsonMangaDraft = it.take(MangaJsonConfig.MAX_BYTES); checked = null },
            label = { Text(stringResource(R.string.rc54k_json_config)) },
            enabled = !busy,
            minLines = 3,
            maxLines = 6,
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(enabled = !busy && jsonMangaDraft.isNotBlank(), onClick = {
            val raw = jsonMangaDraft
            checked = null
            task {
                val config = withContext(Dispatchers.Default) { MangaJsonConfig.parse(raw) }
                if (jsonMangaDraft == raw && integratedMangaAllowed()) {
                    checked = raw
                    message = getString(R.string.rc54k_json_valid, config.name)
                }
            }
        }) { Text(stringResource(R.string.rc54k_json_check)) }
        TextButton(enabled = !busy && checked == jsonMangaDraft && checked != null, onClick = {
            val raw = checked ?: return@TextButton
            val expected = jsonMangaEditingEntry
            task {
                check(integratedMangaAllowed())
                withContext(Dispatchers.IO) {
                    if (expected == null) jsonMangaRegistry.create(raw)
                    else jsonMangaRegistry.update(expected, raw)
                }
                jsonMangaDraft = ""
                jsonMangaEditingEntry = null
                checked = null
                jsonMangaRevision++
            }
        }) {
            Text(stringResource(if (jsonMangaEditingEntry == null) R.string.rc54k_json_save
                else R.string.rc60_json_update))
        }
        if (jsonMangaEditingEntry != null) {
            TextButton(enabled = !busy, onClick = {
                jsonMangaEditingEntry = null
                jsonMangaDraft = ""
                checked = null
            }) { Text(stringResource(R.string.rc60_json_cancel)) }
        }
        if (!loadError && entries.isEmpty()) Text(stringResource(R.string.rc41e3_empty))
        entries.forEach { entry ->
            val config = remember(entry.raw) { entry.config() }
            Text(config.name, style = MaterialTheme.typography.titleSmall)
            Text(config.base().toString(), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(if (entry.enabled) R.string.rc54n_json_enabled
                else R.string.tsubaki_online_source_disabled))
            Row {
                TextButton(enabled = !busy, onClick = {
                    jsonMangaEditingEntry = entry
                    jsonMangaDraft = entry.raw
                    checked = null
                }) { Text(stringResource(R.string.rc60_json_edit)) }
                TextButton(enabled = !busy, onClick = {
                    if (!entry.enabled) pendingEnable = entry
                    else task {
                        check(integratedMangaAllowed())
                        val updated = withContext(Dispatchers.IO) { jsonMangaRegistry.setEnabled(entry, false) }
                        if (jsonMangaEditingEntry?.id == updated.id) jsonMangaEditingEntry = updated
                        jsonMangaRevision++
                    }
                }) { Text(stringResource(if (entry.enabled) R.string.rc41e3_disable else R.string.rc41e3_enable)) }
                TextButton(enabled = !busy, onClick = { pendingRemove = entry }) {
                    Text(stringResource(R.string.rc41e3_remove))
                }
            }
        }
        pendingEnable?.let { entry ->
            AlertDialog(onDismissRequest = { pendingEnable = null },
                title = { Text(stringResource(R.string.rc41e3_enable)) },
                text = { Text(stringResource(R.string.rc54k_json_enable_confirm, entry.config().name)) },
                confirmButton = { TextButton(enabled = !busy, onClick = {
                    pendingEnable = null
                    task {
                        check(integratedMangaAllowed())
                        val updated = withContext(Dispatchers.IO) { jsonMangaRegistry.setEnabled(entry, true) }
                        if (jsonMangaEditingEntry?.id == updated.id) jsonMangaEditingEntry = updated
                        jsonMangaRevision++
                    }
                }) { Text(stringResource(android.R.string.ok)) } },
                dismissButton = { TextButton(onClick = { pendingEnable = null }) { Text(stringResource(android.R.string.cancel)) } })
        }
        pendingRemove?.let { entry ->
            AlertDialog(onDismissRequest = { pendingRemove = null },
                title = { Text(stringResource(R.string.rc41e3_remove)) },
                text = { Text(stringResource(R.string.rc41e3_remove_confirm, entry.config().name)) },
                confirmButton = { TextButton(enabled = !busy, onClick = {
                    pendingRemove = null
                    task {
                        check(integratedMangaAllowed())
                        withContext(Dispatchers.IO) { jsonMangaRegistry.remove(entry) }
                        if (jsonMangaEditingEntry?.id == entry.id) {
                            jsonMangaEditingEntry = null
                            jsonMangaDraft = ""
                            checked = null
                        }
                        jsonMangaRevision++
                    }
                }) { Text(stringResource(android.R.string.ok)) } },
                dismissButton = { TextButton(onClick = { pendingRemove = null }) { Text(stringResource(android.R.string.cancel)) } })
        }
    }

    @Composable
    private fun MangaBatchReviewContent(rows: List<MangaBatchConversionReview.Row>) {
        val eligible = remember(rows) { rows.filter { it.raw != null } }
        val codes = remember(rows) { rows.flatMap { it.blockers }.distinct().sorted() }
        var filter by remember { mutableStateOf("") }
        var menu by remember { mutableStateOf(false) }
        var limit by remember { mutableIntStateOf(20) }
        var selected by remember(rows) { mutableStateOf<Set<String>>(emptySet()) }
        val visible = remember(rows, filter) {
            when (filter) {
                "" -> rows
                "ready" -> eligible
                else -> rows.filter { filter in it.blockers }
            }
        }
        AlertDialog(
            onDismissRequest = { if (!busy) mangaBatchReview = null },
            title = { Text(stringResource(R.string.rc55f_audit)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.rc55f_summary, rows.size, eligible.size, rows.size - eligible.size))
                    Text(stringResource(R.string.rc55f_notice), style = MaterialTheme.typography.bodySmall)
                    Box {
                        TextButton(enabled = !busy, onClick = { menu = true }) {
                            Text(when (filter) {
                                "" -> stringResource(R.string.tsubaki_online_source_all)
                                "ready" -> stringResource(R.string.rc55f_ready)
                                else -> filter
                            })
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.tsubaki_online_source_all)) },
                                onClick = { filter = ""; limit = 20; menu = false })
                            DropdownMenuItem(text = { Text(stringResource(R.string.rc55f_ready)) },
                                onClick = { filter = "ready"; limit = 20; menu = false })
                            codes.forEach { code ->
                                DropdownMenuItem(text = { Text(code) },
                                    onClick = { filter = code; limit = 20; menu = false })
                            }
                        }
                    }
                    Row {
                        TextButton(enabled = !busy && eligible.isNotEmpty(), onClick = {
                            selected = eligible.map { it.source.url }.toSet()
                        }) { Text(stringResource(R.string.rc55f_select_ready)) }
                        TextButton(enabled = !busy && selected.isNotEmpty(), onClick = { selected = emptySet() }) {
                            Text(stringResource(R.string.rc55f_clear))
                        }
                    }
                    Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                        visible.take(limit).forEach { row ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = row.source.url in selected,
                                    enabled = !busy && row.raw != null,
                                    onCheckedChange = { checked ->
                                        selected = if (checked) selected + row.source.url else selected - row.source.url
                                    })
                                Column(Modifier.weight(1f)) {
                                    Text(row.source.name)
                                    Text(if (row.raw != null) stringResource(R.string.rc55f_ready)
                                        else row.blockers.joinToString(", "),
                                        style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (visible.size > limit) TextButton(onClick = { limit += 20 }, enabled = !busy) {
                            Text(stringResource(R.string.tsubaki_legado_show_more, visible.size - limit))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && selected.isNotEmpty(), onClick = {
                    val reviewed = eligible.filter { it.source.url in selected }
                    task {
                        val result = withContext(Dispatchers.IO) {
                            val raws = MangaBatchConversionReview.selectedRaw(reviewed, store.list())
                            mangaRegistry.createDisabledBatch(raws)
                        }
                        mangaConversionRevision++
                        mangaBatchReview = null
                        showMangaRegistry = true
                        registeredManga = null
                        Toast.makeText(requireContext(), getString(R.string.rc55f_result, result.saved, result.duplicates),
                            Toast.LENGTH_LONG).show()
                    }
                }) { Text(stringResource(R.string.rc55f_save, selected.size)) }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { mangaBatchReview = null }) {
                Text(stringResource(android.R.string.cancel))
            } },
        )
    }

    @Composable
    private fun MangaConversionReview(source: LegadoSourcePreflight.Inspection) {
        val converted = remember(source) { runCatching { LegadoStaticMangaConverter.convert(source.original) }.getOrNull() }
        var raw by remember(source) { mutableStateOf(converted.orEmpty()) }
        val valid = remember(raw) { raw.isNotBlank() && runCatching { MangaWorkshopSource.parse(raw) }.isSuccess }
        val explicit = LegadoMediaClassification.classify(source.original) == LegadoMediaClassification.Kind.MANGA
        AlertDialog(
            onDismissRequest = { if (!busy) mangaConversionReview = null },
            title = { Text(stringResource(R.string.rc55d_convert)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(source.name)
                    if (converted == null) {
                        Text(stringResource(if (explicit) R.string.rc55d_unsupported else R.string.rc55d_ambiguous),
                            color = MaterialTheme.colorScheme.error)
                    } else {
                        Text(stringResource(R.string.rc55d_review_notice))
                        OutlinedTextField(value = raw, onValueChange = { raw = it.take(MangaWorkshopSource.MAX_JSON) },
                            enabled = !busy, isError = !valid, modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp),
                            label = { Text(stringResource(R.string.rc41b_json)) })
                        if (!valid) Text(stringResource(R.string.rc55d_invalid), color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                if (converted != null) TextButton(enabled = !busy && valid, onClick = {
                    val reviewed = raw
                    task {
                        withContext(Dispatchers.IO) {
                            check(store.list().any { it.url == source.url && it.original == source.original })
                            mangaRegistry.create(reviewed, "")
                        }
                        mangaConversionRevision++
                        mangaConversionReview = null
                        showMangaRegistry = true
                        registeredManga = null
                        Toast.makeText(requireContext(), R.string.rc55d_saved, Toast.LENGTH_SHORT).show()
                    }
                }) { Text(stringResource(R.string.tsubaki_legado_save_disabled)) }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { mangaConversionReview = null }) {
                Text(stringResource(android.R.string.cancel))
            } },
        )
    }

    @Composable
    private fun MangaRegistryContent() {
        var entries by remember { mutableStateOf<List<MangaWorkshopRegistry.Entry>>(emptyList()) }
        var loadError by remember { mutableStateOf(false) }
        var reload by remember { mutableIntStateOf(0) }
        var removal by remember { mutableStateOf<MangaWorkshopRegistry.Entry?>(null) }
        var enableReview by remember { mutableStateOf<MangaWorkshopRegistry.Entry?>(null) }
        LaunchedEffect(reload, mangaConversionRevision) {
            try {
                entries = withContext(Dispatchers.IO) { mangaRegistry.list() }
                loadError = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { loadError = true }
        }
        Text(stringResource(R.string.rc41e3_registry_notice), style = MaterialTheme.typography.bodySmall)
        if (loadError) Text(stringResource(R.string.rc41e3_storage_error), color = MaterialTheme.colorScheme.error)
        TextButton(enabled = !busy, onClick = { reload++ }) { Text(stringResource(R.string.rc41e3_refresh)) }
        if (entries.isEmpty() && !loadError) Text(stringResource(R.string.rc41e3_empty))
        entries.forEach { entry ->
            val source = remember(entry.raw) { entry.source() }
            Text(source.name, style = MaterialTheme.typography.titleSmall)
            Text(source.base.toString(), style = MaterialTheme.typography.bodySmall)
            Row {
                TextButton(enabled = !busy, onClick = {
                    if (!entry.enabled) enableReview = entry
                    else task {
                        withContext(Dispatchers.IO) { mangaRegistry.setEnabled(entry, false) }
                        reload++
                    }
                }) { Text(stringResource(if (entry.enabled) R.string.rc41e3_disable else R.string.rc41e3_enable)) }
                TextButton(enabled = !busy && entry.enabled, onClick = { registeredManga = entry }) {
                    Text(stringResource(R.string.rc41e3_open))
                }
                TextButton(enabled = !busy, onClick = { removal = entry }) {
                    Text(stringResource(R.string.rc41e3_remove))
                }
            }
        }
        enableReview?.let { entry ->
            AlertDialog(onDismissRequest = { enableReview = null },
                title = { Text(stringResource(R.string.rc41e3_enable)) },
                text = { Text(stringResource(R.string.rc55d_enable_confirm, entry.source().name)) },
                confirmButton = { TextButton(enabled = !busy, onClick = {
                    enableReview = null
                    task { withContext(Dispatchers.IO) { mangaRegistry.setEnabled(entry, true) }; reload++ }
                }) { Text(stringResource(android.R.string.ok)) } },
                dismissButton = { TextButton(onClick = { enableReview = null }) { Text(stringResource(android.R.string.cancel)) } })
        }
        removal?.let { entry ->
            AlertDialog(onDismissRequest = { removal = null },
                title = { Text(stringResource(R.string.rc41e3_remove)) },
                text = { Text(stringResource(R.string.rc41e3_remove_confirm, entry.source().name)) },
                confirmButton = { TextButton(onClick = {
                    removal = null
                    task { withContext(Dispatchers.IO) { mangaRegistry.remove(entry) }; reload++ }
                }) { Text(stringResource(android.R.string.ok)) } },
                dismissButton = { TextButton(onClick = { removal = null }) { Text(stringResource(android.R.string.cancel)) } })
        }
    }

    @Composable
    private fun MangaWorkshopContent(registered: MangaWorkshopRegistry.Entry? = null, initialQuery: String = "", initialBook: MangaWorkshopSource.Item? = null) {
        var raw by remember { mutableStateOf(registered?.raw ?: MangaWorkshopSource.template) }
        var draft by remember { mutableStateOf(MangaWorkshopForm()) }
        var formMode by remember { mutableStateOf(true) }
        var step by remember { mutableIntStateOf(0) }
        var candidates by remember { mutableStateOf<MangaWorkshopAi.Candidates?>(null) }
        var proposal by remember { mutableStateOf<MangaWorkshopAi.Proposal?>(null) }
        var response by remember { mutableStateOf("") }
        var aiError by remember { mutableStateOf(false) }
        var apiBase by remember { mutableStateOf("") }
        var apiModel by remember { mutableStateOf("") }
        var apiKey by remember { mutableStateOf("") }
        var localHttp by remember { mutableStateOf(false) }
        var aiConfirm by remember { mutableStateOf(false) }
        fun clearAssistant() {
            candidates = null; proposal = null; response = ""; aiError = false
        }
        var search by remember { mutableStateOf("") }
        var toc by remember { mutableStateOf("") }
        var pages by remember { mutableStateOf("") }
        var validated by remember { mutableStateOf(registered != null) }
        var failed by remember { mutableStateOf(false) }
        var preview by remember { mutableStateOf<MangaWorkshopSource.Preview?>(null) }
        var liveQuery by remember { mutableStateOf(initialQuery.take(256)) }
        var liveCdn by remember { mutableStateOf(registered?.cdn.orEmpty()) }
        var liveWorks by remember { mutableStateOf(listOfNotNull(initialBook)) }
        var liveChapters by remember { mutableStateOf<List<MangaWorkshopSource.Item>>(emptyList()) }
        var liveChapter by remember { mutableStateOf<MangaWorkshopOnline.Chapter?>(null) }
        var liveComicPages by remember { mutableStateOf<List<ComicPage>>(emptyList()) }
        var liveEngine by remember { mutableStateOf<ComicSourceEngine?>(null) }
        var liveEngineKey by remember { mutableStateOf("") }
        var liveImage by remember { mutableStateOf<MangaWorkshopOnline.ImagePreview?>(null) }
        var readerConfirm by remember { mutableStateOf(false) }
        var readerOpen by remember { mutableStateOf(false) }
        var comicReaderAutoSave by remember { mutableStateOf(true) }
        var liveIndex by remember { mutableIntStateOf(0) }
        var liveError by remember { mutableStateOf(false) }
        var resumeNotice by remember { mutableStateOf<Int?>(null) }
        var liveConfirm by remember { mutableStateOf<Pair<String, String>?>(null) }
        var registerConfirm by remember { mutableStateOf(false) }
        var stored by remember { mutableStateOf(false) }
        var savedBooks by remember { mutableStateOf<List<MangaWorkshopRegistry.Book>>(emptyList()) }
        var selectedBook by remember { mutableStateOf<MangaWorkshopSource.Item?>(null) }
        var batchSelectedChapterUrls by remember(registered?.id, selectedBook?.url) { mutableStateOf<Set<String>>(emptySet()) }
        var batchVisibleChapterCount by remember(registered?.id, selectedBook?.url) { mutableIntStateOf(20) }
        var batchDownloadConfirm by remember { mutableStateOf(false) }
        var batchJobRecords by remember { mutableStateOf<List<ComicOfflineBatchJobRecord>>(emptyList()) }
        val batchWorkInfos by comicOfflineBatchDownloadScheduler.observeWorkInfos().collectAsState(initial = emptyList())
        val batchWorkStates = batchWorkInfos.map { it.id to it.state }
        LaunchedEffect(batchWorkStates) {
            try {
                comicOfflineBatchDownloadScheduler.reconcilePendingJobs()
                batchJobRecords = comicOfflineBatchDownloadScheduler.listJobs()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                liveError = true
            }
        }
        LaunchedEffect(batchWorkInfos) {
            try {
                batchJobRecords = comicOfflineBatchDownloadScheduler.listJobs()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                liveError = true
            }
        }
        var savedBookRemove by remember { mutableStateOf<MangaWorkshopRegistry.Book?>(null) }
        LaunchedEffect(registered) {
            if (registered != null) {
                try {
                    savedBooks = withContext(Dispatchers.IO) { mangaRegistry.books(registered) }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { liveError = true }
            }
        }
        fun resetLive() {
            selectedBook = null; resumeNotice = null
            liveWorks = emptyList(); liveChapters = emptyList(); liveChapter = null
            liveComicPages = emptyList(); liveEngine = null; liveEngineKey = ""
            liveImage = null; liveIndex = 0; liveError = false; liveConfirm = null
            batchSelectedChapterUrls = emptySet(); batchVisibleChapterCount = 20
            batchDownloadConfirm = false
            readerConfirm = false; readerOpen = false
        }
        fun resetEvidence() {
            resetLive(); stored = false; clearAssistant()
            validated = false; preview = null; failed = false
        }
        if (registered == null) {
        LaunchedEffect(importedMangaDraft) {
            val imported = importedMangaDraft ?: return@LaunchedEffect
            importedMangaDraft = null
            resetEvidence()
            raw = imported.raw
            liveCdn = imported.cdn
            search = ""; toc = ""; pages = ""; liveQuery = ""
            apiKey = ""; registerConfirm = false
            val converted = runCatching { MangaWorkshopForm.fromJson(raw) }.getOrNull()
            draft = converted ?: MangaWorkshopForm()
            formMode = converted != null
            step = 0
        }
        Text(stringResource(R.string.rc41e1_notice), style = MaterialTheme.typography.bodySmall)
        TextButton(enabled = !busy, onClick = {
            mangaWorkshopPicker.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
        }) { Text(stringResource(R.string.rc56b_manga_import)) }
        fun edit(next: MangaWorkshopForm) {
            draft = next; raw = next.json(); resetEvidence()
        }
        Row {
            TextButton(enabled = !busy && !formMode, onClick = {
                val converted = runCatching { MangaWorkshopForm.fromJson(raw) }.getOrNull()
                if (converted == null) aiError = true
                else { draft = converted; formMode = true; aiError = false }
            }) { Text(stringResource(R.string.rc41b_form)) }
            TextButton(enabled = !busy && formMode, onClick = { formMode = false }) {
                Text(stringResource(R.string.rc41b_json))
            }
        }
        if (formMode) {
            Text(stringResource(R.string.rc41b_step, step + 1, 4))
            when (step) {
                0 -> {
                    WorkshopField(draft.name, R.string.rc41b_name, 100) { edit(draft.copy(name = it)) }
                    WorkshopField(draft.baseUrl, R.string.rc41b_url, 4096) { edit(draft.copy(baseUrl = it)) }
                    WorkshopField(draft.searchUrl, R.string.rc41b_search_url, 2048) { edit(draft.copy(searchUrl = it)) }
                }
                1 -> {
                    WorkshopField(draft.searchRows, R.string.rc41b_book_list, 240) { edit(draft.copy(searchRows = it)) }
                    WorkshopField(draft.searchTitle, R.string.rc41b_book_name, 240) { edit(draft.copy(searchTitle = it)) }
                    WorkshopField(draft.searchLink, R.string.rc41b_book_url, 240) { edit(draft.copy(searchLink = it)) }
                }
                2 -> {
                    WorkshopField(draft.chapterRows, R.string.rc41b_chapter_list, 240) { edit(draft.copy(chapterRows = it)) }
                    WorkshopField(draft.chapterTitle, R.string.rc41b_chapter_name, 240) { edit(draft.copy(chapterTitle = it)) }
                    WorkshopField(draft.chapterLink, R.string.rc41b_chapter_url, 240) { edit(draft.copy(chapterLink = it)) }
                }
                else -> {
                    WorkshopField(draft.pageSelector, R.string.rc41e4_selector, 240) { edit(draft.copy(pageSelector = it)) }
                    Row {
                        listOf("src", "data-src", "data-original").forEach { attr ->
                            TextButton(enabled = !busy && attr != draft.pageAttribute,
                                onClick = { edit(draft.copy(pageAttribute = attr)) }) { Text(attr) }
                        }
                    }
                    Text(draft.pageAttribute, style = MaterialTheme.typography.bodySmall)
                }
            }
            Row {
                TextButton(enabled = !busy && step > 0, onClick = { step-- }) { Text(stringResource(R.string.rc41b_previous)) }
                TextButton(enabled = !busy && step < 3, onClick = { step++ }) { Text(stringResource(R.string.rc38d_next)) }
            }
        } else {
            OutlinedTextField(value = raw, onValueChange = {
                raw = it.take(MangaWorkshopSource.MAX_JSON); resetEvidence()
            }, enabled = !busy, label = { Text(stringResource(R.string.rc41a_rules)) },
                minLines = 6, maxLines = 12, modifier = Modifier.fillMaxWidth())
        }
        TextButton(enabled = !busy, onClick = { edit(MangaWorkshopForm()); step = 0 }) {
            Text(stringResource(R.string.rc41a_reset))
        }
        Button(enabled = !busy, onClick = {
            task {
                validated = withContext(Dispatchers.Default) {
                    runCatching { MangaWorkshopSource.parse(raw) }.isSuccess
                }
                failed = !validated; preview = null
            }
        }) { Text(stringResource(R.string.rc41a_validate)) }
        if (validated) Text(stringResource(R.string.rc41e1_valid))
        OutlinedTextField(value = search, onValueChange = {
            search = it.take(SourceWorkshop.MAX_SAMPLE_CHARS); preview = null; failed = false; clearAssistant()
        }, enabled = !busy, label = { Text(stringResource(R.string.rc41a_search_sample)) },
            maxLines = 4, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = toc, onValueChange = {
            toc = it.take(SourceWorkshop.MAX_SAMPLE_CHARS); preview = null; failed = false; clearAssistant()
        }, enabled = !busy, label = { Text(stringResource(R.string.rc41a_toc_sample)) },
            maxLines = 4, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = pages, onValueChange = {
            pages = it.take(SourceWorkshop.MAX_SAMPLE_CHARS); preview = null; failed = false; clearAssistant()
        }, enabled = !busy, label = { Text(stringResource(R.string.rc41e1_pages_sample)) },
            maxLines = 4, modifier = Modifier.fillMaxWidth())
        Button(enabled = !busy && validated && search.isNotBlank() && toc.isNotBlank() && pages.isNotBlank(),
            onClick = {
                task {
                    preview = withContext(Dispatchers.Default) {
                        runCatching { MangaWorkshopSource.preview(raw, search, toc, pages, MangaWorkshopSource.cdnOrigin(liveCdn)) }.getOrNull()
                    }
                    failed = preview == null
                }
            }) { Text(stringResource(R.string.rc41a_test)) }
        if (formMode) {
            Text(stringResource(R.string.rc41b_search), style = MaterialTheme.typography.labelMedium)
            StaticDomPickerContent(search, WorkshopDomPicker.Target.ROW) { selector, _ ->
                edit(draft.copy(searchRows = selector))
            }
            RelativeFieldPickerContent(search, draft.searchRows, draft.baseUrl, manga = true) { kind, choice ->
                when (kind) {
                    WorkshopRelativeFields.Kind.TITLE -> edit(draft.copy(searchTitle = choice.selector, searchTitleAttribute = choice.attribute))
                    WorkshopRelativeFields.Kind.LINK -> edit(draft.copy(searchLink = choice.selector))
                    WorkshopRelativeFields.Kind.AUTHOR -> Unit
                }
            }
            Text(stringResource(R.string.rc41b_toc), style = MaterialTheme.typography.labelMedium)
            StaticDomPickerContent(toc, WorkshopDomPicker.Target.ROW) { selector, _ ->
                edit(draft.copy(chapterRows = selector))
            }
            RelativeFieldPickerContent(toc, draft.chapterRows, draft.baseUrl, manga = true) { kind, choice ->
                when (kind) {
                    WorkshopRelativeFields.Kind.TITLE -> edit(draft.copy(chapterTitle = choice.selector, chapterTitleAttribute = choice.attribute))
                    WorkshopRelativeFields.Kind.LINK -> edit(draft.copy(chapterLink = choice.selector))
                    WorkshopRelativeFields.Kind.AUTHOR -> Unit
                }
            }
            Text(stringResource(R.string.rc41e1_pages_sample), style = MaterialTheme.typography.labelMedium)
            StaticDomPickerContent(pages, WorkshopDomPicker.Target.IMAGE) { selector, attr ->
                edit(draft.copy(pageSelector = selector, pageAttribute = requireNotNull(attr)))
            }
            Text(stringResource(R.string.rc41e4_notice), style = MaterialTheme.typography.bodySmall)
            WorkshopField(liveCdn, R.string.rc41e2_cdn, 512) { liveCdn = it; resetLive(); clearAssistant(); preview = null; stored = false }
            Button(enabled = !busy && search.isNotBlank() && toc.isNotBlank() && pages.isNotBlank(), onClick = {
                task {
                    clearAssistant()
                    try {
                        val cdn = MangaWorkshopSource.cdnOrigin(liveCdn)
                        val found = withContext(Dispatchers.Default) { MangaWorkshopAi.analyze(draft, search, toc, pages, cdn) }
                        candidates = found
                        proposal = withContext(Dispatchers.Default) { MangaWorkshopAi.suggest(found, draft, search, toc, pages, cdn) }
                        aiError = proposal == null
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { aiError = true }
                }
            }) { Text(stringResource(R.string.rc41e4_analyze)) }
            candidates?.let { found ->
                Text(stringResource(R.string.rc41e4_counts, found.search.size, found.toc.size, found.pages.size))
                found.pages.forEachIndexed { index, p ->
                    Text("${index}. ${p.selector} · ${p.attribute} · ${p.count}", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(enabled = !busy, onClick = {
                    val clipboard = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Manga candidate request",
                        MangaWorkshopAi.PROMPT + "\n\n" + MangaWorkshopAi.request(found)))
                }) { Text(stringResource(R.string.rc41d1_copy)) }
                OutlinedTextField(value = response, onValueChange = {
                    response = it.take(WorkshopAiProtocol.MAX_RESPONSE); proposal = null; aiError = false
                }, enabled = !busy, label = { Text(stringResource(R.string.rc41d1_response)) },
                    maxLines = 4, modifier = Modifier.fillMaxWidth())
                TextButton(enabled = !busy && response.isNotBlank(), onClick = {
                    task {
                        proposal = withContext(Dispatchers.Default) { runCatching {
                            MangaWorkshopAi.verify(response, found, draft, search, toc, pages, MangaWorkshopSource.cdnOrigin(liveCdn))
                        }.getOrNull() }
                        aiError = proposal == null
                    }
                }) { Text(stringResource(R.string.rc41d1_verify)) }
                Text(stringResource(R.string.rc41d2_notice), style = MaterialTheme.typography.bodySmall)
                WorkshopField(apiBase, R.string.rc41d2_base, 2048) { apiBase = it; apiKey = ""; proposal = null; response = "" }
                WorkshopField(apiModel, R.string.rc41d2_model, 200) { apiModel = it; proposal = null; response = "" }
                OutlinedTextField(value = apiKey, onValueChange = { apiKey = it.take(2048); proposal = null; response = "" },
                    label = { Text(stringResource(R.string.rc41d2_key)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), enabled = !busy, modifier = Modifier.fillMaxWidth())
                Row {
                    Checkbox(checked = localHttp, enabled = !busy, onCheckedChange = {
                        localHttp = it; apiKey = ""; proposal = null; response = ""
                    })
                    Text(stringResource(R.string.rc41d2_local))
                }
                TextButton(enabled = !busy && apiBase.isNotBlank() && apiModel.isNotBlank(), onClick = { aiConfirm = true }) {
                    Text(stringResource(R.string.rc41d2_generate))
                }
                if (aiConfirm) AlertDialog(onDismissRequest = { aiConfirm = false },
                    title = { Text(stringResource(R.string.rc41d2_title)) },
                    text = { Text(stringResource(R.string.rc41d2_confirm_generate, apiBase)) },
                    confirmButton = { TextButton(onClick = {
                        aiConfirm = false
                        task {
                            proposal = null; response = ""; aiError = false
                            try {
                                val cfg = WorkshopAiTransport.Config.create(apiBase, apiModel, apiKey, localHttp)
                                response = WorkshopAiTransport.generateManga(cfg, found)
                                proposal = withContext(Dispatchers.Default) {
                                    MangaWorkshopAi.verify(response, found, draft, search, toc, pages, MangaWorkshopSource.cdnOrigin(liveCdn))
                                }
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { aiError = true }
                        }
                    }) { Text(stringResource(android.R.string.ok)) } },
                    dismissButton = { TextButton(onClick = { aiConfirm = false }) { Text(stringResource(android.R.string.cancel)) } })
            }
            proposal?.let { verified ->
                Text(stringResource(R.string.rc41e1_result, verified.preview.works.size, verified.preview.chapters.size, verified.preview.pages.size))
                Text(verified.form.pageSelector + " · " + verified.form.pageAttribute)
                TextButton(enabled = !busy, onClick = { edit(verified.form); preview = verified.preview }) {
                    Text(stringResource(R.string.rc41d1_apply))
                }
            }
        }
        if (aiError) Text(stringResource(R.string.rc41e4_error), color = MaterialTheme.colorScheme.error)
        if (failed) Text(stringResource(R.string.rc41a_failed), color = MaterialTheme.colorScheme.error)
        preview?.let { report ->
            Text(stringResource(R.string.rc41e1_result, report.works.size, report.chapters.size, report.pages.size))
            Text(report.works.first().title + " · " + report.chapters.first().title)
            report.pages.take(5).forEachIndexed { index, url ->
                Text("${index + 1}. ${url.take(200)}", style = MaterialTheme.typography.bodySmall)
            }
        }
        }
        if (validated) {
            Text(stringResource(if (registered == null) R.string.rc41e2_title else R.string.rc41e3_open), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(if (registered == null) R.string.rc41e2_notice else R.string.rc41e3_read_notice), style = MaterialTheme.typography.bodySmall)
            WorkshopField(liveQuery, R.string.rc41d3_query, 256) {
                liveQuery = it; resetLive()
            }
            if (registered == null && !formMode) WorkshopField(liveCdn, R.string.rc41e2_cdn, 512) {
                liveCdn = it; resetLive(); clearAssistant(); preview = null; stored = false
            }
            Button(enabled = !busy && liveQuery.isNotBlank(), onClick = {
                val url = runCatching {
                    val source = MangaWorkshopSource.parse(raw)
                    MangaWorkshopSource.cdnOrigin(liveCdn)
                    MangaWorkshopOnline.chapterUrl(source, MangaWorkshopSource.searchUrl(source, liveQuery.trim())).toString()
                }.getOrNull()
                if (url == null) liveError = true else liveConfirm = "search" to url
            }) { Text(stringResource(R.string.rc41e2_search)) }
            if (registered != null) {
                Text(stringResource(R.string.rc41e3_shelf), style = MaterialTheme.typography.titleSmall)
                savedBooks.forEach { book ->
                    Text(book.title)
                    Row {
                        TextButton(enabled = !busy, onClick = { liveConfirm = "directory" to book.url }) {
                            Text(stringResource(R.string.rc41e3_open))
                        }
                        TextButton(enabled = !busy, onClick = { savedBookRemove = book }) {
                            Text(stringResource(R.string.rc41e3_remove))
                        }
                    }
                    if (book.chapterUrl != null) Text(stringResource(R.string.rc41e3_checkpoint_exists),
                        style = MaterialTheme.typography.bodySmall)
                }
                selectedBook?.let { book ->
                    TextButton(enabled = !busy && savedBooks.none { it.url == book.url }, onClick = {
                        task {
                            withContext(Dispatchers.IO) { mangaRegistry.saveBook(registered, book) }
                            savedBooks = withContext(Dispatchers.IO) { mangaRegistry.books(registered) }
                        }
                    }) { Text(stringResource(R.string.rc41e3_save_book)) }
                }
                savedBookRemove?.let { book ->
                    AlertDialog(onDismissRequest = { savedBookRemove = null },
                        title = { Text(stringResource(R.string.rc41e3_remove)) },
                        text = { Text(stringResource(R.string.rc41e3_book_remove_confirm, book.title)) },
                        confirmButton = { TextButton(onClick = {
                            savedBookRemove = null
                            task {
                                withContext(Dispatchers.IO) { mangaRegistry.removeBook(registered, book) }
                                savedBooks = withContext(Dispatchers.IO) { mangaRegistry.books(registered) }
                            }
                        }) { Text(stringResource(android.R.string.ok)) } },
                        dismissButton = { TextButton(onClick = { savedBookRemove = null }) { Text(stringResource(android.R.string.cancel)) } })
                }
            }
            if (liveWorks.isNotEmpty()) {
                Text(stringResource(R.string.rc41e2_works, liveWorks.size))
                liveWorks.take(20).forEach { item ->
                    TextButton(enabled = !busy, onClick = { liveConfirm = "directory" to item.url }) { Text(item.title) }
                }
            }
            if (liveChapters.isNotEmpty()) {
                Text(stringResource(R.string.rc41e2_chapters, liveChapters.size))
                val checkpoint = savedBooks.firstOrNull { it.url == selectedBook?.url }?.chapterUrl
                if (checkpoint != null) {
                    val match = liveChapters.firstOrNull { it.url == checkpoint }
                    if (match == null) Text(stringResource(R.string.rc41e3_chapter_missing), style = MaterialTheme.typography.bodySmall)
                    else TextButton(enabled = !busy, onClick = { liveConfirm = "chapter" to match.url }) {
                        Text(stringResource(R.string.rc41e3_resume, match.title))
                    }
                }
                val visibleChapters = liveChapters.take(batchVisibleChapterCount.coerceAtMost(liveChapters.size))
                val activeSelectedBook = selectedBook
                if (registered != null && activeSelectedBook != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = !busy && visibleChapters.isNotEmpty(), onClick = {
                            val remainingSlots = (100 - batchSelectedChapterUrls.size).coerceAtLeast(0)
                            val additionalUrls = visibleChapters.asSequence()
                                .map { it.url }
                                .filterNot { it in batchSelectedChapterUrls }
                                .take(remainingSlots)
                                .toSet()
                            batchSelectedChapterUrls = batchSelectedChapterUrls + additionalUrls
                        }) { Text(stringResource(R.string.rc43m_select_visible)) }
                        TextButton(enabled = !busy && batchSelectedChapterUrls.isNotEmpty(), onClick = {
                            batchSelectedChapterUrls = emptySet()
                        }) { Text(stringResource(R.string.rc43m_clear_selection)) }
                    }
                    Text(
                        stringResource(R.string.rc43m_selection_count, batchSelectedChapterUrls.size),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    val activeQueueForWork = batchJobRecords.any { job ->
                        job.registrySourceId == registered.id &&
                            job.workUrl == activeSelectedBook.url &&
                            (
                                job.state in setOf(
                                    ComicOfflineBatchJobState.QUEUED,
                                    ComicOfflineBatchJobState.RUNNING,
                                ) ||
                                    batchWorkInfos.any { info ->
                                        info.tags.contains("comic_offline_batch:${job.id}") &&
                                            !info.state.isFinished
                                    }
                                )
                    }
                    Button(
                        enabled = !busy && !activeQueueForWork &&
                            batchSelectedChapterUrls.isNotEmpty() && batchSelectedChapterUrls.size <= 100,
                        onClick = { batchDownloadConfirm = true },
                    ) {
                        Text(stringResource(R.string.rc43m_download_selected, batchSelectedChapterUrls.size))
                    }
                    if (activeQueueForWork) {
                        Text(stringResource(R.string.rc43n_queue_already_active), style = MaterialTheme.typography.bodySmall)
                    }
                }
                visibleChapters.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (registered != null && selectedBook != null) {
                            Checkbox(
                                checked = item.url in batchSelectedChapterUrls,
                                enabled = !busy && (item.url in batchSelectedChapterUrls ||
                                    batchSelectedChapterUrls.size < 100),
                                onCheckedChange = { checked ->
                                    batchSelectedChapterUrls = if (checked) {
                                        batchSelectedChapterUrls + item.url
                                    } else {
                                        batchSelectedChapterUrls - item.url
                                    }
                                },
                            )
                        }
                        TextButton(enabled = !busy, onClick = { liveConfirm = "chapter" to item.url }) {
                            Text(item.title)
                        }
                    }
                }
                if (liveChapters.size > visibleChapters.size) {
                    TextButton(enabled = !busy, onClick = {
                        batchVisibleChapterCount = (batchVisibleChapterCount + 20).coerceAtMost(liveChapters.size)
                    }) { Text(stringResource(R.string.rc43m_show_more)) }
                }
                if (liveChapters.size > 100 || batchSelectedChapterUrls.size >= 100) {
                    Text(stringResource(R.string.rc43m_selection_limit), style = MaterialTheme.typography.bodySmall)
                }
            }
            val currentBatchJobs = batchJobRecords
            if (currentBatchJobs.isNotEmpty()) {
                Text(stringResource(R.string.rc43n_background_jobs), style = MaterialTheme.typography.titleSmall)
                currentBatchJobs.forEach { job ->
                    val jobWorkInfos = batchWorkInfos.filter {
                        it.tags.contains("comic_offline_batch:${job.id}")
                    }
                    val activeWorkInfo = jobWorkInfos.firstOrNull { !it.state.isFinished }
                    val displayState = if (job.state in setOf(
                            ComicOfflineBatchJobState.SUCCEEDED,
                            ComicOfflineBatchJobState.PARTIAL_FAILURE,
                            ComicOfflineBatchJobState.CANCELLED,
                            ComicOfflineBatchJobState.FAILED,
                        )) {
                        job.state
                    } else {
                        when (activeWorkInfo?.state) {
                            androidx.work.WorkInfo.State.ENQUEUED,
                            androidx.work.WorkInfo.State.BLOCKED -> ComicOfflineBatchJobState.QUEUED
                            androidx.work.WorkInfo.State.RUNNING -> ComicOfflineBatchJobState.RUNNING
                            else -> job.state
                        }
                    }
                    val isActive = activeWorkInfo != null ||
                        displayState == ComicOfflineBatchJobState.QUEUED ||
                        displayState == ComicOfflineBatchJobState.RUNNING
                    val stateResource = when (displayState) {
                        ComicOfflineBatchJobState.QUEUED -> R.string.rc43n_job_queued
                        ComicOfflineBatchJobState.RUNNING -> R.string.rc43n_job_running
                        ComicOfflineBatchJobState.SUCCEEDED -> R.string.rc43n_job_succeeded
                        ComicOfflineBatchJobState.PARTIAL_FAILURE -> R.string.rc43n_job_partial
                        ComicOfflineBatchJobState.CANCELLED -> R.string.rc43n_job_cancelled
                        ComicOfflineBatchJobState.FAILED -> R.string.rc43n_job_failed
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(job.workTitle, style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(stateResource), style = MaterialTheme.typography.bodySmall)
                        Text(
                            stringResource(
                                R.string.rc43n_job_progress,
                                job.completedChapters,
                                job.totalChapters,
                                job.downloadedPages,
                                job.totalPages,
                                job.downloadedBytes / (1024f * 1024f),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        job.currentChapterTitle?.let { title ->
                            Text(stringResource(R.string.rc43n_current_chapter, title), style = MaterialTheme.typography.bodySmall)
                        }
                        if (job.failureType == "ComicOfflineBatchSourceChangedException") {
                            Text(
                                stringResource(R.string.rc43n_source_changed),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (job.failures.isNotEmpty()) {
                            Text(
                                stringResource(
                                    R.string.rc43n_failed_chapters,
                                    job.failures.joinToString("、") { it.chapterTitle }.take(500),
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (isActive) {
                                TextButton(enabled = !busy, onClick = {
                                    task {
                                        comicOfflineBatchDownloadScheduler.cancel(job.id)
                                        batchJobRecords = comicOfflineBatchDownloadScheduler.listJobs()
                                    }
                                }) { Text(stringResource(R.string.rc43n_stop_job)) }
                            } else if (displayState in setOf(
                                    ComicOfflineBatchJobState.PARTIAL_FAILURE,
                                    ComicOfflineBatchJobState.CANCELLED,
                                    ComicOfflineBatchJobState.FAILED,
                                ) && job.failureType != "ComicOfflineBatchSourceChangedException") {
                                TextButton(enabled = !busy, onClick = {
                                    task {
                                        comicOfflineBatchDownloadScheduler.retry(job.id)
                                        batchJobRecords = comicOfflineBatchDownloadScheduler.listJobs()
                                    }
                                }) { Text(stringResource(R.string.rc43n_retry_job)) }
                            }
                            if (!isActive) {
                                TextButton(enabled = !busy, onClick = {
                                    task {
                                        comicOfflineBatchDownloadScheduler.delete(job.id)
                                        batchJobRecords = comicOfflineBatchDownloadScheduler.listJobs()
                                    }
                                }) { Text(stringResource(R.string.rc43n_remove_job)) }
                            }
                        }
                    }
                }
            }
            if (batchDownloadConfirm) {
                AlertDialog(
                    onDismissRequest = { batchDownloadConfirm = false },
                    title = { Text(stringResource(R.string.rc43m_confirm_title)) },
                    text = {
                        Text(
                            stringResource(
                                R.string.rc43m_confirm_message,
                                batchSelectedChapterUrls.size,
                                selectedBook?.title.orEmpty(),
                            ),
                        )
                    },
                    confirmButton = {
                        TextButton(enabled = !busy, onClick = {
                            batchDownloadConfirm = false
                            val sourceEntry = registered
                            val work = selectedBook
                            val selected = liveChapters.filter { it.url in batchSelectedChapterUrls }
                            task {
                                val activeEntry = requireNotNull(sourceEntry) { "Comic source is no longer selected" }
                                val activeWork = requireNotNull(work) { "Comic work is no longer selected" }
                                withContext(Dispatchers.IO) { mangaRegistry.requireEnabled(activeEntry) }
                                require(selected.isNotEmpty() && selected.size == batchSelectedChapterUrls.size) {
                                    "One or more selected chapters are no longer available"
                                }
                                val queue = selected.map { item ->
                                    ComicChapter(
                                        sourceId = mangaWorkshopComicSourceId(activeEntry.id),
                                        workUrl = activeWork.url,
                                        title = item.title,
                                        url = item.url,
                                        ordinal = liveChapters.indexOf(item),
                                    )
                                }
                                val sourceScope = "${activeEntry.id}\n${activeEntry.raw}\n${activeEntry.cdn}"
                                comicOfflineBatchDownloadScheduler.enqueue(
                                    registrySourceId = activeEntry.id,
                                    sourceScope = sourceScope,
                                    workUrl = activeWork.url,
                                    workTitle = activeWork.title,
                                    chapters = queue,
                                )
                                batchJobRecords = comicOfflineBatchDownloadScheduler.listJobs()
                            }
                        }) { Text(stringResource(R.string.rc43n_enqueue_job)) }
                    },
                    dismissButton = {
                        TextButton(onClick = { batchDownloadConfirm = false }) {
                            Text(stringResource(android.R.string.cancel))
                        }
                    },
                )
            }
            liveChapter?.let { chapter ->
                resumeNotice?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                Text(stringResource(R.string.rc41e2_page, liveIndex + 1, chapter.pages.size))
                Text(chapter.pages[liveIndex].take(240), style = MaterialTheme.typography.bodySmall)
                if (registered != null) {
                    Button(enabled = !busy, onClick = { readerConfirm = true }) {
                        Text(stringResource(R.string.rc41e5_open))
                    }
                    if (readerConfirm) {
                        val cdn = chapter.cdn?.toString() ?: chapter.source.base.toString()
                        AlertDialog(onDismissRequest = { readerConfirm = false },
                            title = { Text(stringResource(R.string.rc41e5_open)) },
                            text = { Text(stringResource(R.string.rc41e5_consent, chapter.pages.size, chapter.source.base.toString(), cdn)) },
                            confirmButton = { TextButton(onClick = {
                                readerConfirm = false
                                task {
                                    if (arguments?.getString(ARG_MANGA_MODE) != null) check(integratedMangaAllowed())
                                    withContext(Dispatchers.IO) { mangaRegistry.requireEnabled(registered) }
                                    liveImage = null
                                    readerOpen = true
                                }
                            }) { Text(stringResource(android.R.string.ok)) } },
                            dismissButton = { TextButton(onClick = { readerConfirm = false }) { Text(stringResource(android.R.string.cancel)) } })
                    }
                    if (readerOpen) {
                        val currentDirectoryIndex = liveChapters.indexOfFirst { it.url == chapter.url }
                        MangaWorkshopReader(
                            chapter = chapter,
                            comicPages = liveComicPages,
                            pageContentLoader = ComicPageContentLoader(requireNotNull(liveEngine)),
                            diskCache = comicPageDiskCache,
                            offlineStore = comicOfflineChapterStore,
                            initialIndex = liveIndex,
                            registry = mangaRegistry,
                            entry = registered,
                            savedBook = savedBooks.firstOrNull { it.url == selectedBook?.url },
                            rightToLeft = comicReaderRightToLeft,
                            onRightToLeftChange = { comicReaderRightToLeft = it },
                            autoSave = comicReaderAutoSave,
                            onAutoSaveChange = { comicReaderAutoSave = it },
                            canOpenPreviousChapter = currentDirectoryIndex > 0,
                            canOpenNextChapter = currentDirectoryIndex >= 0 &&
                                currentDirectoryIndex < liveChapters.lastIndex,
                            offlineWorkUrl = selectedBook?.url,
                            offlineWorkTitle = selectedBook?.title,
                            offlineChapterTitle = liveChapters.firstOrNull { it.url == chapter.url }?.title
                                ?.take(300)?.takeIf { it.isNotBlank() }
                                ?: stringResource(
                                    R.string.rc43k_chapter_fallback,
                                    currentDirectoryIndex.coerceAtLeast(0) + 1,
                                ),
                            offlineChapterOrdinal = currentDirectoryIndex.coerceAtLeast(0),
                            onChapterBoundary = { direction ->
                                val nextIndex = if (currentDirectoryIndex >= 0) {
                                    ComicChapterNavigation.targetChapterIndex(
                                        currentChapterIndex = currentDirectoryIndex,
                                        chapterCount = liveChapters.size,
                                        direction = direction,
                                    )
                                } else null
                                val nextItem = nextIndex?.let(liveChapters::getOrNull)
                                if (nextIndex != null && nextItem != null && !busy) {
                                    readerOpen = false
                                    task {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                mangaRegistry.requireEnabled(registered)
                                            }
                                            val work = requireNotNull(selectedBook) { "Work is no longer selected" }
                                            val engine = requireNotNull(liveEngine) { "Comic source engine is unavailable" }
                                            val nextComicChapter = ComicChapter(
                                                sourceId = registered.id,
                                                workUrl = work.url,
                                                title = nextItem.title,
                                                url = nextItem.url,
                                                ordinal = nextIndex,
                                            )
                                            val pageList = engine.pages(nextComicChapter)
                                            val nextChapter = MangaWorkshopOnline.Chapter(
                                                source = chapter.source,
                                                url = nextComicChapter.url,
                                                cdn = chapter.cdn,
                                                pages = pageList.map { it.url },
                                            )
                                            val refreshedBooks = withContext(Dispatchers.IO) {
                                                mangaRegistry.books(registered)
                                            }
                                            savedBooks = refreshedBooks
                                            val saved = refreshedBooks.firstOrNull { it.url == work.url }
                                            val resumed = saved?.let { mangaRegistry.resumeIndex(it, nextChapter) }
                                            liveComicPages = pageList
                                            liveChapter = nextChapter
                                            liveIndex = mangaRegistry.initialPageIndex(saved, nextChapter, 0)
                                            resumeNotice = when {
                                                saved?.chapterUrl != nextChapter.url -> null
                                                resumed != null -> R.string.rc41e3_resume_ok
                                                else -> R.string.rc41e3_page_missing
                                            }
                                            liveImage = null
                                            readerOpen = true
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            liveError = true
                                            readerOpen = true
                                        }
                                    }
                                }
                            },
                        ) { page ->
                            readerOpen = false
                            liveIndex = page
                            liveImage = null
                            task {
                                savedBooks = withContext(Dispatchers.IO) { mangaRegistry.books(registered) }
                            }
                        }
                    }
                }
                Row {
                    TextButton(enabled = !busy && liveIndex > 0, onClick = {
                        liveIndex--; liveImage = null
                    }) { Text(stringResource(R.string.rc41b_previous)) }
                    TextButton(enabled = !busy && liveIndex + 1 < chapter.pages.size, onClick = {
                        liveIndex++; liveImage = null
                    }) { Text(stringResource(R.string.rc38d_next)) }
                }
                Button(enabled = !busy, onClick = {
                    liveConfirm = "image" to chapter.pages[liveIndex]
                }) { Text(stringResource(R.string.rc41e2_load_page)) }
                liveImage?.let { image ->
                    if (registered != null) {
                        val book = savedBooks.firstOrNull { it.url == selectedBook?.url }
                        if (book != null) TextButton(enabled = !busy, onClick = {
                            task {
                                withContext(Dispatchers.IO) { mangaRegistry.checkpoint(registered, book, chapter, liveIndex) }
                                savedBooks = withContext(Dispatchers.IO) { mangaRegistry.books(registered) }
                            }
                        }) { Text(stringResource(R.string.rc41e3_save_progress)) }
                    }
                    Text(stringResource(R.string.rc41e2_image_info, image.width, image.height, image.bytes))
                    androidx.compose.foundation.Image(bitmap = image.bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.rc41e2_page, liveIndex + 1, chapter.pages.size),
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                }
            }
            if (liveError) Text(stringResource(R.string.rc41e2_error), color = MaterialTheme.colorScheme.error)
            liveConfirm?.let { pending ->
                AlertDialog(onDismissRequest = { liveConfirm = null },
                    title = { Text(stringResource(R.string.rc41e2_title)) },
                    text = { Text(stringResource(R.string.rc41e2_confirm, pending.second)) },
                    confirmButton = {
                        TextButton(onClick = {
                            liveConfirm = null
                            task {
                                liveError = false
                                try {
                                    if (arguments?.getString(ARG_MANGA_MODE) != null) check(integratedMangaAllowed())
                                    if (registered != null) withContext(Dispatchers.IO) { mangaRegistry.requireEnabled(registered) }
                                    val source = MangaWorkshopSource.parse(raw)
                                    val sourceId = registered?.id ?: "draft:${source.base.host.hashCode()}"
                                    val engineKey = "$sourceId:${raw.hashCode()}:${liveCdn.hashCode()}:${registered?.enabled}"
                                    val engine = liveEngine?.takeIf { liveEngineKey == engineKey }
                                        ?: ComicSourceEngine(
                                            adapters = listOf(
                                                MangaWorkshopCssAdapter(
                                                    sourceId = sourceId,
                                                    raw = raw,
                                                    cdnRaw = liveCdn,
                                                    enabled = registered?.enabled ?: true,
                                                    ensureSourceEnabled = {
                                                        if (registered != null) {
                                                            withContext(Dispatchers.IO) { mangaRegistry.requireEnabled(registered) }
                                                        }
                                                    },
                                                    allowed = {
                                                        arguments?.getString(ARG_MANGA_MODE) == null || integratedMangaAllowed()
                                                    },
                                                ),
                                            ),
                                            maxSources = 1,
                                            maxResultsPerSource = MangaWorkshopBatch.MAX_PER_SOURCE,
                                        )
                                    when (pending.first) {
                                        "search" -> {
                                            resetLive()
                                            require(MangaWorkshopSource.searchUrl(source, liveQuery.trim()) == pending.second)
                                            val section = engine.search(liveQuery.trim(), listOf(sourceId)).single()
                                            check(section.failure == null)
                                            liveWorks = section.works.map { MangaWorkshopSource.Item(it.title, it.url) }
                                        }
                                        "directory" -> {
                                            val item = liveWorks.firstOrNull { it.url == pending.second }
                                                ?: savedBooks.firstOrNull { it.url == pending.second }?.let { MangaWorkshopSource.Item(it.title, it.url) }
                                                ?: error("Work no longer selected")
                                            selectedBook = null; resumeNotice = null
                                            liveChapters = emptyList(); liveChapter = null; liveComicPages = emptyList(); liveImage = null
                                            val work = ComicWork(sourceId, item.title, item.url)
                                            liveChapters = engine.chapters(work).map { MangaWorkshopSource.Item(it.title, it.url) }
                                            selectedBook = item
                                        }
                                        "chapter" -> {
                                            val item = liveChapters.firstOrNull { it.url == pending.second }
                                                ?: error("Chapter no longer selected")
                                            val work = selectedBook ?: error("Work no longer selected")
                                            liveChapter = null; liveComicPages = emptyList(); liveImage = null; liveIndex = 0; resumeNotice = null
                                            val chapter = ComicChapter(
                                                sourceId = sourceId,
                                                workUrl = work.url,
                                                title = item.title,
                                                url = item.url,
                                                ordinal = liveChapters.indexOf(item),
                                            )
                                            val pageList = engine.pages(chapter)
                                            liveComicPages = pageList
                                            liveChapter = MangaWorkshopOnline.Chapter(
                                                source = source,
                                                url = chapter.url,
                                                cdn = MangaWorkshopSource.cdnOrigin(liveCdn),
                                                pages = pageList.map { it.url },
                                            )
                                            val book = savedBooks.firstOrNull { it.url == selectedBook?.url }
                                            val loaded = requireNotNull(liveChapter)
                                            if (book != null && book.chapterUrl == loaded.url) {
                                                val index = mangaRegistry.resumeIndex(book, loaded)
                                                if (index != null) {
                                                    liveIndex = index
                                                    resumeNotice = R.string.rc41e3_resume_ok
                                                } else resumeNotice = R.string.rc41e3_page_missing
                                            }
                                        }
                                        "image" -> {
                                            val chapter = requireNotNull(liveChapter)
                                            require(chapter.pages[liveIndex] == pending.second)
                                            val comicPage = requireNotNull(liveComicPages.getOrNull(liveIndex))
                                            liveImage = null
                                            val content = requireNotNull(ComicPageContentLoader(engine).load(comicPage))
                                            liveImage = MangaWorkshopOnline.image(content)
                                        }
                                    }
                                    liveEngine = engine
                                    liveEngineKey = engineKey
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    liveError = true
                                }
                            }
                        }) { Text(stringResource(android.R.string.ok)) }
                    },
                    dismissButton = { TextButton(onClick = { liveConfirm = null }) {
                        Text(stringResource(android.R.string.cancel))
                    } }
                )
            }
        }
        if (registered == null) {
        Button(enabled = !busy && validated && !stored, onClick = { registerConfirm = true }) {
            Text(stringResource(R.string.rc41e3_register))
        }
        if (stored) Text(stringResource(R.string.rc41e3_registered))
        if (registerConfirm) {
            AlertDialog(onDismissRequest = { registerConfirm = false },
                title = { Text(stringResource(R.string.rc41e3_register)) },
                text = { Text(stringResource(R.string.rc41e3_register_confirm)) },
                confirmButton = { TextButton(onClick = {
                    registerConfirm = false
                    task {
                        withContext(Dispatchers.IO) { mangaRegistry.create(raw, liveCdn) }
                        stored = true
                    }
                }) { Text(stringResource(android.R.string.ok)) } },
                dismissButton = { TextButton(onClick = { registerConfirm = false }) { Text(stringResource(android.R.string.cancel)) } })
        }
        TextButton(enabled = !busy && validated, onClick = {
            val clipboard = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Manga source draft", raw))
        }) { Text(stringResource(R.string.rc41e1_copy)) }
        TextButton(enabled = !busy && validated && pendingMangaSourceExport == null, onClick = {
            try {
                pendingMangaSourceExport = MangaWorkshopFile.encode(raw, liveCdn)
                mangaWorkshopCreator.launch("manga-source.json")
            } catch (_: Exception) {
                pendingMangaSourceExport = null
                message = getString(R.string.tsubaki_online_discovery_error)
            }
        }) { Text(stringResource(R.string.rc56b_manga_export)) }
        }
    }

    @Composable
    private fun RelativeFieldPickerContent(
        sample: String,
        rows: String,
        base: String,
        manga: Boolean,
        allowAuthor: Boolean = false,
        onPick: (WorkshopRelativeFields.Kind, WorkshopRelativeFields.Choice) -> Unit,
    ) {
        var open by remember(sample, rows, base, manga) { mutableStateOf(false) }
        var kind by remember(sample, rows, base, manga) { mutableStateOf(WorkshopRelativeFields.Kind.TITLE) }
        var report by remember(sample, rows, base, manga) { mutableStateOf<WorkshopRelativeFields.Result?>(null) }
        var failed by remember(sample, rows, base, manga) { mutableStateOf(false) }
        TextButton(enabled = !busy && sample.isNotBlank() && rows.isNotBlank(), onClick = {
            open = !open
        }) { Text(stringResource(R.string.rc56g_picker)) }
        if (open) {
            Text(stringResource(R.string.rc56g_notice), style = MaterialTheme.typography.bodySmall)
            Row {
                val kinds = listOf(WorkshopRelativeFields.Kind.TITLE, WorkshopRelativeFields.Kind.LINK) +
                    if (allowAuthor) listOf(WorkshopRelativeFields.Kind.AUTHOR) else emptyList()
                kinds.forEach { item ->
                    TextButton(enabled = !busy && kind != item, onClick = {
                        kind = item; report = null; failed = false
                    }) {
                        Text(stringResource(when (item) {
                            WorkshopRelativeFields.Kind.TITLE -> R.string.rc56g_title
                            WorkshopRelativeFields.Kind.LINK -> R.string.rc56g_link
                            WorkshopRelativeFields.Kind.AUTHOR -> R.string.rc41b_author
                        }))
                    }
                }
            }
            TextButton(enabled = !busy, onClick = {
                val selectedKind = kind
                task {
                    val found = withContext(Dispatchers.Default) {
                        runCatching { WorkshopRelativeFields.inspect(sample, rows, base, selectedKind, manga) }.getOrNull()
                    }
                    if (kind == selectedKind) { report = found; failed = found == null }
                }
            }) { Text(stringResource(R.string.rc56g_analyze)) }
            if (failed) Text(stringResource(R.string.rc41a_failed), color = MaterialTheme.colorScheme.error)
            report?.let { result ->
                Text(stringResource(R.string.rc56g_count, result.rows, result.choices.size),
                    style = MaterialTheme.typography.bodySmall)
                result.choices.forEach { choice ->
                    Text(choice.selector + " · " + (choice.attribute ?: "text"),
                        style = MaterialTheme.typography.bodySmall)
                    if (choice.examples.isNotEmpty()) Text(choice.examples.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = { onPick(kind, choice) }) {
                        Text(stringResource(R.string.rc41d1_apply))
                    }
                }
            }
        }
    }

    @Composable
    private fun StaticDomPickerContent(
        sample: String,
        target: WorkshopDomPicker.Target,
        onPick: (String, String?) -> Unit,
    ) {
        var open by remember(sample, target) { mutableStateOf(false) }
        var result by remember(sample, target) { mutableStateOf<WorkshopDomPicker.Result?>(null) }
        var selected by remember(sample, target) { mutableIntStateOf(-1) }
        var page by remember(sample, target) { mutableIntStateOf(0) }
        var failed by remember(sample, target) { mutableStateOf(false) }
        TextButton(enabled = !busy && sample.isNotBlank(), onClick = {
            if (open) open = false
            else task {
                val found = withContext(Dispatchers.Default) {
                    runCatching { WorkshopDomPicker.inspect(sample, target) }.getOrNull()
                }
                result = found; selected = -1; page = 0; failed = found == null; open = true
            }
        }) { Text(stringResource(R.string.rc56f_picker)) }
        if (open) {
            Text(stringResource(R.string.rc56f_notice), style = MaterialTheme.typography.bodySmall)
            if (failed) Text(stringResource(R.string.rc41a_failed), color = MaterialTheme.colorScheme.error)
            result?.let { found ->
                if (found.truncated) Text(stringResource(R.string.rc56f_truncated), style = MaterialTheme.typography.bodySmall)
                if (found.nodes.isEmpty()) Text(stringResource(R.string.rc41c_none))
                val start = page * 12
                found.nodes.drop(start).take(12).forEachIndexed { index, node ->
                    val ordinal = start + index
                    TextButton(enabled = !busy, onClick = { selected = ordinal }) {
                        val indent = "  ".repeat(node.depth.coerceAtMost(5))
                        Text("$indent<${node.tag}> ${node.text}", color = if (selected == ordinal)
                            MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row {
                    TextButton(enabled = !busy && page > 0, onClick = { page--; selected = -1 }) {
                        Text(stringResource(R.string.rc41b_previous))
                    }
                    TextButton(enabled = !busy && start + 12 < found.nodes.size, onClick = { page++; selected = -1 }) {
                        Text(stringResource(R.string.rc38d_next))
                    }
                }
                found.nodes.getOrNull(selected)?.let { node ->
                    node.choices.forEach { choice ->
                        Text(stringResource(R.string.rc56f_matches, choice.selector, choice.matches),
                            style = MaterialTheme.typography.bodySmall)
                        if (target == WorkshopDomPicker.Target.IMAGE) {
                            Row {
                                node.imageAttributes.forEach { attr ->
                                    TextButton(enabled = !busy, onClick = {
                                        onPick(choice.selector, attr); open = false
                                    }) { Text(attr) }
                                }
                            }
                        } else {
                            TextButton(enabled = !busy, onClick = {
                                onPick(choice.selector, null); open = false
                            }) { Text(stringResource(R.string.rc41d1_apply)) }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun NovelApiWizardContent() {
        var form by remember { mutableStateOf(NovelApiWizard.Form()) }
        var query by remember { mutableStateOf("") }
        var stage by remember { mutableIntStateOf(0) }
        var samples by remember { mutableStateOf(List(4) { "" }) }
        var report by remember { mutableStateOf<WorkshopJsonAnalyzer.Report?>(null) }
        var verified by remember { mutableStateOf<NovelApiWizard.Preview?>(null) }
        var failed by remember { mutableStateOf(false) }
        fun change(next: NovelApiWizard.Form) { form = next; verified = null; failed = false }
        Text(stringResource(R.string.rc56e_notice), style = MaterialTheme.typography.bodySmall)
        WorkshopField(form.name, R.string.rc41b_name, 100) { change(form.copy(name = it)) }
        WorkshopField(form.base, R.string.rc41b_url, 2048) { change(form.copy(base = it)) }
        WorkshopField(form.endpoint, R.string.rc56d_endpoint, 2048) { change(form.copy(endpoint = it)) }
        WorkshopField(form.parameter, R.string.rc56d_parameter, 64) { change(form.copy(parameter = it)) }
        WorkshopField(form.pageParameter, R.string.rc56e_page_parameter, 64) { change(form.copy(pageParameter = it)) }
        Row {
            TextButton(enabled = !busy && form.mode != "query", onClick = { change(form.copy(mode = "query")) }) { Text("GET") }
            TextButton(enabled = !busy && form.mode != "form", onClick = { change(form.copy(mode = "form")) }) { Text("POST") }
            Text(if (form.mode == "query") "GET" else "POST", modifier = Modifier.padding(top = 12.dp))
        }
        WorkshopField(query, R.string.rc41d3_query, 256) { query = it; verified = null }
        Text(stringResource(when (stage) {
            0 -> R.string.rc41b_search
            1 -> R.string.rc56e_details
            2 -> R.string.rc41b_toc
            else -> R.string.rc41b_body
        }), style = MaterialTheme.typography.titleSmall)
        Row {
            TextButton(enabled = !busy && stage > 0, onClick = { stage--; report = null }) {
                Text(stringResource(R.string.rc41b_previous))
            }
            TextButton(enabled = !busy && stage < 3, onClick = { stage++; report = null }) {
                Text(stringResource(R.string.rc38d_next))
            }
        }
        OutlinedTextField(value = samples[stage], onValueChange = { value ->
            samples = samples.mapIndexed { index, old ->
                if (index == stage) value.take(WorkshopJsonAnalyzer.MAX_SAMPLE) else old
            }
            report = null; verified = null; failed = false
        }, enabled = !busy, label = { Text(stringResource(R.string.rc56c_sample)) },
            minLines = 3, maxLines = 6, modifier = Modifier.fillMaxWidth())
        TextButton(enabled = !busy && samples[stage].isNotBlank(), onClick = {
            val index = stage
            val sample = samples[index]
            task {
                val found = withContext(Dispatchers.Default) {
                    runCatching { WorkshopJsonAnalyzer.analyze(sample) }.getOrNull()
                }
                if (stage == index && samples[index] == sample) {
                    report = found; failed = found == null
                }
            }
        }) { Text(stringResource(R.string.rc56c_analyze)) }
        report?.let { found ->
            OutlinedTextField(value = found.json(), onValueChange = {}, readOnly = true,
                label = { Text(stringResource(R.string.rc56c_report)) },
                minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
            if (stage == 0 || stage == 2) found.arrays.forEach { candidate ->
                val title = candidate.titleFields.firstOrNull()
                val link = candidate.linkFields.firstOrNull()
                if (title != null && link != null) {
                    Text("${candidate.rows} · $title · $link", style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = {
                        if (stage == 0) change(form.copy(searchRows = candidate.rows, searchTitle = title, searchLink = link))
                        else change(form.copy(tocRows = candidate.rows, tocTitle = title, tocLink = link))
                    }) { Text(stringResource(R.string.rc41d1_apply)) }
                }
            }
            if (stage == 3) found.bodyFields.forEach { field ->
                TextButton(enabled = !busy, onClick = { change(form.copy(body = field)) }) { Text(field) }
            }
        }
        when (stage) {
            0 -> {
                WorkshopField(form.searchRows, R.string.rc41b_book_list, 480) { change(form.copy(searchRows = it)) }
                WorkshopField(form.searchTitle, R.string.rc41b_book_name, 480) { change(form.copy(searchTitle = it)) }
                WorkshopField(form.searchLink, R.string.rc41b_book_url, 480) { change(form.copy(searchLink = it)) }
                WorkshopField(form.searchAuthor, R.string.rc41b_author, 480) { change(form.copy(searchAuthor = it)) }
            }
            1 -> {
                WorkshopField(form.detailToc, R.string.rc56e_toc_link, 480) { change(form.copy(detailToc = it)) }
                WorkshopField(form.detailIntro, R.string.rc56e_intro, 480) { change(form.copy(detailIntro = it)) }
            }
            2 -> {
                WorkshopField(form.tocRows, R.string.rc41b_chapter_list, 480) { change(form.copy(tocRows = it)) }
                WorkshopField(form.tocTitle, R.string.rc41b_chapter_name, 480) { change(form.copy(tocTitle = it)) }
                WorkshopField(form.tocLink, R.string.rc41b_chapter_url, 480) { change(form.copy(tocLink = it)) }
                WorkshopField(form.nextToc, R.string.rc56e_next_toc, 480) { change(form.copy(nextToc = it)) }
            }
            else -> {
                WorkshopField(form.body, R.string.rc41b_content, 480) { change(form.copy(body = it)) }
                WorkshopField(form.nextBody, R.string.rc56e_next_body, 480) { change(form.copy(nextBody = it)) }
            }
        }
        TextButton(enabled = !busy && query.isNotBlank() &&
            listOf(0, 2, 3).all { samples[it].isNotBlank() }, onClick = {
            val snapshot = form
            val inputs = samples.toList()
            val keyword = query
            task {
                val result = withContext(Dispatchers.Default) {
                    runCatching { NovelApiWizard.preview(snapshot, keyword, inputs[0], inputs[1], inputs[2], inputs[3]) }.getOrNull()
                }
                if (form == snapshot && samples == inputs && query == keyword) { verified = result; failed = result == null }
            }
        }) { Text(stringResource(R.string.rc41a_test)) }
        verified?.let { result ->
            Text(stringResource(R.string.rc56e_result, result.books, result.chapters, result.nextDirectories, result.nextContents))
            Text(result.text, style = MaterialTheme.typography.bodySmall)
            TextButton(enabled = !busy && pending.isEmpty(), onClick = {
                task {
                    val imported = withContext(Dispatchers.Default) { LegadoSourcePreflight.inspect(form.generate()) }
                    require(imported.all { it.supportedSubset && !it.enabled })
                    pending = imported
                    pendingVisibleCount = 100
                }
            }) { Text(stringResource(R.string.rc56e_review)) }
            TextButton(enabled = !busy && pendingNovelApiExport == null, onClick = {
                try {
                    pendingNovelApiExport = form.generate()
                    novelApiCreator.launch("novel-api-source.json")
                } catch (_: Exception) {
                    pendingNovelApiExport = null
                    message = getString(R.string.tsubaki_online_discovery_error)
                }
            }) { Text(stringResource(R.string.rc56a_novel_export)) }
        }
        if (failed) Text(stringResource(R.string.rc41a_failed), color = MaterialTheme.colorScheme.error)
    }

    @Composable
    private fun WorkshopContent() {
        var apiWizardOpen by remember { mutableStateOf(false) }
        TextButton(enabled = !busy, onClick = { apiWizardOpen = !apiWizardOpen }) {
            Text(stringResource(R.string.rc56e_wizard))
        }
        if (apiWizardOpen) {
            NovelApiWizardContent()
            return
        }
        var form by remember { mutableStateOf(WorkshopForm()) }
        var raw by remember { mutableStateOf(WorkshopForm().json()) }
        var formMode by remember { mutableStateOf(true) }
        var formStep by remember { mutableIntStateOf(0) }
        var conversionFailed by remember { mutableStateOf(false) }
        var searchSample by remember { mutableStateOf("") }
        var tocSample by remember { mutableStateOf("") }
        var chapterSample by remember { mutableStateOf("") }
        var validated by remember { mutableStateOf<LegadoSourcePreflight.Inspection?>(null) }
        var result by remember { mutableStateOf<SourceWorkshop.FixtureResult?>(null) }
        var failed by remember { mutableStateOf(false) }
        var confirm by remember { mutableStateOf(false) }
        var searchCandidates by remember { mutableStateOf<List<WorkshopHtmlAnalyzer.ListCandidate>>(emptyList()) }
        var tocCandidates by remember { mutableStateOf<List<WorkshopHtmlAnalyzer.ListCandidate>>(emptyList()) }
        var contentCandidates by remember { mutableStateOf<List<WorkshopHtmlAnalyzer.ContentCandidate>>(emptyList()) }
        var analyzed by remember { mutableStateOf(false) }
        var aiRequest by remember { mutableStateOf("") }
        var aiResponse by remember { mutableStateOf("") }
        var aiProposal by remember { mutableStateOf<WorkshopAiProtocol.Proposal?>(null) }
        var aiFailed by remember { mutableStateOf(false) }
        var apiBase by remember { mutableStateOf("") }
        var apiModel by remember { mutableStateOf("") }
        var apiKey by remember { mutableStateOf("") }
        var apiLocalHttp by remember { mutableStateOf(false) }
        var apiStatus by remember { mutableStateOf<Int?>(null) }
        var apiConfirm by remember { mutableStateOf<String?>(null) }
        var liveQuery by remember { mutableStateOf("") }
        var liveToc by remember { mutableStateOf("") }
        var liveChapter by remember { mutableStateOf("") }
        var livePath by remember { mutableStateOf<WorkshopLiveSamples.Path?>(null) }
        var livePending by remember { mutableStateOf<WorkshopLiveSamples.Path?>(null) }
        var liveProposal by remember { mutableStateOf<WorkshopAiProtocol.Proposal?>(null) }
        var liveStatus by remember { mutableStateOf<Int?>(null) }
        fun clearLive() {
            livePath = null; livePending = null; liveProposal = null; liveStatus = null
        }
        fun clearApiResult() {
            apiStatus = null; aiResponse = ""; aiProposal = null; aiFailed = false
        }
        fun clearAi() {
            aiRequest = ""; aiResponse = ""; aiProposal = null; aiFailed = false
        }
        fun clearCandidates() {
            searchCandidates = emptyList(); tocCandidates = emptyList(); contentCandidates = emptyList()
            analyzed = false; clearAi(); liveProposal = null
        }
        fun invalidate() {
            validated = null; result = null; failed = false; conversionFailed = false; clearAi(); liveProposal = null
        }
        fun change(next: WorkshopForm) {
            if (next.url != form.url || next.searchUrl != form.searchUrl) { clearCandidates(); clearLive() }
            form = next
            raw = next.json()
            invalidate()
        }
        Text(stringResource(R.string.rc41a_notice), style = MaterialTheme.typography.bodySmall)
        Row {
            TextButton(enabled = !busy && !formMode, onClick = {
                task {
                    val parsed = withContext(Dispatchers.Default) {
                        runCatching { WorkshopForm.fromJson(raw) }.getOrNull()
                    }
                    if (parsed == null) conversionFailed = true
                    else {
                        if (form.url != parsed.url) clearCandidates()
                        form = parsed; formMode = true; conversionFailed = false
                    }
                }
            }) { Text(stringResource(R.string.rc41b_form)) }
            TextButton(enabled = !busy && formMode, onClick = { formMode = false }) {
                Text(stringResource(R.string.rc41b_json))
            }
        }
        if (conversionFailed) Text(stringResource(R.string.rc41b_conversion_failed),
            color = MaterialTheme.colorScheme.error)
        if (formMode) {
            Text(stringResource(R.string.rc41b_step, formStep + 1, 4), style = MaterialTheme.typography.labelMedium)
            Text(stringResource(when (formStep) {
                0 -> R.string.rc41b_basic
                1 -> R.string.rc41b_search
                2 -> R.string.rc41b_toc
                else -> R.string.rc41b_body
            }), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.rc41b_selector_hint), style = MaterialTheme.typography.bodySmall)
            when (formStep) {
                0 -> {
                    WorkshopField(form.name, R.string.rc41b_name, 100) { change(form.copy(name = it)) }
                    WorkshopField(form.url, R.string.rc41b_url, 4096) { change(form.copy(url = it)) }
                    WorkshopField(form.searchUrl, R.string.rc41b_search_url, 4096) { change(form.copy(searchUrl = it)) }
                    Text(stringResource(R.string.rc41b_search_hint), style = MaterialTheme.typography.bodySmall)
                }
                1 -> {
                    WorkshopField(form.bookList, R.string.rc41b_book_list, 480) { change(form.copy(bookList = it)) }
                    WorkshopField(form.bookName, R.string.rc41b_book_name, 480) { change(form.copy(bookName = it)) }
                    WorkshopField(form.bookUrl, R.string.rc41b_book_url, 480) { change(form.copy(bookUrl = it)) }
                    WorkshopField(form.author, R.string.rc41b_author, 480) { change(form.copy(author = it)) }
                    WorkshopField(form.intro, R.string.rc56h_intro, 480) { change(form.copy(intro = it)) }
                    WorkshopField(form.kind, R.string.rc56h_kind, 480) { change(form.copy(kind = it)) }
                    WorkshopField(form.lastChapter, R.string.rc56h_latest, 480) { change(form.copy(lastChapter = it)) }
                    WorkshopField(form.cover, R.string.rc56h_cover, 480) { change(form.copy(cover = it)) }
                    Text(stringResource(R.string.rc56h_attribute, form.coverAttribute),
                        style = MaterialTheme.typography.bodySmall)
                    Row {
                        listOf("src", "data-src", "data-original").forEach { attr ->
                            TextButton(enabled = !busy && attr != form.coverAttribute,
                                onClick = { change(form.copy(coverAttribute = attr)) }) { Text(attr) }
                        }
                    }
                }
                2 -> {
                    WorkshopField(form.chapterList, R.string.rc41b_chapter_list, 480) { change(form.copy(chapterList = it)) }
                    WorkshopField(form.chapterName, R.string.rc41b_chapter_name, 480) { change(form.copy(chapterName = it)) }
                    WorkshopField(form.chapterUrl, R.string.rc41b_chapter_url, 480) { change(form.copy(chapterUrl = it)) }
                }
                else -> WorkshopField(form.content, R.string.rc41b_content, 480) { change(form.copy(content = it)) }
            }
            Row {
                TextButton(enabled = !busy && formStep > 0, onClick = { formStep-- }) {
                    Text(stringResource(R.string.rc41b_previous))
                }
                TextButton(enabled = !busy && formStep < 3, onClick = { formStep++ }) {
                    Text(stringResource(R.string.rc38d_next))
                }
            }
        } else {
            OutlinedTextField(value = raw, onValueChange = {
                raw = it.take(SourceWorkshop.MAX_RULE_CHARS); invalidate(); clearCandidates(); clearLive()
            }, label = { Text(stringResource(R.string.rc41a_rules)) }, enabled = !busy,
                minLines = 6, maxLines = 12, modifier = Modifier.fillMaxWidth())
        }
        TextButton(enabled = !busy, onClick = {
            change(WorkshopForm()); formStep = 0
        }) { Text(stringResource(R.string.rc41a_reset)) }
        Button(enabled = !busy, onClick = {
            task {
                val checked = withContext(Dispatchers.Default) { runCatching { SourceWorkshop.validate(raw) }.getOrNull() }
                validated = checked; failed = checked == null; result = null
            }
        }) { Text(stringResource(R.string.rc41a_validate)) }
        validated?.let {
            Text(stringResource(R.string.rc41a_valid, it.name), style = MaterialTheme.typography.bodySmall)
            if (!SourceWorkshop.canSave(it)) Text(stringResource(R.string.rc41a_replace_host))
        }
        if (failed) Text(stringResource(R.string.rc41a_failed), color = MaterialTheme.colorScheme.error)
        if (formMode) {
            Text(stringResource(R.string.rc41d3_title), style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.rc41d3_notice), style = MaterialTheme.typography.bodySmall)
            WorkshopField(liveQuery, R.string.rc41d3_query, 200) { liveQuery = it; clearLive(); clearCandidates(); result = null }
            WorkshopField(liveToc, R.string.rc41d3_toc, 2048) { liveToc = it; clearLive(); clearCandidates(); result = null }
            WorkshopField(liveChapter, R.string.rc41d3_chapter, 2048) { liveChapter = it; clearLive(); clearCandidates(); result = null }
            Button(enabled = !busy && liveQuery.isNotBlank() && liveToc.isNotBlank() && liveChapter.isNotBlank(),
                onClick = {
                    val planned = runCatching { WorkshopLiveSamples.plan(form, liveQuery, liveToc, liveChapter) }.getOrNull()
                    if (planned == null) liveStatus = R.string.rc41d3_invalid
                    else livePending = planned
                }) { Text(stringResource(R.string.rc41d3_fetch)) }
            livePending?.let { planned ->
                AlertDialog(onDismissRequest = { livePending = null },
                    title = { Text(stringResource(R.string.rc41d3_title)) },
                    text = { Text(stringResource(R.string.rc41d3_confirm, planned.search, planned.toc, planned.chapter)) },
                    confirmButton = {
                        TextButton(onClick = {
                            livePending = null
                            task {
                                clearLive(); clearCandidates(); result = null
                                try {
                                    val samples = WorkshopLiveSamples.fetch(planned)
                                    val analysis = withContext(Dispatchers.Default) {
                                        Triple(WorkshopHtmlAnalyzer.lists(samples.searchHtml, planned.search),
                                            WorkshopHtmlAnalyzer.lists(samples.tocHtml, planned.toc),
                                            WorkshopHtmlAnalyzer.content(samples.chapterHtml))
                                    }
                                    val proposal = withContext(Dispatchers.Default) {
                                        if (analysis.first.isNotEmpty() && analysis.second.isNotEmpty() && analysis.third.isNotEmpty())
                                            WorkshopLiveSamples.suggest(form, samples, WorkshopAiProtocol.Candidates(
                                                analysis.first, analysis.second, analysis.third))
                                        else null
                                    }
                                    searchSample = samples.searchHtml; tocSample = samples.tocHtml; chapterSample = samples.chapterHtml
                                    livePath = planned
                                    searchCandidates = analysis.first; tocCandidates = analysis.second
                                    contentCandidates = analysis.third; analyzed = true
                                    liveProposal = proposal
                                    liveStatus = if (proposal == null) R.string.rc41d3_no_match else R.string.rc41d3_ready
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    liveStatus = R.string.rc41d3_error
                                }
                            }
                        }) { Text(stringResource(android.R.string.ok)) }
                    },
                    dismissButton = { TextButton(onClick = { livePending = null }) {
                        Text(stringResource(android.R.string.cancel))
                    } }
                )
            }
            liveStatus?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
            liveProposal?.let { proposal ->
                Text(stringResource(R.string.rc41a_test_result, proposal.result.books, proposal.result.chapters, proposal.result.title))
                Text(proposal.result.preview, style = MaterialTheme.typography.bodySmall)
                TextButton(enabled = !busy, onClick = {
                    change(proposal.form)
                    result = proposal.result
                }) { Text(stringResource(R.string.rc41d1_apply)) }
            }
        }
        Text(stringResource(R.string.rc41a_samples), style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(value = searchSample, onValueChange = {
            searchSample = it.take(SourceWorkshop.MAX_SAMPLE_CHARS); result = null; clearCandidates(); clearLive()
        }, label = { Text(stringResource(R.string.rc41a_search_sample)) }, enabled = !busy,
            maxLines = 4, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = tocSample, onValueChange = {
            tocSample = it.take(SourceWorkshop.MAX_SAMPLE_CHARS); result = null; clearCandidates(); clearLive()
        }, label = { Text(stringResource(R.string.rc41a_toc_sample)) }, enabled = !busy,
            maxLines = 4, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = chapterSample, onValueChange = {
            chapterSample = it.take(SourceWorkshop.MAX_SAMPLE_CHARS); result = null; clearCandidates(); clearLive()
        }, label = { Text(stringResource(R.string.rc41a_chapter_sample)) }, enabled = !busy,
            maxLines = 4, modifier = Modifier.fillMaxWidth())
        if (formMode) {
            Text(stringResource(R.string.rc41b_search), style = MaterialTheme.typography.labelMedium)
            StaticDomPickerContent(searchSample, WorkshopDomPicker.Target.ROW) { selector, _ ->
                change(form.copy(bookList = selector))
            }
            RelativeFieldPickerContent(searchSample, form.bookList, livePath?.search ?: form.url, manga = false, allowAuthor = true) { kind, choice ->
                when (kind) {
                    WorkshopRelativeFields.Kind.TITLE -> change(form.copy(bookName = choice.selector))
                    WorkshopRelativeFields.Kind.LINK -> change(form.copy(bookUrl = choice.selector))
                    WorkshopRelativeFields.Kind.AUTHOR -> change(form.copy(author = choice.selector))
                }
            }
            Text(stringResource(R.string.rc41b_toc), style = MaterialTheme.typography.labelMedium)
            StaticDomPickerContent(tocSample, WorkshopDomPicker.Target.ROW) { selector, _ ->
                change(form.copy(chapterList = selector))
            }
            RelativeFieldPickerContent(tocSample, form.chapterList, livePath?.toc ?: form.url, manga = false) { kind, choice ->
                when (kind) {
                    WorkshopRelativeFields.Kind.TITLE -> change(form.copy(chapterName = choice.selector))
                    WorkshopRelativeFields.Kind.LINK -> change(form.copy(chapterUrl = choice.selector))
                    WorkshopRelativeFields.Kind.AUTHOR -> Unit
                }
            }
            Text(stringResource(R.string.rc41b_body), style = MaterialTheme.typography.labelMedium)
            StaticDomPickerContent(chapterSample, WorkshopDomPicker.Target.BODY) { selector, _ ->
                change(form.copy(content = selector))
            }
            Text(stringResource(R.string.rc41c_notice), style = MaterialTheme.typography.bodySmall)
            Button(enabled = !busy && (searchSample.isNotBlank() || tocSample.isNotBlank() || chapterSample.isNotBlank()),
                onClick = {
                    task {
                        clearCandidates()
                        val origin = form.url
                        val candidates = withContext(Dispatchers.Default) {
                            Triple(
                                if (searchSample.isBlank()) emptyList() else runCatching {
                                    WorkshopHtmlAnalyzer.lists(searchSample, livePath?.search ?: origin)
                                }.getOrDefault(emptyList()),
                                if (tocSample.isBlank()) emptyList() else runCatching {
                                    WorkshopHtmlAnalyzer.lists(tocSample, livePath?.toc ?: origin)
                                }.getOrDefault(emptyList()),
                                if (chapterSample.isBlank()) emptyList() else runCatching {
                                    WorkshopHtmlAnalyzer.content(chapterSample)
                                }.getOrDefault(emptyList())
                            )
                        }
                        searchCandidates = candidates.first
                        tocCandidates = candidates.second
                        contentCandidates = candidates.third
                        analyzed = true
                    }
                }) { Text(stringResource(R.string.rc41c_analyze)) }
            if (analyzed) {
                Text(stringResource(R.string.rc41c_counts, searchCandidates.size, tocCandidates.size, contentCandidates.size))
                if (searchCandidates.isEmpty() && tocCandidates.isEmpty() && contentCandidates.isEmpty())
                    Text(stringResource(R.string.rc41c_none), color = MaterialTheme.colorScheme.error)
                searchCandidates.forEach { candidate ->
                    Text(stringResource(R.string.rc41c_list, candidate.rows, candidate.link, candidate.count),
                        style = MaterialTheme.typography.bodySmall)
                    Text(candidate.examples.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = {
                        change(form.copy(bookList = candidate.rows, bookName = candidate.title, bookUrl = candidate.link))
                    }) { Text(stringResource(R.string.rc41c_apply_search)) }
                }
                tocCandidates.forEach { candidate ->
                    Text(stringResource(R.string.rc41c_list, candidate.rows, candidate.link, candidate.count),
                        style = MaterialTheme.typography.bodySmall)
                    Text(candidate.examples.joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = {
                        change(form.copy(chapterList = candidate.rows, chapterName = candidate.title, chapterUrl = candidate.link))
                    }) { Text(stringResource(R.string.rc41c_apply_toc)) }
                }
                contentCandidates.forEach { candidate ->
                    Text(stringResource(R.string.rc41c_prose, candidate.selector, candidate.characters, candidate.paragraphs),
                        style = MaterialTheme.typography.bodySmall)
                    Text(candidate.preview, style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = {
                        change(form.copy(content = candidate.selector))
                    }) { Text(stringResource(R.string.rc41c_apply_body)) }
                }
            }
        }
        if (formMode && searchCandidates.isNotEmpty() && tocCandidates.isNotEmpty() && contentCandidates.isNotEmpty()) {
            val candidates = remember(searchCandidates, tocCandidates, contentCandidates) {
                WorkshopAiProtocol.Candidates(searchCandidates.toList(), tocCandidates.toList(), contentCandidates.toList())
            }
            Text(stringResource(R.string.rc41d1_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.rc41d1_notice), style = MaterialTheme.typography.bodySmall)
            TextButton(enabled = !busy, onClick = {
                clearAi()
                aiRequest = WorkshopAiProtocol.SYSTEM_PROMPT + "\n\n" + WorkshopAiProtocol.request(candidates)
            }) { Text(stringResource(R.string.rc41d1_prepare)) }
            if (aiRequest.isNotEmpty()) {
                OutlinedTextField(value = aiRequest, onValueChange = {}, readOnly = true,
                    label = { Text(stringResource(R.string.rc41d1_request)) }, maxLines = 8,
                    modifier = Modifier.fillMaxWidth())
                TextButton(enabled = !busy, onClick = {
                    val clipboard = requireContext().getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Source candidate request", aiRequest))
                }) { Text(stringResource(R.string.rc41d1_copy)) }
                Text(stringResource(R.string.rc41d2_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.rc41d2_notice), style = MaterialTheme.typography.bodySmall)
                WorkshopField(apiBase, R.string.rc41d2_base, 2048) { apiBase = it; apiKey = ""; clearApiResult() }
                WorkshopField(apiModel, R.string.rc41d2_model, 200) { apiModel = it; clearApiResult() }
                OutlinedTextField(value = apiKey, onValueChange = {
                    apiKey = it.take(2048); clearApiResult()
                }, label = { Text(stringResource(R.string.rc41d2_key)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), enabled = !busy,
                    modifier = Modifier.fillMaxWidth())
                Row {
                    Checkbox(checked = apiLocalHttp, enabled = !busy, onCheckedChange = {
                        apiLocalHttp = it; apiKey = ""; clearApiResult()
                    })
                    Text(stringResource(R.string.rc41d2_local), modifier = Modifier.padding(top = 12.dp))
                }
                apiStatus?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
                Row {
                    TextButton(enabled = !busy && apiBase.isNotBlank() && apiModel.isNotBlank(),
                        onClick = { apiConfirm = "test" }) {
                        Text(stringResource(R.string.rc41d2_test))
                    }
                    TextButton(enabled = !busy && apiBase.isNotBlank() && apiModel.isNotBlank(),
                        onClick = { apiConfirm = "generate" }) {
                        Text(stringResource(R.string.rc41d2_generate))
                    }
                }
                apiConfirm?.let { action ->
                    AlertDialog(onDismissRequest = { apiConfirm = null },
                        title = { Text(stringResource(R.string.rc41d2_title)) },
                        text = { Text(stringResource(if (action == "test") R.string.rc41d2_confirm_test
                            else R.string.rc41d2_confirm_generate, apiBase)) },
                        confirmButton = {
                            TextButton(onClick = {
                                apiConfirm = null
                                task {
                                    clearApiResult()
                                    try {
                                        val config = WorkshopAiTransport.Config.create(apiBase, apiModel, apiKey, apiLocalHttp)
                                        if (action == "test") {
                                            val listed = WorkshopAiTransport.test(config)
                                            apiStatus = if (listed) R.string.rc41d2_test_ok else R.string.rc41d2_model_missing
                                        } else {
                                            val response = WorkshopAiTransport.generate(config, candidates)
                                            aiResponse = response
                                            val verified = withContext(Dispatchers.Default) {
                                                runCatching { WorkshopAiProtocol.verify(response, candidates, form,
                                                    searchSample, tocSample, chapterSample, livePath) }.getOrNull()
                                            }
                                            aiProposal = verified
                                            aiFailed = verified == null
                                            apiStatus = if (verified != null) R.string.rc41d2_generated else R.string.rc41d1_rejected
                                        }
                                    } catch (e: CancellationException) {
                                        throw e
                                    } catch (_: Exception) {
                                        apiStatus = R.string.rc41d2_error
                                    }
                                }
                            }) { Text(stringResource(android.R.string.ok)) }
                        },
                        dismissButton = { TextButton(onClick = { apiConfirm = null }) {
                            Text(stringResource(android.R.string.cancel))
                        } }
                    )
                }
                OutlinedTextField(value = aiResponse, onValueChange = {
                    aiResponse = it.take(WorkshopAiProtocol.MAX_RESPONSE)
                    aiProposal = null; aiFailed = false
                }, enabled = !busy, label = { Text(stringResource(R.string.rc41d1_response)) },
                    maxLines = 4, modifier = Modifier.fillMaxWidth())
                Button(enabled = !busy && aiResponse.isNotBlank(), onClick = {
                    task {
                        val verified = withContext(Dispatchers.Default) {
                            runCatching { WorkshopAiProtocol.verify(aiResponse, candidates, form,
                                searchSample, tocSample, chapterSample) }.getOrNull()
                        }
                        aiProposal = verified; aiFailed = verified == null
                    }
                }) { Text(stringResource(R.string.rc41d1_verify)) }
                if (aiFailed) Text(stringResource(R.string.rc41d1_rejected), color = MaterialTheme.colorScheme.error)
                aiProposal?.let { proposal ->
                    Text(stringResource(R.string.rc41a_test_result, proposal.result.books,
                        proposal.result.chapters, proposal.result.title))
                    Text(proposal.result.preview, style = MaterialTheme.typography.bodySmall)
                    TextButton(enabled = !busy, onClick = {
                        change(proposal.form)
                        result = proposal.result
                    }) { Text(stringResource(R.string.rc41d1_apply)) }
                }
            }
        }
        Button(enabled = !busy && validated != null && searchSample.isNotBlank() && tocSample.isNotBlank() && chapterSample.isNotBlank(),
            onClick = {
                task {
                    val tested = withContext(Dispatchers.Default) {
                        runCatching { SourceWorkshop.test(raw, searchSample, tocSample, chapterSample) }.getOrNull()
                    }
                    result = tested; failed = tested == null
                }
            }) { Text(stringResource(R.string.rc41a_test)) }
        result?.let {
            Text(stringResource(R.string.rc41a_test_result, it.books, it.chapters, it.title))
            it.author?.let { value -> Text(stringResource(R.string.rc56h_value, stringResource(R.string.rc41b_author), value)) }
            it.intro?.let { value -> Text(stringResource(R.string.rc56h_value, stringResource(R.string.rc56h_intro), value)) }
            it.kind?.let { value -> Text(stringResource(R.string.rc56h_value, stringResource(R.string.rc56h_kind), value)) }
            it.lastChapter?.let { value -> Text(stringResource(R.string.rc56h_value, stringResource(R.string.rc56h_latest), value)) }
            Text(stringResource(if (it.hasCover) R.string.rc56h_cover_found else R.string.rc56h_cover_missing),
                style = MaterialTheme.typography.bodySmall)
            Text(it.preview, style = MaterialTheme.typography.bodySmall)
        }
        TextButton(enabled = !busy && pendingNovelSourceExport == null &&
            validated?.let(SourceWorkshop::canSave) == true, onClick = {
            pendingNovelSourceExport = raw
            try {
                novelSourceCreator.launch("novel-source.json")
            } catch (_: Exception) {
                pendingNovelSourceExport = null
                message = getString(R.string.tsubaki_online_discovery_error)
            }
        }) { Text(stringResource(R.string.rc56a_novel_export)) }
        Button(enabled = !busy && validated?.let(SourceWorkshop::canSave) == true, onClick = { confirm = true }) {
            Text(stringResource(R.string.rc41a_save))
        }
        if (confirm) {
            AlertDialog(onDismissRequest = { confirm = false },
                title = { Text(stringResource(R.string.rc41a_save)) },
                text = { Text(stringResource(R.string.rc41a_confirm)) },
                confirmButton = {
                    TextButton(onClick = {
                        confirm = false
                        task {
                            withContext(Dispatchers.IO) { store.createFromWorkshop(raw) }
                            sources = withContext(Dispatchers.IO) { store.list() }
                            Toast.makeText(requireContext(), R.string.rc41a_saved, Toast.LENGTH_SHORT).show()
                            showWorkshop = false
                        }
                    }) { Text(stringResource(android.R.string.ok)) }
                },
                dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(android.R.string.cancel)) } }
            )
        }
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun BatchSearchContent() {
        TextButton(enabled = !busy, onClick = { batchOpen = false; batchResult = null }) {
            Text(stringResource(R.string.tsubaki_legado_back))
        }
        Text(stringResource(R.string.tsubaki_online_batch_notice),
            style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = batchQuery, onValueChange = { batchQuery = it.take(256) },
            enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.tsubaki_legado_query)) })
        OutlinedTextField(value = batchSourceQuery, onValueChange = {
            batchSourceQuery = it.take(128); batchSourceCount = 50
        }, enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.tsubaki_online_source_filter)) })
        val eligible = remember(sources, batchSourceQuery) {
            LegadoSourceDiscovery.select(sources, batchSourceQuery, LegadoSourceDiscovery.Status.READY)
        }
        val visible = eligible.take(batchSourceCount)
        Text(stringResource(R.string.tsubaki_online_batch_selected, batchSelection.size,
            LegadoBatchSearch.MAX_SOURCES))
        Text(stringResource(R.string.tsubaki_online_source_count, eligible.size,
            sources.count(LegadoSourceDiscovery::ready)))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = !busy && visible.any { it.url !in batchSelection } &&
                batchSelection.size < LegadoBatchSearch.MAX_SOURCES, onClick = {
                batchSelection = LegadoSourceDiscovery.addVisible(batchSelection, visible)
            }) { Text(stringResource(R.string.tsubaki_online_source_select_visible)) }
            TextButton(enabled = !busy && batchSelection.isNotEmpty(), onClick = {
                batchSelection = emptySet()
            }) { Text(stringResource(R.string.tsubaki_online_source_clear_selection)) }
        }
        if (eligible.isEmpty()) Text(stringResource(R.string.tsubaki_online_source_no_matches))
        visible.forEach { source ->
            val checked = source.url in batchSelection
            Row(modifier = Modifier.fillMaxWidth()) {
                Checkbox(checked = checked, enabled = !busy &&
                    (checked || batchSelection.size < LegadoBatchSearch.MAX_SOURCES),
                    onCheckedChange = { on ->
                        batchSelection = if (on) batchSelection + source.url else batchSelection - source.url
                    })
                Column(Modifier.padding(top = 10.dp)) {
                    Text(source.name)
                    Text(source.url, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        if (eligible.size > batchSourceCount) {
            TextButton(enabled = !busy, onClick = {
                batchSourceCount = (batchSourceCount + 50).coerceAtMost(eligible.size)
            }) { Text(stringResource(R.string.tsubaki_legado_show_more, eligible.size - batchSourceCount)) }
        }
        Button(enabled = !busy && batchQuery.isNotBlank() && batchSelection.isNotEmpty(),
            onClick = {
                val selectedUrls = batchSelection.toSet()
                val term = batchQuery.trim()
                task {
                    val expected = LegadoSourceDiscovery.fingerprints(sources, selectedUrls)
                    batchRunning = true
                    try {
                        val cookies = cookieDirectory
                        val current = withContext(Dispatchers.IO) {
                            store.list().filter { it.enabled && it.supportedSubset && it.url in selectedUrls }
                        }
                        check(LegadoSourceDiscovery.fingerprints(current, selectedUrls) == expected) {
                            "Source selection changed"
                        }
                        batchResult = LegadoBatchSearch.search(current, term) { source, query ->
                            withContext(Dispatchers.IO) {
                                LegadoHttpReader(source, cookies, allowRuleAjax = false)
                                    .search(query, maxResults = LegadoBatchSearch.MAX_BOOKS_PER_SOURCE)
                            }
                        }
                        batchVisibleCount = 50
                    } finally {
                        batchRunning = false
                    }
                }
            }) { Text(stringResource(R.string.tsubaki_online_batch_run)) }
        if (batchRunning) {
            TextButton(onClick = { taskJob?.cancel() }) {
                Text(stringResource(android.R.string.cancel))
            }
        }
        val combinedNative = if (UnifiedSearchSession.matchesQuery(nativeSnapshotQuery, batchQuery)) nativeSearchSnapshot else emptyList()
        val combinedReport = batchResult?.takeIf {
            UnifiedSearchSession.matchesReport(it, batchQuery, batchSelection)
        }
        if (combinedNative.isNotEmpty() && !busy) {
            TextButton(onClick = { unifiedResults = !unifiedResults; unifiedVisible = 50 }) {
                Text(stringResource(if (unifiedResults) R.string.rc38a_show_legado else R.string.rc38a_show_combined))
            }
            if (unifiedResults) {
                val combined = remember(combinedNative, combinedReport, batchQuery) {
                    UnifiedSearchSession.rank(batchQuery, UnifiedSearchAggregation.combine(combinedNative, combinedReport))
                }
                Text(stringResource(R.string.rc38a_combined_count, combined.size, combinedNative.size,
                    combinedReport?.probes?.sumOf { it.books.size } ?: 0),
                    style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.rc38a_snapshot_notice), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { unifiedGrouped = !unifiedGrouped; unifiedVisible = 50 }) {
                    Text(stringResource(if (unifiedGrouped) R.string.rc38b_show_flat else R.string.rc38b_show_groups))
                }
                val groups = remember(combined, unifiedGrouped) {
                    if (unifiedGrouped) UnifiedCandidateGroups.groupEntries(combined)
                    else combined.map { UnifiedCandidateGroups.Group(listOf(it), UnifiedCandidateGroups.Confidence.SINGLE, 1) }
                }
                Text(stringResource(R.string.rc38b_group_count, groups.size), style = MaterialTheme.typography.bodySmall)
                groups.take(unifiedVisible).forEach { group ->
                    val first = group.entries.first()
                    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text(first.hit.title, style = MaterialTheme.typography.titleMedium)
                            first.hit.author?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                            if (group.confidence != UnifiedCandidateGroups.Confidence.SINGLE) {
                                Text(stringResource(R.string.rc38b_sources, group.sourceCount, group.entries.size))
                                Text(stringResource(if (group.confidence == UnifiedCandidateGroups.Confidence.LANGUAGE_UNVERIFIED)
                                    R.string.rc38b_language_unverified else R.string.rc38b_metadata_match),
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            group.entries.forEachIndexed { index, entry ->
                                val payload = entry.payload
                                val sourceLabel = when (payload) {
                                    is SearchPayload.Native -> payload.manga.source.getTitle(requireContext())
                                    is SearchPayload.Legado -> payload.source.name
                                }
                                val engineLabel = when (entry.hit.identity.source.engine) {
                                    SearchEngine.MIHON -> "APK"
                                    SearchEngine.LNREADER -> "LNReader"
                                    SearchEngine.LEGADO -> "Legado"
                                    SearchEngine.OTHER -> stringResource(R.string.rc38a_other_engine)
                                }
                                val language = UnifiedCandidateGroups.language(entry.hit)
                                    ?: stringResource(R.string.rc38b_unknown_language)
                                TextButton(onClick = {
                                    when (payload) {
                                        is SearchPayload.Native -> AppRouter(this@LegadoSourcesDialog).openDetails(payload.manga)
                                        is SearchPayload.Legado -> openBatchEntry(payload.source, payload.book)
                                    }
                                }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth()) {
                                        Text("$engineLabel · $sourceLabel · $language")
                                        Text(stringResource(R.string.tsubaki_online_results_entry_number, index + 1),
                                            style = MaterialTheme.typography.labelSmall)
                                        (payload as? SearchPayload.Legado)?.book?.lastChapter?.take(120)?.let {
                                            Text(it, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (groups.size > unifiedVisible) {
                    TextButton(onClick = { unifiedVisible += 50 }) {
                        Text(stringResource(R.string.tsubaki_legado_show_more, groups.size - unifiedVisible))
                    }
                }
                combinedReport?.probes?.forEach { probe ->
                    Text(probe.source.name + " · " + stringResource(probe.failure?.labelRes() ?: batchStatusLabel(probe.status)),
                        style = MaterialTheme.typography.bodySmall)
                }
                return
            }
        }
        val report = batchResult ?: return
        if (batchQuery.trim() != report.query || batchSelection != report.probes.map { it.source.url }.toSet()) {
            Text(stringResource(R.string.tsubaki_online_discovery_previous),
                style = MaterialTheme.typography.labelMedium)
        }
        Text(stringResource(R.string.tsubaki_online_batch_report, report.query, report.probes.size),
            style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = !busy, onClick = {
                batchGrouped = !batchGrouped
                batchVisibleCount = 50
            }) { Text(stringResource(if (batchGrouped) R.string.tsubaki_online_results_by_book
                else R.string.tsubaki_online_results_by_source)) }
            if (batchGrouped) {
                var sortMenu by remember { mutableStateOf(false) }
                val sorts = listOf(
                    LegadoSearchAggregation.Sort.RELEVANCE to R.string.tsubaki_online_results_relevance,
                    LegadoSearchAggregation.Sort.TITLE to R.string.tsubaki_online_results_title,
                    LegadoSearchAggregation.Sort.SOURCES to R.string.tsubaki_online_results_sources,
                )
                Box {
                    TextButton(enabled = !busy, onClick = { sortMenu = true }) {
                        Text(stringResource(sorts.first { it.first == batchSort }.second))
                    }
                    DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                        sorts.forEach { (sort, label) ->
                            DropdownMenuItem(text = { Text(stringResource(label)) }, onClick = {
                                sortMenu = false; batchSort = sort; batchVisibleCount = 50
                            })
                        }
                    }
                }
            }
        }
        val total: Int
        if (batchGrouped) {
            val grouped = remember(report, batchSort) { LegadoSearchAggregation.group(report, batchSort) }
            total = grouped.size
            Text(stringResource(R.string.tsubaki_online_results_group_notice),
                style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.tsubaki_online_results_group_count, total,
                grouped.sumOf { it.entries.size }))
            grouped.take(batchVisibleCount).forEach { group ->
                Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(group.title, style = MaterialTheme.typography.titleMedium)
                        group.author?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        Text(stringResource(R.string.tsubaki_online_results_source_count, group.sourceCount))
                        group.entries.forEach { entry ->
                            TextButton(enabled = !busy, onClick = { openBatchEntry(entry.source, entry.book) },
                                modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(entry.source.name)
                                    // Distinguish editions and same-source alternative URLs without showing secrets.
                                    entry.book.lastChapter?.take(120)?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall)
                                    }
                                    Text(stringResource(R.string.tsubaki_online_results_entry_number,
                                        group.entries.indexOf(entry) + 1), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
            Text(stringResource(R.string.tsubaki_online_results_probe_status),
                style = MaterialTheme.typography.titleSmall)
            report.probes.forEach { probe ->
                Text(probe.source.name + " · " + stringResource(probe.failure?.labelRes() ?: batchStatusLabel(probe.status)),
                    style = MaterialTheme.typography.bodySmall)
            }
        } else {
            var remaining = batchVisibleCount
            for (probe in report.probes) {
                Text(probe.source.name, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(probe.failure?.labelRes() ?: batchStatusLabel(probe.status)), style = MaterialTheme.typography.bodySmall)
                probe.books.take(remaining.coerceAtLeast(0)).forEach { result ->
                    Surface(onClick = { openBatchEntry(probe.source, result) }, enabled = !busy,
                        modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.padding(12.dp)) {
                            Text(result.title, style = MaterialTheme.typography.titleMedium)
                            result.author?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
                remaining = (remaining - probe.books.size).coerceAtLeast(0)
            }
            total = report.probes.sumOf { it.books.size }
        }
        if (total > batchVisibleCount) {
            TextButton(enabled = !busy, onClick = {
                batchVisibleCount = (batchVisibleCount + 50).coerceAtMost(total)
            }) { Text(stringResource(R.string.tsubaki_legado_show_more, total - batchVisibleCount)) }
        }
    }

    private fun batchStatusLabel(status: LegadoBatchSearch.Status): Int = when (status) {
        LegadoBatchSearch.Status.RESULTS -> R.string.tsubaki_online_batch_results
        LegadoBatchSearch.Status.EMPTY -> R.string.tsubaki_online_batch_empty
        LegadoBatchSearch.Status.FAILED -> R.string.tsubaki_online_batch_failed
        LegadoBatchSearch.Status.TIMEOUT -> R.string.tsubaki_online_batch_timeout
    }

    private fun openBatchEntry(source: LegadoSourcePreflight.Inspection, result: LegadoCssReader.Book) = task {
        val current = withContext(Dispatchers.IO) {
            store.list().singleOrNull {
                it.url == source.url && it.enabled && it.supportedSubset &&
                    OnlineNovelShelfStore.fingerprint(it) == OnlineNovelShelfStore.fingerprint(source)
            } ?: error("Source changed")
        }
        val directory = httpReader(current).directory(result)
        active = current
        onlineSeed = result
        chapters = directory.chapters
        book = directory.book
    }

    private fun chapterText(html: String): String {
        return LegadoTextExtractor.extract(org.jsoup.Jsoup.parseBodyFragment(html).body()).trim().also {
            require(it.isNotBlank() && it.length <= 2_000_000) { "Empty or oversized chapter" }
        }
    }

    private suspend fun saveIllustrated(
        source: LegadoSourcePreflight.Inspection,
        title: String,
        chapters: List<LegadoCssReader.Chapter>,
    ) {
        try {
            val reader = httpReader(source)
            val downloaded = ArrayList<IllustratedNovelEpubWriter.Chapter>()
            var chars = 0L
            for (chapter in chapters) {
                val html = reader.content(chapter, preserveIllustrations = true)
                chars += html.length
                require(chars <= 2_000_000L) { "Offline HTML exceeds size limit" }
                downloaded.add(IllustratedNovelEpubWriter.Chapter(chapter.title, html))
            }
            val assets = reader.downloadIllustrations(downloaded)
            val local = importer.importGeneratedIllustratedNovel(title, downloaded, assets)
            startActivity(AppRouter.detailsIntent(requireContext(), local.manga))
            dismiss()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = getString(R.string.tsubaki_online_discovery_error)
        }
    }

    private suspend fun saveOffline(title: String, chapters: List<TxtNovelConverter.Chapter>) {
        val local = importer.importGeneratedNovel(title, chapters)
        startActivity(AppRouter.detailsIntent(requireContext(), local.manga))
        dismiss()
    }

    companion object {
        private const val MAX_BYTES = 4 * 1024 * 1024
        private const val MAX_TOTAL_IMPORT_BYTES = 8 * 1024 * 1024
        private const val MAX_IMPORT_FILES = 16
        private const val MAX_IMPORT_SOURCES = 2000
        private const val SOURCE_PACK_ASSET = "legado/novel-source-pack.json"
        private const val ARG_INITIAL_BATCH_QUERY = "initial_batch_query"
        private const val ARG_MANGA_MODE = "manga_mode"
        private const val ARG_MANGA_QUERY = "manga_query"
        private const val MAX_SELECTED_COMIC_SOURCES = 4

        internal fun newMangaInstance(query: String? = null) = LegadoSourcesDialog().apply {
            arguments = Bundle().apply {
                putString(ARG_MANGA_MODE, if (query == null) "shelf" else "search")
                putString(ARG_MANGA_QUERY, query.orEmpty().trim().take(256))
            }
        }

        internal fun newInstance(query: String?, native: List<Manga> = emptyList()) = LegadoSourcesDialog().apply {
            nativeSnapshotQuery = query.orEmpty().trim().take(256)
            nativeSearchSnapshot = native.take(500).toList()
            arguments = Bundle().apply { putString(ARG_INITIAL_BATCH_QUERY, query.orEmpty().trim().take(256)) }
        }
    }
}
