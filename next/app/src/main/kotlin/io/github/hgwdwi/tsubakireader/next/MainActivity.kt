package io.github.hgwdwi.tsubakireader.next

import android.os.Build
import android.os.Bundle
import android.util.Log
import io.github.hgwdwi.tsubakireader.next.backup.ReaderBackupManager
import io.github.hgwdwi.tsubakireader.next.data.LibraryWork
import io.github.hgwdwi.tsubakireader.next.data.MangaReaderResumeEntity
import io.github.hgwdwi.tsubakireader.next.data.LibraryFilter
import io.github.hgwdwi.tsubakireader.next.data.LibrarySort
import io.github.hgwdwi.tsubakireader.next.data.LibraryControls
import io.github.hgwdwi.tsubakireader.next.data.LibraryWorkCard
import io.github.hgwdwi.tsubakireader.next.data.LibraryCoverCard
import io.github.hgwdwi.tsubakireader.next.data.LibraryLayoutMode
import io.github.hgwdwi.tsubakireader.next.data.filterLibrary
import io.github.hgwdwi.tsubakireader.next.data.mihonGridColumnCount
import io.github.hgwdwi.tsubakireader.next.data.chapterFingerprint
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderScreen
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderProgressWriter
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderSession
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderSessionRestorer
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderRestoreResult
import io.github.hgwdwi.tsubakireader.next.reader.MangaOfflineChapterStore
import io.github.hgwdwi.tsubakireader.next.reader.MangaOfflineChapterInfo
import io.github.hgwdwi.tsubakireader.next.reader.MangaOfflineStorageSnapshot
import io.github.hgwdwi.tsubakireader.next.reader.OfflineOnlyMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.reader.MangaReadingMode
import io.github.hgwdwi.tsubakireader.next.reader.normalizeReaderPages
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.ui.Alignment
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.IconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material.icons.filled.Update
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.Icons
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.data.SourceRecordEntity
import io.github.hgwdwi.tsubakireader.next.runtime.MihonExtensionRuntime
import io.github.hgwdwi.tsubakireader.next.runtime.MihonLoadResult
import io.github.hgwdwi.tsubakireader.next.runtime.MihonExtensionInfo
import io.github.hgwdwi.tsubakireader.next.source.MangaCatalogManagement
import io.github.hgwdwi.tsubakireader.next.source.RemoteNovelSourceCatalog
import io.github.hgwdwi.tsubakireader.next.source.RemoteNovelSourceImporter
import io.github.hgwdwi.tsubakireader.next.source.RemoteNovelSourcePreset
import io.github.hgwdwi.tsubakireader.next.source.MangaAcceptance
import io.github.hgwdwi.tsubakireader.next.source.MangaAcceptanceReport
import io.github.hgwdwi.tsubakireader.next.source.LegadoNovelSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.LegadoSourcePackExporter
import io.github.hgwdwi.tsubakireader.next.source.LegadoSourcePackImporter
import io.github.hgwdwi.tsubakireader.next.source.MangaCssSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.MangaImageDecoder
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.MihonMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.GoDaNativeMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.GoDaNativeSourcePreset
import io.github.hgwdwi.tsubakireader.next.source.DumanwuNativeMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.DumanwuNativeSourcePreset
import io.github.hgwdwi.tsubakireader.next.source.DumanwuNativeSourceReconciler
import io.github.hgwdwi.tsubakireader.next.source.ShenshiNativeMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.ShenshiNativeSourcePreset
import io.github.hgwdwi.tsubakireader.next.source.CopyApiNativeMangaSourceEngine
import io.github.hgwdwi.tsubakireader.next.source.NativeCopyApiMangaSourcePresets
import io.github.hgwdwi.tsubakireader.next.source.BuiltInNovelSourceCatalog
import io.github.hgwdwi.tsubakireader.next.source.PreparedMihonExtensionApk
import io.github.hgwdwi.tsubakireader.next.source.MangaSourcePackExporter
import io.github.hgwdwi.tsubakireader.next.source.MangaSourcePackImporter
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail
import io.github.hgwdwi.tsubakireader.next.source.MangaPageRef
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchHit
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchRequest
import io.github.hgwdwi.tsubakireader.next.source.MangaBrowseRequest
import io.github.hgwdwi.tsubakireader.next.source.MangaDiscoveryMode
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceFilterDescriptor
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceFilterKind
import io.github.hgwdwi.tsubakireader.next.source.MangaSourceFilterValue
import io.github.hgwdwi.tsubakireader.next.source.MihonExtensionCatalogClient
import io.github.hgwdwi.tsubakireader.next.source.MihonExtensionCatalogSnapshot
import io.github.hgwdwi.tsubakireader.next.source.MihonExtensionCatalogEntry
import io.github.hgwdwi.tsubakireader.next.source.MihonExtensionApkPreparer
import io.github.hgwdwi.tsubakireader.next.source.AndroidPackageManagerMihonApkInspector
import io.github.hgwdwi.tsubakireader.next.source.NovelChapter
import io.github.hgwdwi.tsubakireader.next.source.NovelDetail
import io.github.hgwdwi.tsubakireader.next.source.NovelSearchHit
import io.github.hgwdwi.tsubakireader.next.source.NovelSearchRequest
import io.github.hgwdwi.tsubakireader.next.source.NovelContent
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_MANGA_SEARCH_PAGES = 200

class MainActivity : ComponentActivity() {
    private val importStatus = mutableStateOf("尚未导入来源")
    private val importError = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val readerState = ViewModelProvider(this)[MangaReaderRetainedState::class.java]
        val database = ReaderDatabase.get(applicationContext)
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                database.sourceDao().insertIfAbsent(BuiltInNovelSourceCatalog.records())
            }.onFailure { error ->
                Log.w("TsubakiReaderNext", "内置轻小说书源初始化失败", error)
            }
        }
        val offlineChapterStore = MangaOfflineChapterStore(applicationContext)
        val novelEngine = LegadoNovelSourceEngine()
        val mangaEngine = MangaCssSourceEngine()
        val extensionCatalogClient = MihonExtensionCatalogClient()
        val extensionApkPreparer = MihonExtensionApkPreparer(
            cacheDir = cacheDir,
            inspector = AndroidPackageManagerMihonApkInspector(packageManager)
        )
        val mihonExtensionRuntime = MihonExtensionRuntime(applicationContext)
        val mihonMangaEngine = MihonMangaSourceEngine()
        val goDaNativeEngine = GoDaNativeMangaSourceEngine()
        val dumanwuNativeEngine = DumanwuNativeMangaSourceEngine()
        val shenshiNativeEngine = ShenshiNativeMangaSourceEngine()
        val copyApiMangaEngine = CopyApiNativeMangaSourceEngine()
        val presetPreferences = getSharedPreferences("reader-source-presets", MODE_PRIVATE)
        if (!presetPreferences.getBoolean(GoDaNativeSourcePreset.PREFERENCE_KEY, false)) {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    database.sourceDao().insertIfAbsent(listOf(GoDaNativeSourcePreset.record()))
                }.onSuccess {
                    presetPreferences.edit()
                        .putBoolean(GoDaNativeSourcePreset.PREFERENCE_KEY, true)
                        .apply()
                }
            }
        }
        // Reconcile the built-in source on every launch so the retired TLS alias cannot remain.
        // The pure plan is unit-tested; existing source IDs are preserved to keep reading history.
        lifecycleScope.launch(Dispatchers.IO) {
            runCatching {
                val dao = database.sourceDao()
                val plan = DumanwuNativeSourceReconciler.plan(
                    dao.getAll(), DumanwuNativeSourcePreset.record()
                )
                plan.insert?.let { dao.insertIfAbsent(listOf(it)) }
                plan.update?.let { dao.updateRecords(listOf(it)) }
                presetPreferences.edit()
                    .putBoolean(DumanwuNativeSourcePreset.PREFERENCE_KEY, true)
                    .apply()
            }.onFailure { error ->
                Log.w("TsubakiReaderNext", "内置读漫屋原生来源初始化失败", error)
            }
        }
        if (!presetPreferences.getBoolean(ShenshiNativeSourcePreset.PREFERENCE_KEY, false)) {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    database.sourceDao().insertIfAbsent(listOf(ShenshiNativeSourcePreset.record()))
                }.onSuccess {
                    presetPreferences.edit()
                        .putBoolean(ShenshiNativeSourcePreset.PREFERENCE_KEY, true)
                        .apply()
                }.onFailure { error ->
                    Log.w("TsubakiReaderNext", "内置绅士漫画原生来源初始化失败", error)
                }
            }
        }
        if (!presetPreferences.getBoolean(NativeCopyApiMangaSourcePresets.PREFERENCE_KEY, false)) {
            lifecycleScope.launch(Dispatchers.IO) {
                runCatching {
                    database.sourceDao().insertIfAbsent(NativeCopyApiMangaSourcePresets.records())
                }.onSuccess {
                    presetPreferences.edit()
                        .putBoolean(NativeCopyApiMangaSourcePresets.PREFERENCE_KEY, true)
                        .apply()
                }.onFailure { error ->
                    Log.w("TsubakiReaderNext", "内置原生漫画书源初始化失败", error)
                }
            }
        }
        val remoteNovelSourceImporter = RemoteNovelSourceImporter()

        setContent {
            val picker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        importStatus.value = "正在预检并导入……"
                        importError.value = false
                        runCatching {
                            withContext(Dispatchers.IO) {
                                contentResolver.openInputStream(uri)?.use { stream ->
                                    LegadoSourcePackImporter.import(stream, database.sourceDao())
                                } ?: error("无法打开所选文件")
                            }
                        }.onSuccess { report ->
                            importStatus.value =
                                "新导入 " + report.imported + " 条；已有 " +
                                report.alreadyPresentCount + " 条保留原状态；备份中原始启用 " +
                                report.originalEnabledCount + " 条；基础 CSS/GET 规则候选 " +
                                report.basicRulesCandidateCount + " 条；JSON/POST 扩展候选 " +
                                report.extendedJsonPostCandidateCount + " 条；需要 JavaScript/XPath 等高级适配 " +
                                report.advancedRulesRequiredCount + " 条；核心规则缺失 " +
                                report.missingCoreRulesCount + " 条；无效地址 " +
                                report.invalidBaseUrlCount + " 条；非文本源 " +
                                report.nonTextSourceCount + " 条。新导入来源默认停用，已有来源不覆盖；候选不代表已联网验证。"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "导入失败"
                        }
                    }
                }
            }

            val exporter = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        runCatching {
                            val bytes = withContext(Dispatchers.IO) {
                                LegadoSourcePackExporter.encode(
                                    database.sourceDao().getAll().filter { it.classification == "NOVEL_LEGADO" }
                                )
                            }
                            contentResolver.openOutputStream(uri)?.use { output ->
                                output.write(bytes)
                            } ?: error("无法创建书源备份文件")
                            bytes.size
                        }.onSuccess { byteCount ->
                            importError.value = false
                            importStatus.value = "已导出书源备份（" + byteCount + " 字节）"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "导出失败"
                        }
                    }
                }
            }

            val mangaPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        importStatus.value = "正在预检并导入原生漫画来源……"
                        importError.value = false
                        runCatching {
                            withContext(Dispatchers.IO) {
                                contentResolver.openInputStream(uri)?.use { stream ->
                                    MangaSourcePackImporter.import(stream, database.sourceDao())
                                } ?: error("无法打开所选漫画来源文件")
                            }
                        }.onSuccess { report ->
                            importStatus.value =
                                "漫画来源新导入 " + report.imported + " 条；重复 " +
                                report.alreadyPresentCount + " 条；无效地址 " +
                                report.invalidBaseUrlCount + " 条。全部默认停用，需通过真实图片验证后再启用。"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "漫画来源导入失败"
                        }
                    }
                }
            }

            val mangaExporter = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        runCatching {
                            val bytes = withContext(Dispatchers.IO) {
                                MangaSourcePackExporter.encode(database.sourceDao().getAll())
                            }
                            contentResolver.openOutputStream(uri)?.use { output ->
                                output.write(bytes)
                            } ?: error("无法创建漫画来源备份文件")
                            bytes.size
                        }.onSuccess { byteCount ->
                            importError.value = false
                            importStatus.value = "已导出漫画来源备份（" + byteCount + " 字节）"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "漫画来源导出失败"
                        }
                    }
                }
            }

            val fullBackupExporter = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/json")
            ) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        importStatus.value = "正在生成完整备份……"
                        importError.value = false
                        runCatching {
                            val bytes = withContext(Dispatchers.IO) {
                                ReaderBackupManager.exportFromDatabase(
                                    database, MangaReaderStore(applicationContext).mode()
                                )
                            }
                            withContext(Dispatchers.IO) {
                                contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                                    ?: error("无法写入完整备份文件")
                            }
                            bytes.size
                        }.onSuccess { size ->
                            importStatus.value = "完整备份已导出（" + size + " 字节）；不包含 Mihon APK 与图片缓存"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "完整备份导出失败"
                        }
                    }
                }
            }

            val fullBackupPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        importStatus.value = "正在校验完整备份……"
                        importError.value = false
                        runCatching {
                            withContext(Dispatchers.IO) {
                                contentResolver.openInputStream(uri)?.use {
                                    ReaderBackupManager.restoreToDatabase(database, it)
                                } ?: error("无法打开完整备份文件")
                            }
                        }.onSuccess { result ->
                            MangaReaderStore(applicationContext).saveMode(result.mangaReadingMode)
                            importStatus.value = "恢复完成：新增来源 " + result.report.sourcesAdded +
                                " 条、书架作品 " + result.report.worksAdded +
                                " 条，更新作品进度 " + result.report.workProgressMerged +
                                " 条、章节进度 " + result.report.chapterProgressMerged +
                                " 条；已收藏和分类保留，新导入来源停用并需重新验收"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "完整备份恢复失败"
                        }
                    }
                }
            }

            TsubakiNextApp(
                database = database,
                readerState = readerState,
                offlineChapterStore = offlineChapterStore,
                novelEngine = novelEngine,
                mangaEngine = mangaEngine,
                goDaNativeEngine = goDaNativeEngine,
                dumanwuNativeEngine = dumanwuNativeEngine,
                shenshiNativeEngine = shenshiNativeEngine,
                copyApiMangaEngine = copyApiMangaEngine,
                extensionCatalogClient = extensionCatalogClient,
                extensionApkPreparer = extensionApkPreparer,
                mihonExtensionRuntime = mihonExtensionRuntime,
                mihonMangaEngine = mihonMangaEngine,
                importStatus = importStatus.value,
                importError = importError.value,
                onImportNovelSources = {
                    picker.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onExportNovelSources = {
                    exporter.launch("tsubaki-next-legado-sources.json")
                },
                onImportMangaSources = {
                    mangaPicker.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onExportMangaSources = {
                    mangaExporter.launch("tsubaki-next-manga-sources.json")
                },
                onImportRemoteNovelSource = { preset ->
                    lifecycleScope.launch {
                        importStatus.value = "正在从 " + preset.sourceRepository + " 获取 " + preset.name + "……"
                        importError.value = false
                        runCatching {
                            withContext(Dispatchers.IO) {
                                remoteNovelSourceImporter.importPreset(preset, database.sourceDao())
                            }
                        }.onSuccess { report ->
                            importStatus.value = report.name + "：新导入 " + report.inserted +
                                " 条，重复 " + report.alreadyPresent + " 条；兼容级别 " +
                                report.compatibility + "；状态 " + report.verificationState +
                                "。来源默认停用，尚未联网验收。"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "社区书源获取失败"
                        }
                    }
                },
                onExportFullBackup = { fullBackupExporter.launch("tsubaki-reader-full-backup-v1.json") },
                onImportFullBackup = { fullBackupPicker.launch(arrayOf("application/json", "text/plain", "*/*")) }
            )
        }
    }
}

private enum class AppTab(val title: String) {
    Library("书架"),
    Updates("更新"),
    History("阅读历史"),
    Browse("发现"),
    More("更多")
}

private enum class BrowseSection(val title: String) {
    NOVELS("小说"),
    MANGA("漫画"),
    EXTENSIONS("扩展"),
    SOURCES("书源")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TsubakiNextApp(
    database: ReaderDatabase,
    readerState: MangaReaderRetainedState,
    offlineChapterStore: MangaOfflineChapterStore,
    novelEngine: LegadoNovelSourceEngine,
    mangaEngine: MangaCssSourceEngine,
    goDaNativeEngine: GoDaNativeMangaSourceEngine,
    dumanwuNativeEngine: DumanwuNativeMangaSourceEngine,
    shenshiNativeEngine: ShenshiNativeMangaSourceEngine,
    copyApiMangaEngine: CopyApiNativeMangaSourceEngine,
    extensionCatalogClient: MihonExtensionCatalogClient,
    extensionApkPreparer: MihonExtensionApkPreparer,
    mihonExtensionRuntime: MihonExtensionRuntime,
    mihonMangaEngine: MihonMangaSourceEngine,
    importStatus: String,
    importError: Boolean,
    onImportNovelSources: () -> Unit,
    onExportNovelSources: () -> Unit,
    onImportMangaSources: () -> Unit,
    onExportMangaSources: () -> Unit,
    onImportRemoteNovelSource: (RemoteNovelSourcePreset) -> Unit,
    onExportFullBackup: () -> Unit,
    onImportFullBackup: () -> Unit
) {
    val appContext = LocalContext.current.applicationContext
    var selectedTab by remember {
        mutableStateOf(if (readerState.mangaReaderSession.value != null) AppTab.Browse else AppTab.Library)
    }
    var browseSection by remember {
        mutableStateOf(if (readerState.mangaReaderSession.value != null) BrowseSection.MANGA else BrowseSection.NOVELS)
    }
    val sources by database.sourceDao().observeAll().collectAsState(initial = emptyList())
    val library by database.libraryDao().observeAll().collectAsState(initial = emptyList())
    var libraryQuery by remember { mutableStateOf("") }
    var librarySearchExpanded by remember { mutableStateOf(false) }
    var libraryFiltersExpanded by remember { mutableStateOf(false) }
    var libraryRefreshConfirmOpen by remember { mutableStateOf(false) }
    var libraryLayout by remember { mutableStateOf(LibraryLayoutMode.GRID) }
    var libraryFilter by remember { mutableStateOf(LibraryFilter.ALL) }
    var librarySort by remember { mutableStateOf(LibrarySort.RECENT) }
    var libraryCategory by remember { mutableStateOf<String?>(null) }
    var libraryBusy by remember { mutableStateOf(false) }
    var libraryMessage by remember { mutableStateOf("") }
    var novelWork by remember { mutableStateOf<LibraryWork?>(null) }
    var mangaWork by readerState.mangaWork
    val mangaChapterProgress by remember(mangaWork?.id) {
        database.libraryDao().observeChapterProgress(mangaWork?.id.orEmpty())
    }.collectAsState(initial = emptyList())
    var mangaResumePage by readerState.mangaResumePage
    val novelSources = remember(sources) { sources.filter { it.classification == "NOVEL_LEGADO" } }
    val availableNovelSources = remember(novelSources) {
        novelSources.filter { it.enabled && it.verificationState == "CONTENT_PASSED" }
    }
    var loadedMihonSourceIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    val mangaSources = remember(sources, loadedMihonSourceIds) {
        sources.filter {
            it.classification == "MANGA_NATIVE_JSON" ||
                (it.classification == "MANGA_MIHO_APK" && it.id in loadedMihonSourceIds)
        }
    }
    val pendingSources = remember(sources) {
        sources.filter {
            it.classification != "NOVEL_LEGADO" &&
                it.classification != "MANGA_NATIVE_JSON" &&
                it.classification != "MANGA_MIHO_APK"
        }
    }

    var selectedSourceId by remember { mutableStateOf("") }
    val selectedSource = availableNovelSources.firstOrNull { it.id == selectedSourceId }
        ?: availableNovelSources.firstOrNull()
    var sourceMenuExpanded by remember { mutableStateOf(false) }
    var keyword by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf(emptyList<NovelSearchHit>()) }
    var selectedDetail by remember { mutableStateOf<NovelDetail?>(null) }
    var chapters by remember { mutableStateOf(emptyList<NovelChapter>()) }
    var currentChapter by remember { mutableStateOf<NovelChapter?>(null) }
    var readingContent by remember { mutableStateOf<NovelContent?>(null) }

    var selectedMangaSourceId by readerState.selectedMangaSourceId
    val selectedMangaSource = mangaSources.firstOrNull { it.id == selectedMangaSourceId }
        ?: mangaSources.firstOrNull()
    var mangaSourceMenuExpanded by remember { mutableStateOf(false) }
    var mangaKeyword by remember { mutableStateOf("") }
    var acceptanceTitle by remember { mutableStateOf("") }
    var acceptanceChapter by remember { mutableStateOf("") }
    var mangaBusy by remember { mutableStateOf(false) }
    // A true->false busy pulse may be coalesced into one Compose frame. Persist
    // an epoch across both edges so even a very fast failed operation invalidates
    // the old effect and requests exactly one new restoration when idle.
    var mangaRestoreEpoch by remember { mutableStateOf(0L) }
    fun setMangaOperationBusy(value: Boolean) {
        if (mangaBusy != value) {
            mangaRestoreEpoch += 1L
            mangaBusy = value
        }
    }
    fun setLibraryOperationBusy(value: Boolean) {
        if (libraryBusy != value) {
            mangaRestoreEpoch += 1L
            libraryBusy = value
        }
    }
    var mangaStatusMessage by remember { mutableStateOf("") }
    var mangaSearchResults by remember { mutableStateOf(emptyList<MangaSearchHit>()) }
    var mangaSearchQuery by remember { mutableStateOf("") }
    var mangaSearchPage by remember { mutableStateOf(0) }
    var mangaSearchHasNextPage by remember { mutableStateOf<Boolean?>(null) }
    var mangaDiscoveryMode by remember { mutableStateOf(MangaDiscoveryMode.SEARCH) }
    var mangaAcceptanceExpanded by remember { mutableStateOf(false) }
    var mangaAcceptanceSourceMenuExpanded by remember { mutableStateOf(false) }
    var mangaAcceptanceKeyword by remember { mutableStateOf("") }
    var mangaSourceFilters by remember { mutableStateOf(emptyList<MangaSourceFilterDescriptor>()) }
    var mangaFilterValues by remember { mutableStateOf(emptyMap<Int, String>()) }
    var mangaFilterDialogOpen by remember { mutableStateOf(false) }
    var selectedMangaDetail by readerState.selectedMangaDetail
    var mangaChapters by readerState.mangaChapters
    var mangaChapterReversed by remember(mangaWork?.id, selectedMangaDetail?.chapterIndexUrl) { mutableStateOf(false) }
    var mangaChapterQuery by remember(mangaWork?.id, selectedMangaDetail?.chapterIndexUrl) { mutableStateOf("") }
    var mangaChapterReadFilter by remember(mangaWork?.id, selectedMangaDetail?.chapterIndexUrl) {
        mutableStateOf(MangaChapterReadFilter.ALL)
    }
    val mangaChapterProgressByUrl = remember(mangaChapterProgress) {
        mangaChapterProgress.associateBy { it.chapterUrl }
    }
    val mangaChapterReadCounts = remember(mangaChapters, mangaChapterProgressByUrl) {
        countMangaChapterReadFilters(mangaChapters, mangaChapterProgressByUrl)
    }
    val filteredMangaChapters = remember(
        mangaChapters, mangaChapterProgressByUrl, mangaChapterQuery, mangaChapterReadFilter
    ) {
        filterMangaChapters(
            mangaChapters, mangaChapterProgressByUrl, mangaChapterQuery, mangaChapterReadFilter
        )
    }
    val displayedMangaChapters = remember(filteredMangaChapters, mangaChapterReversed) {
        if (mangaChapterReversed) filteredMangaChapters.asReversed() else filteredMangaChapters
    }
    var mangaPages by remember { mutableStateOf(emptyList<MangaPageRef>()) }
    var mangaPreviewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var mangaReaderSession by readerState.mangaReaderSession
    var mangaOfflineBusyChapter by remember { mutableStateOf<String?>(null) }
    var mangaOfflineProgress by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var offlineManagerExpanded by remember { mutableStateOf(false) }
    var offlineStorageBusy by remember { mutableStateOf(false) }
    var offlineStorageMessage by remember { mutableStateOf("") }
    var offlineStorageSnapshot by remember {
        mutableStateOf(MangaOfflineStorageSnapshot(emptyList(), 0L, offlineChapterStore.storageLimitBytes))
    }

    var extensionRepoUrl by remember { mutableStateOf(MangaCatalogManagement.DEFAULT_INDEX) }
    var extensionCustomRepoExpanded by remember { mutableStateOf(false) }
    var extensionCatalog by remember { mutableStateOf<MihonExtensionCatalogSnapshot?>(null) }
    var extensionCatalogQuery by remember { mutableStateOf<String>("") }
    var extensionCatalogBusy by remember { mutableStateOf(false) }
    var extensionCatalogStatus by remember { mutableStateOf("尚未加载 Mihon 扩展仓库") }
    var extensionApkBusyPackage by remember { mutableStateOf<String?>(null) }
    var extensionApkStatus by remember { mutableStateOf("尚未下载或验证扩展 APK") }
    var preparedMihonApks by remember { mutableStateOf<Map<String, PreparedMihonExtensionApk>>(emptyMap()) }
    var pendingMihonInstall by remember { mutableStateOf<MihonExtensionCatalogEntry?>(null) }
    var extensionInstallBusyPackage by remember { mutableStateOf<String?>(null) }
    var extensionRuntimeStatus by remember { mutableStateOf("正在检查应用私有目录中的 Mihon 扩展") }
    var extensionStartupBusy by remember { mutableStateOf(true) }
    var installedExtensions by remember { mutableStateOf<List<MihonExtensionInfo>>(emptyList()) }
    var catalogLanguage by remember { mutableStateOf(MangaCatalogManagement.Language.ALL) }
    var catalogInstallFilter by remember { mutableStateOf(MangaCatalogManagement.InstallFilter.ALL) }
    var languageMenu by remember { mutableStateOf(false) }
    var installFilterMenu by remember { mutableStateOf(false) }
    var uninstallCandidate by remember { mutableStateOf<MihonExtensionInfo?>(null) }
    var editorOpen by remember { mutableStateOf(false) }
    var editorOriginal by remember { mutableStateOf<SourceRecordEntity?>(null) }
    var editorText by remember { mutableStateOf("") }
    var editorBusy by remember { mutableStateOf(false) }
    var editorError by remember { mutableStateOf("") }
    val visibleExtensions = remember(extensionCatalog, extensionCatalogQuery, catalogLanguage, catalogInstallFilter, installedExtensions) {
        MangaCatalogManagement.filter(extensionCatalog?.entries.orEmpty(), extensionCatalogQuery,
            catalogLanguage, catalogInstallFilter, installedExtensions)
    }

    val scope = rememberCoroutineScope()
    val mangaProgressWriter = remember(readerState, database) { readerState.progressWriter(database) }

    fun refreshOfflineStorage() {
        scope.launch {
            offlineStorageBusy = true
            try {
                offlineStorageSnapshot = offlineChapterStore.snapshot()
                offlineStorageMessage = ""
            } catch (error: Exception) {
                offlineStorageMessage = error.message ?: "读取离线章节列表失败"
            } finally {
                offlineStorageBusy = false
            }
        }
    }

    suspend fun syncMihonSources(results: List<MihonLoadResult>): Int {
        val descriptors = withContext(Dispatchers.IO) {
            val loaded = mihonMangaEngine.replaceLoadedExtensions(results)
            database.reconcileMihonSources(mihonMangaEngine.sourceRecords())
            loaded
        }
        loadedMihonSourceIds = descriptors.mapTo(linkedSetOf()) { it.id }
        installedExtensions = withContext(Dispatchers.IO) { mihonExtensionRuntime.getInstalledPrivateExtensions() }
        return descriptors.size
    }

    LaunchedEffect(Unit) {
        try {
            val results = mihonExtensionRuntime.reloadPrivateExtensions()
            val count = syncMihonSources(results)
            val failures = results.count { it is MihonLoadResult.Error }
            extensionRuntimeStatus = when {
                count == 0 && failures == 0 -> "未发现已安装的 Mihon 漫画扩展；历史记录仍保留"
                else -> "已恢复 $count 个漫画来源；扩展加载失败 $failures 个"
            }
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Throwable) {
            loadedMihonSourceIds = emptySet()
            extensionRuntimeStatus = error.message ?: "恢复 Mihon 扩展失败"
        } finally {
            extensionStartupBusy = false
        }
    }

    LaunchedEffect(novelSources) {
        if (selectedSourceId.isBlank() && novelSources.isNotEmpty()) {
            selectedSourceId = (
                novelSources.firstOrNull { it.ruleCompatibility == "BASIC_CSS_GET" }
                    ?: novelSources.first()
                ).id
        }
    }

    LaunchedEffect(mangaSources) {
        if (mangaSources.none { it.id == selectedMangaSourceId }) {
            selectedMangaSourceId = mangaSources.firstOrNull()?.id.orEmpty()
            mangaSearchResults = emptyList()
            mangaSearchQuery = ""
            mangaSearchPage = 0
            mangaSearchHasNextPage = null
            mangaDiscoveryMode = MangaDiscoveryMode.SEARCH
            mangaSourceFilters = emptyList()
            mangaFilterValues = emptyMap()
            mangaFilterDialogOpen = false
            selectedMangaDetail = null
            mangaChapters = emptyList()
            mangaPages = emptyList()
            mangaPreviewBitmap = null
        }
    }

    fun descriptor(source: SourceRecordEntity) = SourceDescriptor(
        id = source.id,
        name = source.name,
        baseUrl = source.sourceUrl,
        rawConfiguration = source.rawJson,
        enabled = source.enabled
    )

    fun mangaEngineFor(source: SourceRecordEntity): MangaSourceEngine = when {
        source.classification == "MANGA_MIHO_APK" -> mihonMangaEngine
        CopyApiNativeMangaSourceEngine.supports(descriptor(source)) -> copyApiMangaEngine
        DumanwuNativeMangaSourceEngine.supports(descriptor(source)) -> dumanwuNativeEngine
        ShenshiNativeMangaSourceEngine.supports(descriptor(source)) -> shenshiNativeEngine
        GoDaNativeMangaSourceEngine.supports(descriptor(source)) -> goDaNativeEngine
        else -> mangaEngine
    }

    fun createResumeRecord(
        session: MangaReaderSession,
        page: Int,
        work: LibraryWork? = mangaWork,
    ): MangaReaderResumeEntity {
        val matchingWork = work?.takeIf {
            it.sourceId == session.source.id && it.detailUrl == session.bookKey
        }
        return MangaReaderResumeEntity(
            id = 1,
            workId = matchingWork?.id,
            sourceId = session.source.id,
            sourceName = session.source.name,
            sourceRevision = session.revision,
            bookKey = session.bookKey,
            bookTitle = session.bookTitle,
            chapterUrl = session.chapter.url,
            chapterTitle = session.chapter.title,
            chapterOrder = session.chapter.order,
            page = page.coerceIn(0, session.pages.lastIndex),
            readingMode = MangaReaderStore.savedMode(appContext).name,
            active = true,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
    }

    suspend fun beginResumeSession(
        session: MangaReaderSession,
        page: Int,
        work: LibraryWork? = mangaWork,
    ): MangaReaderProgressWriter.ReaderToken {
        val record = createResumeRecord(session, page, work)
        var enqueuedToken: MangaReaderProgressWriter.ReaderToken? = null
        return try {
            mangaProgressWriter.beginReader(record) { token ->
                enqueuedToken = token
                readerState.mangaReaderToken.value = token
            }
        } catch (error: Exception) {
            if (readerState.mangaReaderToken.value === enqueuedToken) {
                readerState.mangaReaderToken.value = null
            }
            throw error
        }
    }

    fun persistResumeProgress(
        session: MangaReaderSession,
        page: Int,
        work: LibraryWork?,
        token: MangaReaderProgressWriter.ReaderToken,
    ) = mangaProgressWriter.enqueueProgress(
        createResumeRecord(session, page, work),
        token,
        work,
        session.pages.size,
    )

    val requestedRestoreEpoch = mangaRestoreEpoch
    LaunchedEffect(
        extensionStartupBusy, sources, loadedMihonSourceIds, mangaReaderSession,
        mangaBusy, libraryBusy, requestedRestoreEpoch,
    ) {
        // Do not rely on recomposition or cancellation reaching a blocking source
        // immediately. Compare the captured epoch with the live operation state
        // before committing or applying a returned reader.
        fun stillCurrent() = requestedRestoreEpoch == mangaRestoreEpoch &&
            !extensionStartupBusy && !mangaBusy && !libraryBusy && mangaReaderSession == null
        if (!stillCurrent()) return@LaunchedEffect
        val pending = withContext(Dispatchers.IO) { database.mangaReaderResumeDao().get() }
            ?: return@LaunchedEffect
        if (!pending.active || !stillCurrent()) return@LaunchedEffect
        Log.d("MangaAcceptance", "MANGA_STARTUP_RESTORE_ATTEMPT epoch=$requestedRestoreEpoch")

        val sourceRows = withContext(Dispatchers.IO) { database.sourceDao().getAll() }
        if (!stillCurrent()) return@LaunchedEffect
        val restorer = MangaReaderSessionRestorer(
            findSource = { sourceId -> sourceRows.firstOrNull { it.id == sourceId } },
            engineFor = { source ->
                if (source.classification == "MANGA_MIHO_APK" && source.id !in loadedMihonSourceIds) {
                    error("原漫画扩展尚未加载")
                }
                mangaEngineFor(source)
            },
            loadOfflinePages = { sourceId, revision, bookKey, chapterUrl ->
                val key = offlineChapterStore.chapterKey(sourceId, revision, bookKey, chapterUrl)
                offlineChapterStore.loadPageRefs(key)
            },
        )
        val restored = withContext(Dispatchers.IO) { restorer.restore(pending) }
        if (!stillCurrent()) return@LaunchedEffect
        when (restored) {
            is MangaReaderRestoreResult.Restored -> {
                val restoredWork = pending.workId?.let { workId ->
                    withContext(Dispatchers.IO) { database.libraryDao().get(workId) }
                }
                // The durable row must still be the same one that this attempt read.
                // This additionally guards an explicit close or another resume write.
                val latest = withContext(Dispatchers.IO) { database.mangaReaderResumeDao().get() }
                if (!stillCurrent() || latest != pending) return@LaunchedEffect
                val restoreToken = try {
                    beginResumeSession(restored.session, restored.page, restoredWork)
                } catch (error: kotlinx.coroutines.CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (stillCurrent()) {
                        mangaStatusMessage = "上次阅读恢复记录保存失败；原书架进度仍保留"
                        Log.w("MangaAcceptance", "MANGA_STARTUP_RESTORE_COMMIT_FAILED", error)
                    }
                    return@LaunchedEffect
                }
                // No stale success or failure may replace a newer manual reader.
                if (!stillCurrent() || readerState.mangaReaderToken.value !== restoreToken) {
                    return@LaunchedEffect
                }
                MangaReaderStore.persistMode(
                    appContext,
                    runCatching { MangaReadingMode.valueOf(pending.readingMode) }
                        .getOrDefault(MangaReadingMode.VERTICAL),
                )
                selectedTab = AppTab.Browse
                browseSection = BrowseSection.MANGA
                selectedMangaSourceId = pending.sourceId
                mangaWork = restoredWork
                selectedMangaDetail = restored.detail ?: MangaDetail(
                    sourceId = pending.sourceId,
                    title = pending.bookTitle,
                    description = null,
                    coverUrl = null,
                    chapterIndexUrl = pending.bookKey,
                )
                mangaChapters = restored.chapters
                mangaPages = restored.session.pages
                mangaResumePage = restored.page
                mangaReaderSession = restored.session
                mangaStatusMessage = when {
                    restored.usedOfflineFallback -> "已从离线章节恢复上次阅读位置"
                    restored.warning != null -> restored.warning
                    else -> "已恢复上次漫画阅读位置"
                }
                Log.i(
                    "MangaAcceptance",
                    "MANGA_PROCESS_RESUME_RESTORE_PASS source=${pending.sourceId} " +
                        "chapter=${pending.chapterUrl} page=${restored.page} offline=${restored.usedOfflineFallback}",
                )
            }
            is MangaReaderRestoreResult.Unavailable -> {
                mangaStatusMessage =
                    "上次阅读暂时无法自动恢复：${restored.reason}。书架进度和离线文件仍保留，可重新打开作品。"
                Log.w("MangaAcceptance", "MANGA_PROCESS_RESUME_RESTORE_UNAVAILABLE reason=${restored.reason}")
            }
        }
    }

    fun runSourceTest(source: SourceRecordEntity) {
        scope.launch {
            busy = true
            statusMessage = "正在测试 " + source.name + " ……"
            val report = withContext(Dispatchers.IO) {
                novelEngine.test(descriptor(source))
            }
            withContext(Dispatchers.IO) {
                database.sourceDao().updateVerificationState(
                    source.id,
                    report.verification.name
                )
            }
            statusMessage = source.name + "：" + report.safeMessage
            busy = false
        }
    }

    fun runSearch(source: SourceRecordEntity) {
        scope.launch {
            busy = true
            statusMessage = "正在搜索……"
            searchResults = emptyList()
            selectedDetail = null
            chapters = emptyList()
            currentChapter = null
            readingContent = null
            runCatching {
                withContext(Dispatchers.IO) {
                    novelEngine.search(
                        descriptor(source),
                        NovelSearchRequest(keyword = keyword.trim())
                    )
                }
            }.onSuccess { results ->
                searchResults = results
                statusMessage = "搜索完成，找到 " + results.size + " 条结果"
            }.onFailure { error ->
                statusMessage = error.message ?: "搜索失败"
            }
            busy = false
        }
    }

    fun openBook(source: SourceRecordEntity, hit: NovelSearchHit) {
        if (busy || libraryBusy || hit.sourceId != source.id) return
        novelWork = null
        scope.launch {
            busy = true
            statusMessage = "正在读取详情和目录……"
            selectedDetail = null
            chapters = emptyList()
            currentChapter = null
            readingContent = null
            runCatching {
                withContext(Dispatchers.IO) {
                    val detail = novelEngine.loadDetail(descriptor(source), hit.detailUrl)
                    val toc = novelEngine.loadChapters(descriptor(source), detail)
                    detail to toc
                }
            }.onSuccess { result ->
                selectedDetail = result.first
                chapters = result.second
                novelWork = LibraryWork.create("NOVEL", source.id, source.name, hit.detailUrl, result.first.title, result.first.coverUrl)
                statusMessage = "目录加载完成，共 " + result.second.size + " 章"
            }.onFailure { error ->
                statusMessage = error.message ?: "详情或目录加载失败"
            }
            busy = false
        }
    }

    fun openChapter(source: SourceRecordEntity, chapter: NovelChapter) {
        if (busy || libraryBusy || novelWork?.sourceId != source.id || chapter !in chapters) return
        val work = novelWork ?: return
        scope.launch {
            busy = true
            statusMessage = "正在加载正文……"
            currentChapter = chapter
            readingContent = null
            runCatching {
                withContext(Dispatchers.IO) {
                    novelEngine.loadContent(descriptor(source), chapter)
                }
            }.onSuccess { content ->
                readingContent = content
                withContext(Dispatchers.IO) {
                    database.sourceDao().updateVerificationState(
                        source.id,
                        "CONTENT_PASSED"
                    )
                    database.libraryDao().recordRead(work, chapter.url, chapter.title, 0, 0, System.currentTimeMillis())
                    database.libraryDao().updateDirectory(work.id, chapters.size, chapterFingerprint(chapters.map { it.url }), System.currentTimeMillis())
                }
                statusMessage = "正文读取成功；该来源已通过当前完整链路，可手动启用"
            }.onFailure { error ->
                statusMessage = error.message ?: "正文加载失败"
            }
            busy = false
        }
    }

    fun loadMihonExtensionCatalog() {
        scope.launch {
            extensionCatalogBusy = true
            extensionCatalogStatus = "正在读取 Mihon 兼容扩展仓库索引……"
            runCatching {
                withContext(Dispatchers.IO) {
                    val requested = extensionRepoUrl.trim()
                    extensionCatalogClient.load(requested).also { catalog ->
                        val preset = MangaCatalogManagement.repositoryPreset(requested)
                        if (preset != null) {
                            require(catalog.signingFingerprint.equals(preset.signingFingerprint, ignoreCase = true)) {
                                preset.name + "签名指纹已变更；拒绝加载，请核实上游公告"
                            }
                        }
                    }
                }
            }.onSuccess { catalog ->
                preparedMihonApks.values.forEach { it.file.delete() }
                preparedMihonApks = emptyMap()
                extensionCatalog = catalog
                extensionCatalogStatus =
                    catalog.storeName + "：读取 " + catalog.entries.size +
                    " 个扩展条目；其中漫画扩展 " +
                    catalog.entries.count { !it.isNovel } + " 个，小说扩展 " +
                    catalog.entries.count { it.isNovel } + " 个。可下载校验后，再由用户单独确认加载漫画扩展。"
            }.onFailure { error ->
                extensionCatalogStatus = error.message ?: "扩展仓库读取失败"
            }
            extensionCatalogBusy = false
        }
    }

    fun prepareMihonExtensionApk(extension: io.github.hgwdwi.tsubakireader.next.source.MihonExtensionCatalogEntry) {
        val repositoryFingerprint = extensionCatalog?.signingFingerprint
        val installed = installedExtensions.firstOrNull { it.pkgName == extension.packageName }
        if (installed != null && extension.versionCode < installed.versionCode) {
            extensionApkStatus = "拒绝降级安装，请先明确卸载旧版本"
            return
        }
        if (installed != null && installed.signatures.none { it.equals(repositoryFingerprint, ignoreCase = true) }) {
            extensionApkStatus = "拒绝跨签名覆盖已安装扩展"
            return
        }
        scope.launch {
            extensionApkBusyPackage = extension.packageName
            extensionApkStatus = "正在下载并校验 " + extension.name + "……"
            runCatching {
                extensionApkPreparer.prepare(extension, repositoryFingerprint)
            }.onSuccess { prepared ->
                preparedMihonApks = preparedMihonApks + (prepared.packageName to prepared)
                extensionApkStatus =
                    "校验通过（尚未执行）： " + prepared.packageName +
                    " v" + prepared.versionName +
                    " · API " + prepared.extensionLib +
                    " · " + prepared.sizeBytes + " 字节" +
                    " · SHA-256 " + prepared.sha256
            }.onFailure { error ->
                extensionApkStatus = error.message ?: "APK 下载或校验失败"
            }
            extensionApkBusyPackage = null
        }
    }

    fun installMihonExtensionApk(extension: io.github.hgwdwi.tsubakireader.next.source.MihonExtensionCatalogEntry) {
        val prepared = preparedMihonApks[extension.packageName] ?: return
        if (extensionStartupBusy || extensionCatalogBusy || prepared.versionCode != extension.versionCode ||
            !prepared.signingFingerprint.equals(extensionCatalog?.signingFingerprint, ignoreCase = true)
        ) return
        scope.launch {
            extensionInstallBusyPackage = extension.packageName
            extensionRuntimeStatus = "正在安装并加载 ${extension.name}；扩展代码将在本应用进程内运行"
            runCatching {
                val results = withContext(Dispatchers.IO) {
                    mihonExtensionRuntime.installPreparedApk(prepared)
                }
                syncMihonSources(results)
            }.onSuccess { count ->
                mangaSearchResults = emptyList()
                selectedMangaDetail = null
                mangaChapters = emptyList()
                mangaPages = emptyList()
                mangaPreviewBitmap = null
                extensionRuntimeStatus =
                    "安装并加载成功：当前已加载 Mihon 漫画来源 $count 个；新来源或变更版本须重新验收"
                extensionApkStatus = "已安装到椿阅私有目录；未调用 Android 系统安装器"
                prepared.file.delete()
                preparedMihonApks = preparedMihonApks - extension.packageName
            }.onFailure { error ->
                if (error is kotlinx.coroutines.CancellationException) throw error
                val reason = error.message ?: "Mihon 扩展安装或加载失败"
                val restored = runCatching {
                    syncMihonSources(mihonExtensionRuntime.reloadPrivateExtensions())
                }
                if (restored.isFailure) loadedMihonSourceIds = emptySet()
                extensionRuntimeStatus = reason + if (restored.isSuccess) {
                    "；已重新扫描保留的来源"
                } else {
                    "；来源恢复失败，历史记录仍保留"
                }
                mangaSearchResults = emptyList()
                selectedMangaDetail = null
                mangaChapters = emptyList()
                mangaPages = emptyList()
                mangaPreviewBitmap = null
            }
            extensionInstallBusyPackage = null
        }
    }

    fun clearMangaReadingState() {
        mangaSearchResults = emptyList()
        mangaSearchQuery = ""
        mangaSearchPage = 0
        mangaSearchHasNextPage = null
        mangaDiscoveryMode = MangaDiscoveryMode.SEARCH
        mangaSourceFilters = emptyList()
        mangaFilterValues = emptyMap()
        mangaFilterDialogOpen = false
        selectedMangaDetail = null
        mangaChapters = emptyList()
        mangaPages = emptyList()
        mangaPreviewBitmap = null
    }

    fun removeExtension(extension: MihonExtensionInfo) {
        if (extensionStartupBusy || extensionInstallBusyPackage != null ||
            extensionApkBusyPackage != null || extensionCatalogBusy || mangaBusy) return
        uninstallCandidate = null
        scope.launch {
            extensionInstallBusyPackage = extension.pkgName
            try {
                val results = mihonExtensionRuntime.uninstallPrivateExtension(extension.pkgName)
                syncMihonSources(results)
                clearMangaReadingState()
                extensionRuntimeStatus = "已卸载 ${extension.appName}；历史来源记录保留，相关来源已停用"
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                extensionRuntimeStatus = "卸载或刷新失败：" + (e.message ?: "未知错误")
                if (runCatching { syncMihonSources(mihonExtensionRuntime.reloadPrivateExtensions()) }.isFailure) {
                    loadedMihonSourceIds = emptySet()
                }
                clearMangaReadingState()
            } finally {
                extensionInstallBusyPackage = null
            }
        }
    }

    fun openNativeEditor(source: SourceRecordEntity?) {
        editorOriginal = source
        editorText = source?.rawJson ?: MangaCatalogManagement.nativeTemplate
        editorError = ""
        editorOpen = true
    }

    fun runMangaAcceptance(source: SourceRecordEntity) {
        if (mangaBusy || extensionInstallBusyPackage != null || extensionStartupBusy) return
        val query = mangaAcceptanceKeyword.trim()
        val title = acceptanceTitle.trim()
        val chapter = acceptanceChapter.trim()
        if (listOf(query, title, chapter).any { it.isBlank() || it.length > 256 }) return
        setMangaOperationBusy(true)
        scope.launch {
            try {
                clearMangaReadingState()
                mangaStatusMessage = "正在验收指定作品与章节……"
                val report = withContext(Dispatchers.IO) {
                    MangaAcceptance().run(mangaEngineFor(source), descriptor(source),
                        source.sourcePackHash, query, title, chapter)
                }
                withContext(Dispatchers.IO) { database.recordMangaAcceptance(source, report) }
                mangaStatusMessage = if (report.passed) "五级验收通过，连续三页不同图片已解码；可以手动启用"
                    else "验收失败：" + report.failedStage + " / " + report.failureCode + "；来源已停用"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Throwable) { mangaStatusMessage = "未能完成或保存验收，请重新测试" }
            finally { setMangaOperationBusy(false) }
        }
    }

    fun runMangaSearch(source: SourceRecordEntity) {
        val query = mangaKeyword.trim()
        if (mangaBusy) {
            mangaStatusMessage = "已有漫画任务正在执行，请稍后重试"
            Log.w("MangaUiSearch", "REJECTED reason=busy source=${source.id}")
            return
        }
        if (query.isBlank()) {
            mangaStatusMessage = "请输入漫画名称后再搜索"
            Log.w("MangaUiSearch", "REJECTED reason=blank_query source=${source.id}")
            return
        }

        // Claim the shared manga-operation slot before launching. This makes the guard
        // authoritative even when two UI callbacks arrive before the next recomposition.
        setMangaOperationBusy(true)
        mangaDiscoveryMode = MangaDiscoveryMode.SEARCH
        mangaSearchQuery = query
        mangaSearchPage = 0
        mangaSearchHasNextPage = null
        val filters = mangaFilterValues.map { (index, value) ->
            MangaSourceFilterValue(index, value)
        }
        mangaStatusMessage = "正在搜索漫画……"
        mangaSearchResults = emptyList()
        selectedMangaDetail = null
        mangaChapters = emptyList()
        mangaPages = emptyList()
        mangaPreviewBitmap = null
        Log.i("MangaUiSearch", "REQUEST source=${source.id} queryLength=${query.length} filters=${filters.size}")

        scope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    val result = mangaEngineFor(source).searchPage(
                        descriptor(source),
                        MangaSearchRequest(keyword = query, page = 1, filters = filters)
                    )
                    require(result.page == 1 && result.hits.all { it.sourceId == source.id }) {
                        "漫画来源返回了不匹配的搜索结果"
                    }
                    result
                }
                if (selectedMangaSource?.id == source.id && mangaSearchQuery == query) {
                    mangaSearchResults = page.hits
                    mangaSearchPage = page.page
                    mangaSearchHasNextPage = page.hits.isNotEmpty() &&
                        page.page < MAX_MANGA_SEARCH_PAGES && page.hasNextPage != false
                    mangaStatusMessage = "搜索完成，第 1 页找到 " + page.hits.size + " 条漫画结果"
                    Log.i("MangaUiSearch", "PASS source=${source.id} count=${page.hits.size} hasNext=${page.hasNextPage}")
                } else {
                    mangaStatusMessage = "搜索已返回，但当前来源或关键词已改变；结果未覆盖当前页面"
                    Log.w("MangaUiSearch", "STALE_RESULT requestSource=${source.id} currentSource=${selectedMangaSource?.id} queryStillCurrent=${mangaSearchQuery == query}")
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                mangaStatusMessage = error.message ?: "漫画搜索失败"
                Log.e("MangaUiSearch", "FAILED source=${source.id} error=${error.javaClass.simpleName}: ${error.message}", error)
            } finally {
                setMangaOperationBusy(false)
            }
        }
    }

    fun runMangaBrowse(source: SourceRecordEntity, mode: MangaDiscoveryMode) {
        if (mode == MangaDiscoveryMode.SEARCH || mangaBusy) return
        setMangaOperationBusy(true)
        mangaDiscoveryMode = mode
        mangaSearchQuery = ""
        mangaSearchPage = 0
        mangaSearchHasNextPage = null
        mangaSearchResults = emptyList()
        selectedMangaDetail = null
        mangaChapters = emptyList()
        mangaPages = emptyList()
        mangaPreviewBitmap = null
        mangaStatusMessage = if (mode == MangaDiscoveryMode.POPULAR) {
            "正在加载热门漫画……"
        } else {
            "正在加载最新更新……"
        }
        scope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    val result = mangaEngineFor(source).browsePage(
                        descriptor(source),
                        MangaBrowseRequest(mode = mode, page = 1)
                    )
                    require(result.page == 1 && result.hits.all { it.sourceId == source.id }) {
                        "漫画来源返回了不匹配的浏览结果"
                    }
                    result
                }
                if (selectedMangaSource?.id == source.id && mangaDiscoveryMode == mode) {
                    mangaSearchResults = page.hits
                    mangaSearchPage = page.page
                    mangaSearchHasNextPage = page.hits.isNotEmpty() &&
                        page.page < MAX_MANGA_SEARCH_PAGES && page.hasNextPage != false
                    mangaStatusMessage = (if (mode == MangaDiscoveryMode.POPULAR) "热门漫画" else "最新更新") +
                        "加载完成，第 1 页找到 " + page.hits.size + " 条"
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                if (selectedMangaSource?.id == source.id && mangaDiscoveryMode == mode) {
                    mangaStatusMessage = error.message ?: "漫画列表加载失败"
                }
            } finally {
                setMangaOperationBusy(false)
            }
        }
    }

    fun loadMangaSourceFilters(source: SourceRecordEntity) {
        if (mangaBusy || mangaDiscoveryMode != MangaDiscoveryMode.SEARCH) return
        setMangaOperationBusy(true)
        scope.launch {
            try {
                val filters = withContext(Dispatchers.IO) {
                    mangaEngineFor(source).loadFilters(descriptor(source))
                }
                if (selectedMangaSource?.id == source.id && mangaDiscoveryMode == MangaDiscoveryMode.SEARCH) {
                    mangaSourceFilters = filters
                    mangaFilterValues = filters.associate { it.index to it.initialValue }
                    val usable = filters.any {
                        it.kind in setOf(
                            MangaSourceFilterKind.SELECT,
                            MangaSourceFilterKind.MULTI_SELECT,
                            MangaSourceFilterKind.TEXT,
                            MangaSourceFilterKind.CHECKBOX,
                            MangaSourceFilterKind.TRISTATE,
                            MangaSourceFilterKind.SORT
                        )
                    }
                    if (usable) {
                        mangaFilterDialogOpen = true
                    } else {
                        mangaStatusMessage = "当前来源没有可用的分类或标签筛选条件"
                    }
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                mangaStatusMessage = error.message ?: "读取来源筛选条件失败"
            } finally {
                setMangaOperationBusy(false)
            }
        }
    }

    fun loadMoreMangaSearch(source: SourceRecordEntity) {
        val mode = mangaDiscoveryMode
        val query = mangaSearchQuery
        val currentPage = mangaSearchPage
        val searchQueryStillCurrent = mode != MangaDiscoveryMode.SEARCH ||
            (query.isNotBlank() && mangaKeyword.trim() == query)
        if (
            mangaBusy ||
            selectedMangaSource?.id != source.id ||
            !searchQueryStillCurrent ||
            currentPage !in 1 until MAX_MANGA_SEARCH_PAGES ||
            mangaSearchHasNextPage == false
        ) return

        val nextPage = currentPage + 1
        setMangaOperationBusy(true)
        mangaStatusMessage = "正在加载第 ${nextPage} 页漫画结果……"
        scope.launch {
            try {
                val page = withContext(Dispatchers.IO) {
                    val engine = mangaEngineFor(source)
                    val result = if (mode == MangaDiscoveryMode.SEARCH) {
                        engine.searchPage(
                            descriptor(source),
                            MangaSearchRequest(
                                keyword = query,
                                page = nextPage,
                                filters = mangaFilterValues.map { (index, value) ->
                                    MangaSourceFilterValue(index, value)
                                }
                            )
                        )
                    } else {
                        engine.browsePage(
                            descriptor(source),
                            MangaBrowseRequest(mode = mode, page = nextPage)
                        )
                    }
                    require(result.page == nextPage && result.hits.all { it.sourceId == source.id }) {
                        "漫画来源返回了不匹配的分页结果"
                    }
                    result
                }
                if (
                    selectedMangaSource?.id == source.id &&
                    mangaDiscoveryMode == mode &&
                    mangaSearchQuery == query &&
                    mangaSearchPage == currentPage
                ) {
                    val knownUrls = mangaSearchResults.mapTo(HashSet()) { it.detailUrl }
                    val newHits = page.hits.filter { knownUrls.add(it.detailUrl) }
                    mangaSearchResults = mangaSearchResults + newHits
                    mangaSearchPage = page.page
                    mangaSearchHasNextPage = page.hits.isNotEmpty() &&
                        page.page < MAX_MANGA_SEARCH_PAGES && page.hasNextPage != false
                    mangaStatusMessage = "第 ${page.page} 页加载完成，本页新增 ${newHits.size} 条，累计 ${mangaSearchResults.size} 条"
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                mangaStatusMessage = error.message ?: "漫画分页加载失败"
            } finally {
                setMangaOperationBusy(false)
            }
        }
    }

    fun openManga(source: SourceRecordEntity, hit: MangaSearchHit) {
        if (mangaBusy || libraryBusy || hit.sourceId != source.id) return
        setMangaOperationBusy(true)
        mangaWork = null
        mangaStatusMessage = "正在读取漫画详情和章节……"
        selectedMangaDetail = null
        mangaChapters = emptyList()
        mangaPages = emptyList()
        mangaPreviewBitmap = null
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val engine = mangaEngineFor(source)
                    val detail = engine.loadDetail(descriptor(source), hit.detailUrl)
                    val toc = engine.loadChapters(descriptor(source), detail)
                    detail to toc
                }
                if (selectedMangaSource?.id == source.id) {
                    selectedMangaDetail = result.first
                    mangaChapters = result.second
                    mangaChapterReversed = false
                    mangaWork = LibraryWork.create(
                        family = "MANGA",
                        sourceId = source.id,
                        sourceName = source.name,
                        detailUrl = hit.detailUrl,
                        title = result.first.title,
                        coverUrl = result.first.coverUrl,
                        author = result.first.author,
                        artist = result.first.artist,
                        genres = result.first.genres,
                        description = result.first.description,
                        publicationStatus = result.first.status,
                        alternativeTitles = result.first.alternativeTitles
                    )
                    mangaStatusMessage = "章节加载完成，共 " + result.second.size + " 章"
                } else {
                    mangaStatusMessage = "作品详情已返回，但当前漫画来源已改变；结果未覆盖当前页面"
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                mangaStatusMessage = error.message ?: "漫画详情或章节加载失败"
            } finally {
                setMangaOperationBusy(false)
            }
        }
    }

    fun openMangaChapter(source: SourceRecordEntity, chapter: MangaChapter) {
        if (mangaBusy || extensionInstallBusyPackage != null || extensionStartupBusy) return
        val detail = selectedMangaDetail ?: return
        val work = mangaWork?.takeIf { it.sourceId == source.id } ?: return
        val offlineKey = offlineChapterStore.chapterKey(
            source.id, source.sourcePackHash, work.detailUrl, chapter.url
        )
        if (mangaOfflineBusyChapter == offlineKey) return
        val chapterSnapshot = mangaChapters.toList()
        val chapterIndex = chapterSnapshot.indexOfFirst { it.url == chapter.url }
        if (chapterIndex < 0 || detail.sourceId != source.id) return
        // Claim the operation synchronously so two taps in the same frame cannot start
        // overlapping chapter loads before Compose has recomposed the disabled controls.
        setMangaOperationBusy(true)
        scope.launch {
            mangaStatusMessage = "正在解析漫画图片列表……"
            mangaPages = emptyList()
            mangaPreviewBitmap = null
            try {
                val loaded = withContext(Dispatchers.IO) {
                    val engine = mangaEngineFor(source)
                    val storedPages = offlineChapterStore.loadPageRefs(offlineKey)
                    val pages = storedPages ?: engine.loadPages(descriptor(source), chapter)
                    val progress = database.libraryDao().getChapterProgress(work.id, chapter.url)
                    Triple(pages, progress, engine) to (storedPages != null)
                }
                val normalized = normalizeReaderPages(loaded.first.first)
                val session = MangaReaderSession(
                    descriptor(source), source.sourcePackHash, loaded.first.third,
                    detail.title, work.detailUrl, chapterSnapshot, chapterIndex, normalized
                )
                val resumePage = (loaded.first.second?.page
                    ?: MangaReaderStore.savedPage(appContext, session))
                    .coerceIn(0, session.pages.lastIndex)
                mangaPages = normalized
                mangaResumePage = resumePage
                // This database commit can fail independently of page loading. Keep it inside
                // the same try/finally so a failed open always releases mangaBusy and lets the
                // startup restore effect retry the still-active previous resume target.
                beginResumeSession(session, resumePage, work)
                mangaReaderSession = session
                mangaStatusMessage = if (loaded.second) {
                    "已从本地离线章节打开，共 ${normalized.size} 页"
                } else {
                    "已打开漫画阅读器，共 ${normalized.size} 页；正常阅读不会替代逐源验收"
                }
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                mangaStatusMessage = error.message ?: "漫画图片解析或阅读记录保存失败"
                Log.w("MangaAcceptance", "MANGA_MANUAL_CHAPTER_OPEN_FAILED", error)
            } finally {
                setMangaOperationBusy(false)
            }
        }
    }

    fun downloadMangaChapter(source: SourceRecordEntity, chapter: MangaChapter) {
        if (mangaBusy || mangaOfflineBusyChapter != null || chapter.locked ||
            extensionInstallBusyPackage != null || extensionStartupBusy) return
        val detail = selectedMangaDetail ?: return
        val work = mangaWork?.takeIf { it.sourceId == source.id } ?: return
        val offlineKey = offlineChapterStore.chapterKey(
            source.id, source.sourcePackHash, work.detailUrl, chapter.url
        )
        val chapterSnapshot = mangaChapters.toList()
        val chapterIndex = chapterSnapshot.indexOfFirst { it.url == chapter.url }
        if (chapterIndex < 0 || detail.sourceId != source.id) return
        mangaOfflineBusyChapter = offlineKey
        mangaOfflineProgress = mangaOfflineProgress + (offlineKey to "正在解析目录")
        scope.launch {
            try {
                val engine = mangaEngineFor(source)
                val session = withContext(Dispatchers.IO) {
                    val refs = normalizeReaderPages(engine.loadPages(descriptor(source), chapter))
                    MangaReaderSession(
                        descriptor(source), source.sourcePackHash, engine, detail.title,
                        work.detailUrl, chapterSnapshot, chapterIndex, refs
                    )
                }
                val report = offlineChapterStore.download(session) { completed, total, bytes ->
                    withContext(Dispatchers.Main) {
                        val mib = bytes / (1024L * 1024L)
                        mangaOfflineProgress = mangaOfflineProgress +
                            (offlineKey to "下载中 $completed/$total · ${mib} MiB")
                    }
                }
                val sizeMiB = report.bytes / (1024L * 1024L)
                mangaOfflineProgress = mangaOfflineProgress + (offlineKey to "离线可读")
                mangaStatusMessage = if (report.alreadyDownloaded) {
                    "该章节已存在离线副本"
                } else {
                    "离线下载完成：${report.pageCount} 页，约 ${sizeMiB} MiB"
                }
                refreshOfflineStorage()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                mangaOfflineProgress = mangaOfflineProgress + (offlineKey to "下载失败")
                mangaStatusMessage = error.message ?: "离线下载失败；未生成可用离线章节"
            } finally {
                if (mangaOfflineBusyChapter == offlineKey) mangaOfflineBusyChapter = null
            }
        }
    }

    fun openSavedOfflineChapter(saved: MangaOfflineChapterInfo) {
        if (mangaBusy || mangaOfflineBusyChapter != null) return
        if (saved.sourceId.isBlank() || saved.sourceRevision.isBlank() ||
            saved.bookKey.isBlank() || saved.chapterUrl.isBlank()) {
            mangaStatusMessage = "该离线章节缺少恢复元数据，无法独立打开"
            return
        }
        // Claim the reader operation before yielding so repeated taps cannot enqueue
        // overlapping offline chapter opens in the same Compose frame.
        setMangaOperationBusy(true)
        scope.launch {
            mangaStatusMessage = "正在从本地离线文件打开章节……"
            try {
                val session = withContext(Dispatchers.IO) {
                    val refs = offlineChapterStore.loadPageRefs(saved.chapterKey)
                        ?: error("离线章节文件不完整或已损坏")
                    val source = SourceDescriptor(
                        saved.sourceId, saved.sourceName, "offline://local", "{}", false
                    )
                    val chapter = MangaChapter(saved.chapterTitle, saved.chapterUrl, 0)
                    MangaReaderSession(
                        source, saved.sourceRevision, OfflineOnlyMangaSourceEngine,
                        saved.bookTitle, saved.bookKey, listOf(chapter), 0, refs
                    )
                }
                val resumePage = MangaReaderStore.savedPage(appContext, session)
                val work = library.firstOrNull {
                    it.sourceId == saved.sourceId && it.detailUrl == saved.bookKey
                }
                mangaPages = session.pages
                mangaResumePage = resumePage
                mangaPreviewBitmap = null
                beginResumeSession(session, resumePage, work)
                mangaReaderSession = session
                mangaStatusMessage = "已从离线管理打开：${saved.bookTitle} · ${saved.chapterTitle}"
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                mangaStatusMessage = error.message ?: "无法打开离线章节"
            } finally {
                setMangaOperationBusy(false)
            }
        }
    }

    fun deleteOfflineMangaChapter(source: SourceRecordEntity, chapter: MangaChapter) {
        val work = mangaWork?.takeIf { it.sourceId == source.id } ?: return
        val key = offlineChapterStore.chapterKey(source.id, source.sourcePackHash, work.detailUrl, chapter.url)
        scope.launch {
            val deleted = withContext(Dispatchers.IO) { offlineChapterStore.delete(key) }
            mangaOfflineProgress = mangaOfflineProgress + (key to "已删除离线副本")
            mangaStatusMessage = if (deleted) "已删除该章节的持久化离线文件" else "离线副本不存在或已删除"
            refreshOfflineStorage()
        }
    }

    fun verifyFirstMangaImage(source: SourceRecordEntity) {
        if (mangaBusy) return
        val page = mangaPages.firstOrNull() ?: return
        setMangaOperationBusy(true)
        mangaStatusMessage = "正在下载并解码首张漫画图片……"
        scope.launch {
            try {
                val bitmap = withContext(Dispatchers.IO) {
                    val bytes = mangaEngineFor(source).fetchImage(descriptor(source), page)
                    MangaImageDecoder.decode(bytes)
                }
                mangaPreviewBitmap = bitmap.asImageBitmap()
                mangaStatusMessage = "首张图片预览通过；仍需完成五级连续三页验收才能启用来源"
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Exception) {
                mangaStatusMessage = error.message ?: "首张图片验证失败"
            } finally {
                setMangaOperationBusy(false)
            }
        }
    }

    fun saveFavorite(work: LibraryWork, value: Boolean) {
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    database.libraryDao().remember(work)
                    database.libraryDao().favorite(work.id, value)
                }
                libraryMessage = if (value) "已收藏" else "已取消收藏"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { libraryMessage = "收藏保存失败" }
        }
    }

    fun workSource(work: LibraryWork): SourceRecordEntity? =
        (if (work.family == "MANGA") mangaSources else novelSources).firstOrNull { it.id == work.sourceId }

    fun loadLibraryWork(work: LibraryWork, resume: Boolean, checkOnly: Boolean = false) {
        if (libraryBusy || busy || mangaBusy || extensionInstallBusyPackage != null || extensionStartupBusy) return
        val source = workSource(work)
        if (source == null) { libraryMessage = "原来源不可用，保留书架记录"; return }
        setLibraryOperationBusy(true)
        scope.launch {
            try {
                val dao = database.libraryDao()
                if (work.family == "NOVEL") {
                    val (detail, toc) = withContext(Dispatchers.IO) {
                        val d = novelEngine.loadDetail(descriptor(source), work.detailUrl)
                        d to novelEngine.loadChapters(descriptor(source), d)
                    }
                    require(detail.sourceId == source.id)
                    withContext(Dispatchers.IO) { dao.updateDirectory(work.id, toc.size, chapterFingerprint(toc.map { it.url }), System.currentTimeMillis()) }
                    if (!checkOnly) {
                        selectedSourceId = source.id
                        selectedDetail = detail
                        novelWork = work
                        chapters = toc
                        searchResults = emptyList()
                        currentChapter = null
                        readingContent = null
                        browseSection = BrowseSection.NOVELS
                        selectedTab = AppTab.Browse
                        if (resume) {
                            val chapter = toc.singleOrNull { it.url == work.lastChapterUrl }
                            if (chapter == null) statusMessage = "原章节未找到，请手动选择目录"
                            else {
                                val content = withContext(Dispatchers.IO) { novelEngine.loadContent(descriptor(source), chapter) }
                                currentChapter = chapter
                                readingContent = content
                                withContext(Dispatchers.IO) { dao.recordRead(work, chapter.url, chapter.title, 0, 0, System.currentTimeMillis()) }
                                statusMessage = "已恢复上次章节"
                            }
                        }
                    }
                } else {
                    val engine = mangaEngineFor(source)
                    val (detail, toc) = withContext(Dispatchers.IO) {
                        val d = engine.loadDetail(descriptor(source), work.detailUrl)
                        d to engine.loadChapters(descriptor(source), d)
                    }
                    require(detail.sourceId == source.id)
                    val refreshedWork = work.copy(
                        title = detail.title,
                        coverUrl = detail.coverUrl,
                        author = detail.author?.trim()?.takeIf(String::isNotBlank)?.take(500),
                        artist = detail.artist?.trim()?.takeIf(String::isNotBlank)?.take(500),
                        genresText = detail.genres.asSequence().map(String::trim)
                            .filter(String::isNotBlank).distinct().take(50)
                            .joinToString("、") { it.take(160) },
                        description = detail.description?.trim()?.takeIf(String::isNotBlank)?.take(8_000),
                        publicationStatus = detail.status?.trim()?.takeIf(String::isNotBlank)?.take(120),
                        alternativeTitlesText = detail.alternativeTitles.asSequence().map(String::trim)
                            .filter(String::isNotBlank).distinct().take(50)
                            .joinToString("、") { it.take(160) }
                    )
                    withContext(Dispatchers.IO) {
                        dao.remember(refreshedWork)
                        dao.updateDirectory(work.id, toc.size, chapterFingerprint(toc.map { it.url }), System.currentTimeMillis())
                    }
                    if (!checkOnly) {
                        clearMangaReadingState()
                        selectedMangaSourceId = source.id
                        selectedMangaDetail = detail
                        mangaWork = refreshedWork
                        mangaChapters = toc
                        mangaChapterReversed = false
                        browseSection = BrowseSection.MANGA
                        selectedTab = AppTab.Browse
                        if (resume) {
                            val index = toc.indexOfFirst { it.url == work.lastChapterUrl }
                            if (index < 0 || toc.count { it.url == work.lastChapterUrl } != 1) mangaStatusMessage = "原章节未找到，请手动选择目录"
                            else {
                                val pages = withContext(Dispatchers.IO) { normalizeReaderPages(engine.loadPages(descriptor(source), toc[index])) }
                                val session = MangaReaderSession(
                                    descriptor(source), source.sourcePackHash, engine,
                                    detail.title, work.detailUrl, toc, index, pages
                                )
                                val resumePage = work.page.coerceIn(0, session.pages.lastIndex)
                                mangaResumePage = resumePage
                                beginResumeSession(session, resumePage, refreshedWork)
                                mangaReaderSession = session
                            }
                        }
                    }
                }
                libraryMessage = if (checkOnly) "目录检查完成；仅标记变化，不自动判断新增章节数量" else "作品已打开"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { libraryMessage = "作品或目录读取失败，原记录保留"; statusMessage = libraryMessage; mangaStatusMessage = libraryMessage }
            finally { setLibraryOperationBusy(false) }
        }
    }

    fun refreshLibraryDirectories() {
        if (libraryBusy || busy || mangaBusy || extensionInstallBusyPackage != null || extensionStartupBusy) {
            libraryMessage = "当前有任务运行，请稍后再检查书架"
            return
        }
        val snapshot = library.toList()
        if (snapshot.isEmpty()) {
            libraryMessage = "书架暂无作品"
            return
        }
        setLibraryOperationBusy(true)
        scope.launch {
            var checked = 0
            var failed = 0
            var unavailable = 0
            try {
                val dao = database.libraryDao()
                snapshot.forEachIndexed { index, work ->
                    val source = workSource(work)
                    if (source == null || !source.enabled) {
                        unavailable++
                        return@forEachIndexed
                    }
                    libraryMessage = "正在检查 ${index + 1}/${snapshot.size}：${work.title}"
                    try {
                        val directory = withContext(Dispatchers.IO) {
                            if (work.family == "NOVEL") {
                                val detail = novelEngine.loadDetail(descriptor(source), work.detailUrl)
                                require(detail.sourceId == source.id)
                                val toc = novelEngine.loadChapters(descriptor(source), detail)
                                toc.size to chapterFingerprint(toc.map { it.url })
                            } else {
                                val engine = mangaEngineFor(source)
                                val detail = engine.loadDetail(descriptor(source), work.detailUrl)
                                require(detail.sourceId == source.id)
                                val toc = engine.loadChapters(descriptor(source), detail)
                                toc.size to chapterFingerprint(toc.map { it.url })
                            }
                        }
                        withContext(Dispatchers.IO) {
                            dao.updateDirectory(
                                work.id,
                                directory.first,
                                directory.second,
                                System.currentTimeMillis()
                            )
                        }
                        checked++
                    } catch (error: kotlinx.coroutines.CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        failed++
                    }
                }
                libraryMessage = "目录检查完成：成功 $checked 部，失败 $failed 部，来源不可用 $unavailable 部"
            } finally {
                setLibraryOperationBusy(false)
            }
        }
    }

    val currentChapterIndex = currentChapter?.let { current ->
        chapters.indexOfFirst { it.url == current.url }
    } ?: -1

    val activeReader = mangaReaderSession
    val activeReaderToken = readerState.mangaReaderToken.value
    if (activeReader != null) {
        TsubakiTheme {
            MangaReaderScreen(activeReader, onClose = {
                // A callback retained by an old screen must not close a newer reader instance.
                if (activeReaderToken != null && readerState.mangaReaderToken.value === activeReaderToken) {
                    mangaReaderSession = null
                    mangaResumePage = null
                    readerState.mangaReaderToken.value = null
                    val closeWrite = mangaProgressWriter.enqueueClose(
                        activeReaderToken,
                        System.currentTimeMillis(),
                    )
                    scope.launch {
                        try {
                            closeWrite.await()
                        } catch (error: kotlinx.coroutines.CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            Log.w("MangaProgress", "关闭阅读器时保存恢复状态失败", error)
                        }
                    }
                } else {
                    Log.d("MangaProgress", "忽略已过期阅读器关闭回调")
                }
            }, initialPage = mangaResumePage, onChapterChanged = { previousSession, session, page ->
                    // A chapter boundary is an explicit new resume target. Accept it only
                    // when the active reader token and chapter still match the callback origin.
                    val activeSession = mangaReaderSession
                    if (activeReaderToken != null &&
                        readerState.mangaReaderToken.value === activeReaderToken &&
                        activeSession != null &&
                        activeSession.source.id == previousSession.source.id &&
                        activeSession.bookKey == previousSession.bookKey &&
                        activeSession.revision == previousSession.revision &&
                        activeSession.chapter.url == previousSession.chapter.url &&
                        session.chapter.url != previousSession.chapter.url
                    ) {
                        mangaReaderSession = session
                        mangaResumePage = page
                        val beginWrite = mangaProgressWriter.enqueueBegin(
                            createResumeRecord(session, page),
                            activeReaderToken,
                        )
                        scope.launch {
                            try {
                                beginWrite.await()
                            } catch (error: kotlinx.coroutines.CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                mangaStatusMessage = "章节切换后恢复位置保存失败"
                                Log.w("MangaProgress", "章节切换恢复位置保存失败", error)
                            }
                        }
                    }
                }, onProgress = { session, page ->
                    // Reject callbacks from a closed or superseded reader, replaced work, or a prior chapter.
                    val activeSession = mangaReaderSession
                    if (activeReaderToken != null &&
                        readerState.mangaReaderToken.value === activeReaderToken &&
                        activeSession != null &&
                        activeSession.source.id == session.source.id &&
                        activeSession.bookKey == session.bookKey &&
                        activeSession.revision == session.revision &&
                        activeSession.chapter.url == session.chapter.url
                    ) {
                        mangaReaderSession = session
                        mangaResumePage = page
                        val work = mangaWork?.takeIf {
                            it.sourceId == session.source.id && it.detailUrl == session.bookKey
                        }
                        val progressWrite = persistResumeProgress(session, page, work, activeReaderToken)
                        scope.launch {
                            try {
                                progressWrite.await()
                            } catch (error: kotlinx.coroutines.CancellationException) {
                                throw error
                            } catch (error: Exception) {
                                libraryMessage = "阅读进度保存失败"
                                Log.w("MangaProgress", "漫画进度保存失败", error)
                            }
                        }
                    }
                })
        }
        return
    }

    TsubakiTheme {
        pendingMihonInstall?.let { extension ->
            val prepared = preparedMihonApks[extension.packageName]
            AlertDialog(
                onDismissRequest = { pendingMihonInstall = null },
                title = { Text("确认运行第三方扩展？") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            buildString {
                                append("此操作会将 APK 写入椿阅私有目录，并在本应用进程内运行第三方代码。")
                                append("\n\n仅建议在一次性 Android 15 模拟器中继续，不要在日常真机上执行。")
                                append("\n\n包名：")
                                append(extension.packageName)
                                append("\n版本：")
                                append(extension.versionName)
                                append("（")
                                append(extension.versionCode)
                                append("）")
                                if (prepared != null) {
                                    append("\n扩展 API：")
                                    append(prepared.extensionLib)
                                    append("\n签名证书 SHA-256：")
                                    append(prepared.signingFingerprint)
                                    append("\nAPK SHA-256：")
                                    append(prepared.sha256)
                                } else {
                                    append("\nAPK 暂存文件不可用，请重新下载并校验。")
                                }
                            },
                            modifier = Modifier.testTag("extension-install-confirmation-details")
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            pendingMihonInstall = null
                            installMihonExtensionApk(extension)
                        },
                        enabled = prepared != null,
                        modifier = Modifier.testTag("extension-install-confirm-${extension.packageName}")
                    ) {
                        Text("我已核对哈希，确认运行")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { pendingMihonInstall = null },
                        modifier = Modifier.testTag("extension-install-cancel-${extension.packageName}")
                    ) {
                        Text("取消")
                    }
                }
            )
        }
        uninstallCandidate?.let { extension ->
            AlertDialog(
                onDismissRequest = { uninstallCandidate = null },
                title = { Text("卸载漫画扩展？") },
                text = { Text(extension.appName + " · " + extension.versionName + "；只删除椿阅私有 APK，保留停用的历史记录。") },
                confirmButton = { TextButton(onClick = { removeExtension(extension) }) { Text("确认卸载") } },
                dismissButton = { TextButton(onClick = { uninstallCandidate = null }) { Text("取消") } }
            )
        }
        if (mangaFilterDialogOpen) {
            MangaSourceFilterDialog(
                filters = mangaSourceFilters,
                values = mangaFilterValues,
                onValueChange = { index, value ->
                    mangaFilterValues = mangaFilterValues + (index to value)
                },
                onReset = {
                    mangaFilterValues = mangaSourceFilters.associate { it.index to it.initialValue }
                },
                onDismiss = { mangaFilterDialogOpen = false },
                onApply = {
                    if (mangaKeyword.isBlank()) {
                        mangaStatusMessage = "请先输入漫画名称，再应用分类或标签筛选"
                    } else {
                        mangaFilterDialogOpen = false
                        selectedMangaSource?.let { runMangaSearch(it) }
                    }
                }
            )
        }
        if (editorOpen) {
            AlertDialog(
                onDismissRequest = { if (!editorBusy) editorOpen = false },
                title = { Text(if (editorOriginal == null) "新建原生漫画来源" else "编辑原生漫画来源") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("仅支持独立 JSON/CSS/GET 规则；保存变更后默认停用，需重新验收。")
                        TextField(value = editorText, onValueChange = { editorText = it },
                            enabled = !editorBusy, modifier = Modifier.fillMaxWidth(), minLines = 5, maxLines = 12)
                        if (editorError.isNotBlank()) Text(editorError, color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = {
                    TextButton(enabled = !editorBusy && !mangaBusy, onClick = {
                        editorBusy = true
                        scope.launch {
                            try {
                                val changed = withContext(Dispatchers.IO) {
                                    database.saveNativeMangaSource(editorText, editorOriginal)
                                }
                                if (changed) clearMangaReadingState()
                                mangaStatusMessage = if (changed) "来源保存成功，等待真实验收" else "规则未修改，保留原验证状态"
                                editorOpen = false
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (e: Throwable) { editorError = e.message ?: "保存失败" }
                            finally { editorBusy = false }
                        }
                    }) { Text("保存") }
                },
                dismissButton = { TextButton(enabled = !editorBusy, onClick = { editorOpen = false }) { Text("取消") } }
            )
        }
        if (libraryRefreshConfirmOpen) {
            AlertDialog(
                onDismissRequest = { libraryRefreshConfirmOpen = false },
                title = { Text("检查书架目录") },
                text = {
                    Text(
                        "将依次检查 ${library.size} 部书架作品的详情和章节目录，更新本地目录变化状态。" +
                            "不会自动下载章节；来源不可用或已停用的作品会跳过。此操作可能产生多次网络请求。"
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            libraryRefreshConfirmOpen = false
                            refreshLibraryDirectories()
                        },
                        enabled = library.isNotEmpty() && !libraryBusy && !busy && !mangaBusy &&
                            extensionInstallBusyPackage == null && !extensionStartupBusy
                    ) { Text("开始检查") }
                },
                dismissButton = {
                    TextButton(onClick = { libraryRefreshConfirmOpen = false }) { Text("取消") }
                }
            )
        }
        val gridColumns = mihonGridColumnCount(LocalConfiguration.current.screenWidthDp)
        val navigationTabs = AppTab.entries
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            selectedTab.title,
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    actions = {
                        if (selectedTab == AppTab.Library) {
                            IconButton(
                                onClick = { librarySearchExpanded = !librarySearchExpanded },
                                modifier = Modifier.testTag("library-search-toggle")
                            ) {
                                Icon(Icons.Filled.Search, contentDescription = "搜索书架")
                            }
                            IconButton(
                                onClick = { libraryFiltersExpanded = !libraryFiltersExpanded },
                                modifier = Modifier.testTag("library-filter-toggle")
                            ) {
                                Icon(
                                    Icons.Filled.FilterList,
                                    contentDescription = "筛选与布局",
                                    tint = if (libraryFiltersExpanded) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { libraryRefreshConfirmOpen = true },
                                enabled = !libraryBusy && !busy && !mangaBusy &&
                                    extensionInstallBusyPackage == null && !extensionStartupBusy,
                                modifier = Modifier.testTag("library-refresh")
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "检查书架目录")
                            }
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar {
                    navigationTabs.forEach { tab ->
                        val icon = when (tab) {
                            AppTab.Library -> Icons.Filled.Bookmarks
                            AppTab.Updates -> Icons.Filled.Update
                            AppTab.History -> Icons.Filled.History
                            AppTab.Browse -> Icons.Filled.Explore
                            AppTab.More -> Icons.Filled.MoreHoriz
                        }
                        NavigationBarItem(
                            modifier = Modifier.testTag("navigation-tab-${tab.name.lowercase()}"),
                            selected = selectedTab == tab,
                            onClick = { if (!libraryBusy) selectedTab = tab },
                            enabled = !libraryBusy,
                            icon = { Icon(icon, contentDescription = tab.title) },
                            label = { Text(tab.title, maxLines = 1) }
                        )
                    }
                }
            }
        ) { padding ->
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                color = MaterialTheme.colorScheme.background
            ) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp).testTag("main-list"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (selectedTab) {
                        AppTab.Library -> {
                            val visible = filterLibrary(library, libraryFilter, librarySort, libraryQuery, libraryCategory)
                            val locked = libraryBusy || busy || mangaBusy ||
                                extensionInstallBusyPackage != null || extensionStartupBusy
                            item {
                                LibraryControls(
                                    query = libraryQuery,
                                    onQuery = { libraryQuery = it },
                                    filter = libraryFilter,
                                    onFilter = { libraryFilter = it },
                                    sort = librarySort,
                                    onSort = { librarySort = it },
                                    categories = library.map { it.category }.distinct().sorted(),
                                    category = libraryCategory,
                                    onCategory = { libraryCategory = it },
                                    layout = libraryLayout,
                                    onLayout = { libraryLayout = it },
                                    showSearch = librarySearchExpanded,
                                    showFilters = libraryFiltersExpanded
                                )
                                if (libraryMessage.isNotBlank()) {
                                    Text(libraryMessage, style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (visible.isEmpty()) {
                                item { Text("没有匹配作品。打开小说或漫画详情即可收藏，阅读后自动记录。") }
                            } else if (libraryLayout == LibraryLayoutMode.GRID) {
                                val rows = visible.chunked(gridColumns)
                                items(rows, key = { "library-grid-row:" + it.first().id }) { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = androidx.compose.ui.Alignment.Top
                                    ) {
                                        row.forEach { work ->
                                            LibraryCoverCard(
                                                modifier = Modifier.weight(1f),
                                                work = work,
                                                available = workSource(work) != null,
                                                busy = locked,
                                                onOpen = { resume -> loadLibraryWork(work, resume) },
                                                onFavorite = { saveFavorite(work, !work.favorite) }
                                            )
                                        }
                                        repeat(gridColumns - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                            } else {
                                items(visible, key = { "library:" + it.id }) { work ->
                                    LibraryWorkCard(
                                        work, workSource(work) != null, locked,
                                        onOpen = { resume -> loadLibraryWork(work, resume) },
                                        onFavorite = { saveFavorite(work, !work.favorite) },
                                        onCheck = { loadLibraryWork(work, false, true) },
                                        onCategory = { category ->
                                            scope.launch { database.libraryDao().categorize(work.id, category) }
                                        },
                                        onDelete = { scope.launch { database.libraryDao().delete(work.id) } }
                                    )
                                    if (work.hasUpdate) {
                                        TextButton(
                                            onClick = { scope.launch { database.libraryDao().acknowledgeUpdate(work.id) } },
                                            enabled = !locked
                                        ) { Text("标记已查看") }
                                    }
                                }
                            }
                        }

                        AppTab.Updates -> {
                            val updateItems = library.filter { it.hasUpdate }
                                .sortedWith(compareByDescending<LibraryWork> { it.lastCheckedAt }
                                    .thenByDescending { it.lastReadAt })
                            val locked = libraryBusy || busy || mangaBusy ||
                                extensionInstallBusyPackage != null || extensionStartupBusy
                            item {
                                SectionCard(
                                    title = "目录更新",
                                    detail = "发现 ${updateItems.size} 部作品的目录指纹发生变化。这里显示目录变化提醒，不会把章节数量变化误报成已确认的新章节。"
                                )
                            }
                            if (updateItems.isEmpty()) {
                                item {
                                    SectionCard(
                                        title = "暂无目录更新",
                                        detail = "当书架作品检查目录后发现变化，会出现在这里。你可以先到书架选择作品并执行「检查目录」。"
                                    )
                                    TextButton(onClick = { selectedTab = AppTab.Library }) {
                                        Text("前往书架")
                                    }
                                }
                            } else {
                                items(updateItems, key = { "update:" + it.id }) { work ->
                                    LibraryWorkCard(
                                        work = work,
                                        available = workSource(work) != null,
                                        busy = locked,
                                        onOpen = { resume -> loadLibraryWork(work, resume) },
                                        onFavorite = { saveFavorite(work, !work.favorite) },
                                        onCheck = { loadLibraryWork(work, false, true) },
                                        onCategory = { category ->
                                            scope.launch { database.libraryDao().categorize(work.id, category) }
                                        },
                                        onDelete = { scope.launch { database.libraryDao().delete(work.id) } }
                                    )
                                    TextButton(
                                        onClick = { scope.launch { database.libraryDao().acknowledgeUpdate(work.id) } },
                                        enabled = !locked
                                    ) { Text("标记已查看") }
                                }
                            }
                        }

                        AppTab.History -> {
                            val historyItems = library.filter { it.lastReadAt > 0 }
                                .sortedWith(compareByDescending<LibraryWork> { it.lastReadAt }
                                    .thenByDescending { it.addedAt })
                            val locked = libraryBusy || busy || mangaBusy ||
                                extensionInstallBusyPackage != null || extensionStartupBusy
                            item {
                                SectionCard(
                                    title = "最近阅读",
                                    detail = "共 ${historyItems.size} 部作品有阅读进度。点击「续读」恢复上次位置，或打开目录选择其他章节。"
                                )
                            }
                            if (historyItems.isEmpty()) {
                                item {
                                    SectionCard(
                                        title = "还没有阅读记录",
                                        detail = "开始阅读小说或漫画后，作品与最近阅读位置会自动出现在这里。"
                                    )
                                }
                            } else {
                                items(historyItems, key = { "history:" + it.id }) { work ->
                                    LibraryWorkCard(
                                        work = work,
                                        available = workSource(work) != null,
                                        busy = locked,
                                        onOpen = { resume -> loadLibraryWork(work, resume) },
                                        onFavorite = { saveFavorite(work, !work.favorite) },
                                        onCheck = { loadLibraryWork(work, false, true) },
                                        onCategory = { category ->
                                            scope.launch { database.libraryDao().categorize(work.id, category) }
                                        },
                                        onDelete = { scope.launch { database.libraryDao().delete(work.id) } }
                                    )
                                }
                            }
                        }

                        AppTab.Browse -> {
                            item {
                                BrowseSectionNavigation(
                                    selected = browseSection,
                                    onSelected = { browseSection = it }
                                )
                            }
                            when (browseSection) {
                                BrowseSection.NOVELS -> {
                                item {
                                    Text("小说搜索", modifier = Modifier.testTag("novel-search-title"), style = MaterialTheme.typography.titleLarge)
                                    TextButton(
                                        onClick = { sourceMenuExpanded = true },
                                        modifier = Modifier.testTag("novel-source-selector"),
                                        enabled = !busy && !libraryBusy && availableNovelSources.isNotEmpty()
                                    ) {
                                        Text(selectedSource?.name ?: "选择小说书源")
                                    }
                                    DropdownMenu(
                                        expanded = sourceMenuExpanded,
                                        onDismissRequest = { sourceMenuExpanded = false }
                                    ) {
                                        availableNovelSources.forEach { source ->
                                            DropdownMenuItem(
                                                text = { Text(source.name) },
                                                onClick = {
                                                    selectedSourceId = source.id
                                                    sourceMenuExpanded = false
                                                    searchResults = emptyList()
                                                    selectedDetail = null
                                                    chapters = emptyList()
                                                    currentChapter = null
                                                    readingContent = null
                                                }
                                            )
                                        }
                                    }
                                    if (availableNovelSources.isEmpty()) {
                                        Text(
                                            "暂无已验证并启用的小说书源，请到来源管理中测试并启用。",
                                            modifier = Modifier.testTag("novel-source-empty-state"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                item {
                                    TextField(
                                        value = keyword,
                                        onValueChange = { keyword = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text("小说名称 / 关键词") },
                                        singleLine = true
                                    )
                                }
                                item {
                                    Button(
                                        onClick = { selectedSource?.let(::runSearch) },
                                        enabled = !busy && selectedSource != null && keyword.isNotBlank(),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(if (busy) "处理中……" else "搜索小说")
                                    }
                                }
                                items(searchResults) { hit ->
                                    WorkSearchResultCard(
                                        familyLabel = "小说",
                                        title = hit.title,
                                        author = hit.author,
                                        latestChapter = hit.latestChapter,
                                        coverUrl = hit.coverUrl,
                                        cardTestTag = "novel-result-${hit.title}",
                                        openTestTag = "novel-result-open-${hit.title}",
                                        openLabel = "查看详情与目录",
                                        enabled = !busy && selectedSource != null,
                                        onOpen = { selectedSource?.let { openBook(it, hit) } }
                                    )
                                }
                                selectedDetail?.let { detail ->
                                    item {
                                        val work = novelWork
                                        val favorite = work?.let { saved ->
                                            library.any { it.id == saved.id && it.favorite }
                                        } == true
                                        NovelDetailPanel(
                                            detail = detail,
                                            sourceName = work?.sourceName ?: selectedSource?.name.orEmpty(),
                                            chapterCount = chapters.size,
                                            isFavorite = favorite,
                                            onFavorite = { work?.let { saveFavorite(it, !favorite) } }
                                        )
                                    }
                                }
                                if (chapters.isNotEmpty()) {
                                    item {
                                        ChapterSectionHeading(
                                            title = "章节目录",
                                            detail = "${chapters.size} 章"
                                        )
                                    }
                                    items(chapters, key = { "novel-chapter:" + it.url }) { chapter ->
                                        NovelChapterRow(
                                            title = chapter.title,
                                            enabled = !busy && selectedSource != null,
                                            onRead = { selectedSource?.let { openChapter(it, chapter) } }
                                        )
                                    }
                                }
                                readingContent?.let { content ->
                                    item {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            Text(content.title, style = MaterialTheme.typography.titleLarge)
                                            Text(
                                                "本章已合并加载 " + content.pagesLoaded + " 页",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (content.isTruncated) {
                                                Text(
                                                    "本章超过 20 页，已暂停自动翻页；剩余内容地址：" +
                                                        (content.nextPageUrl ?: ""),
                                                    color = MaterialTheme.colorScheme.error,
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                            Text(
                                                content.text,
                                                style = MaterialTheme.typography.bodyLarge
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                TextButton(
                                                    onClick = {
                                                        selectedSource?.let { source ->
                                                            chapters.getOrNull(currentChapterIndex - 1)
                                                                ?.let { openChapter(source, it) }
                                                        }
                                                    },
                                                    enabled = !busy && currentChapterIndex > 0
                                                ) {
                                                    Text("上一章")
                                                }
                                                TextButton(
                                                    onClick = {
                                                        selectedSource?.let { source ->
                                                            chapters.getOrNull(currentChapterIndex + 1)
                                                                ?.let { openChapter(source, it) }
                                                        }
                                                    },
                                                    enabled = !busy &&
                                                        currentChapterIndex >= 0 &&
                                                        currentChapterIndex < chapters.lastIndex
                                                ) {
                                                    Text("下一章")
                                                }
                                            }
                                        }
                                    }
                                }
                                if (novelSources.isEmpty()) {
                                    item {
                                        SectionCard(
                                            title = "还没有小说书源",
                                            detail = "先到「来源」页导入 Legado JSON 书源。"
                                        )
                                    }
                                }
                                if (statusMessage.isNotBlank()) {
                                    item { Text(statusMessage, color = MaterialTheme.colorScheme.primary) }
                                }
                            
                                }
                                BrowseSection.MANGA -> {
                                    item {
                                        val usedMiB = offlineStorageSnapshot.usedBytes / (1024L * 1024L)
                                        val limitMiB = offlineStorageSnapshot.limitBytes / (1024L * 1024L)
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "离线 ${offlineStorageSnapshot.chapters.size} 章 · ${usedMiB}/${limitMiB} MiB",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(Modifier.weight(1f))
                                            TextButton(
                                                modifier = Modifier.testTag("manga-offline-manager-toggle"),
                                                onClick = {
                                                    if (!offlineManagerExpanded) refreshOfflineStorage()
                                                    offlineManagerExpanded = !offlineManagerExpanded
                                                }
                                            ) {
                                                Text(if (offlineManagerExpanded) "收起离线" else "管理离线")
                                            }
                                            if (offlineManagerExpanded) {
                                                TextButton(
                                                    onClick = { refreshOfflineStorage() },
                                                    enabled = !offlineStorageBusy
                                                ) {
                                                    Text(if (offlineStorageBusy) "刷新中" else "刷新")
                                                }
                                            }
                                        }
                                    }
                                    if (offlineManagerExpanded) {
                                        item {
                                            if (offlineStorageMessage.isNotBlank()) {
                                                Text(
                                                    offlineStorageMessage,
                                                    color = MaterialTheme.colorScheme.error,
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                            }
                                            if (offlineStorageSnapshot.chapters.isEmpty() && !offlineStorageBusy) {
                                                Text(
                                                    "还没有离线章节。可以在章节列表中点击下载图标。",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        items(
                                            offlineStorageSnapshot.chapters,
                                            key = { "offline:" + it.chapterKey }
                                        ) { saved ->
                                            val sizeLabel = if (saved.bytes < 1024L * 1024L) {
                                                "${saved.bytes / 1024L} KiB"
                                            } else {
                                                "${saved.bytes / (1024L * 1024L)} MiB"
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth()
                                                    .testTag("manga-offline-item-${saved.chapterKey}")
                                                    .padding(vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                                ) {
                                                    Text(saved.bookTitle, style = MaterialTheme.typography.bodyMedium)
                                                    Text(saved.chapterTitle, style = MaterialTheme.typography.labelSmall)
                                                    Text(
                                                        "${saved.sourceName} · ${saved.pageCount} 页 · $sizeLabel",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                TextButton(
                                                    modifier = Modifier.testTag("manga-offline-open-${saved.chapterKey}"),
                                                    onClick = { openSavedOfflineChapter(saved) },
                                                    enabled = !mangaBusy && saved.sourceId.isNotBlank() &&
                                                        saved.sourceRevision.isNotBlank() && saved.bookKey.isNotBlank() &&
                                                        saved.chapterUrl.isNotBlank()
                                                ) { Text("打开") }
                                                TextButton(
                                                    modifier = Modifier.testTag("manga-offline-delete-${saved.chapterKey}"),
                                                    onClick = {
                                                        scope.launch {
                                                            val deleted = offlineChapterStore.delete(saved.chapterKey)
                                                            if (deleted) {
                                                                mangaOfflineProgress = mangaOfflineProgress +
                                                                    (saved.chapterKey to "已删除离线副本")
                                                            }
                                                            refreshOfflineStorage()
                                                        }
                                                    },
                                                    enabled = !offlineStorageBusy
                                                ) { Text("删除") }
                                            }
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                                        }
                                    }
                                                                if (selectedMangaDetail == null) {
item {
                                    TextButton(
                                        modifier = Modifier.testTag("manga-source-selector"),
                                        onClick = { mangaSourceMenuExpanded = true },
                                        enabled = !mangaBusy && extensionInstallBusyPackage == null && !extensionStartupBusy
                                    ) {
                                        Text(selectedMangaSource?.name ?: "选择漫画来源")
                                    }
                                    DropdownMenu(
                                        expanded = mangaSourceMenuExpanded,
                                        onDismissRequest = { mangaSourceMenuExpanded = false }
                                    ) {
                                        mangaSources.forEach { source ->
                                            DropdownMenuItem(
                                                modifier = Modifier.testTag("manga-source-option-${source.id}"),
                                                text = { Text(source.name) },
                                                onClick = {
                                                    selectedMangaSourceId = source.id
                                                    acceptanceTitle = ""
                                                    acceptanceChapter = ""
                                                    mangaSourceMenuExpanded = false
                                                    mangaSearchResults = emptyList()
                                                    mangaSearchQuery = ""
                                                    mangaSearchPage = 0
                                                    mangaSearchHasNextPage = null
                                                    mangaDiscoveryMode = MangaDiscoveryMode.SEARCH
                                                    mangaSourceFilters = emptyList()
                                                    mangaFilterValues = emptyMap()
                                                    mangaFilterDialogOpen = false
                                                    selectedMangaDetail = null
                                                    mangaChapters = emptyList()
                                                    mangaPages = emptyList()
                                                    mangaPreviewBitmap = null
                                                }
                                            )
                                        }
                                    }
                                    MangaDiscoveryModeSelector(
                                        mode = mangaDiscoveryMode,
                                        onModeChange = { mode ->
                                            when (mode) {
                                                MangaDiscoveryMode.SEARCH -> {
                                                    mangaDiscoveryMode = mode
                                                    mangaSearchResults = emptyList()
                                                    mangaSearchQuery = ""
                                                    mangaSearchPage = 0
                                                    mangaSearchHasNextPage = null
                                                }
                                                MangaDiscoveryMode.POPULAR,
                                                MangaDiscoveryMode.LATEST -> selectedMangaSource?.let {
                                                    runMangaBrowse(it, mode)
                                                }
                                            }
                                        }
                                    )
                                    if (mangaDiscoveryMode == MangaDiscoveryMode.SEARCH) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            OutlinedTextField(
                                                value = mangaKeyword,
                                                onValueChange = { mangaKeyword = it },
                                                modifier = Modifier.weight(1f).testTag("manga-search-query"),
                                                placeholder = { Text("搜索漫画") },
                                                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                                                singleLine = true
                                            )
                                            IconButton(
                                                onClick = { selectedMangaSource?.let { runMangaSearch(it) } },
                                                modifier = Modifier.testTag("manga-search-submit"),
                                                enabled = !mangaBusy && extensionInstallBusyPackage == null &&
                                                    selectedMangaSource != null && mangaKeyword.isNotBlank()
                                            ) {
                                                Icon(Icons.Filled.Search, contentDescription = "搜索漫画")
                                            }
                                            IconButton(
                                                onClick = { selectedMangaSource?.let { loadMangaSourceFilters(it) } },
                                                modifier = Modifier.testTag("manga-search-filters"),
                                                enabled = !mangaBusy && extensionInstallBusyPackage == null &&
                                                    selectedMangaSource != null && !extensionStartupBusy
                                            ) {
                                                Icon(Icons.Filled.FilterList, contentDescription = "分类与标签")
                                            }
                                        }
                                        Text(
                                            mangaStatusMessage.ifBlank { "选择漫画来源后搜索" },
                                            modifier = Modifier.testTag("manga-status-message"),
                                            color = MaterialTheme.colorScheme.primary,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    } else {
                                        Text(
                                            if (mangaDiscoveryMode == MangaDiscoveryMode.POPULAR) "热门漫画" else "最新更新",
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                    }
                                }
                                if (mangaSources.isEmpty()) {
                                    item {
                                        SectionCard(
                                            title = "尚未加载漫画来源",
                                            detail = "可以导入椿阅原生漫画 JSON，或从 Mihon / Keiyoushi 目录下载、校验并明确确认加载漫画扩展。Legado 书源不会被当作漫画源。"
                                        )
                                    }
                                }
                                val mangaResultRows = mangaSearchResults.chunked(gridColumns)
                                items(mangaResultRows, key = { row -> "manga-grid:" + row.firstOrNull()?.detailUrl.orEmpty() }) { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        row.forEach { hit ->
                                            MangaSearchGridItem(
                                                modifier = Modifier.weight(1f),
                                                title = hit.title,
                                                author = hit.author,
                                                latestChapter = hit.latestChapter,
                                                coverUrl = hit.coverUrl,
                                                cardTestTag = "manga-result-${hit.title}",
                                                openTestTag = "manga-result-open-${hit.title}",
                                                enabled = !mangaBusy && extensionInstallBusyPackage == null &&
                                                    selectedMangaSource != null,
                                                onOpen = { selectedMangaSource?.let { openManga(it, hit) } }
                                            )
                                        }
                                        repeat(gridColumns - row.size) { Spacer(Modifier.weight(1f)) }
                                    }
                                }
                                selectedMangaSource?.let { source ->
                                    if (mangaSearchPage > 0) {
                                        item {
                                            Column(
                                                modifier = Modifier.fillMaxWidth().testTag("manga-search-pagination"),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    (when (mangaDiscoveryMode) {
                                                        MangaDiscoveryMode.SEARCH -> "搜索：${mangaSearchQuery}"
                                                        MangaDiscoveryMode.POPULAR -> "热门漫画"
                                                        MangaDiscoveryMode.LATEST -> "最新更新"
                                                    }) + " · 第 ${mangaSearchPage} 页 · 累计 ${mangaSearchResults.size} 条",
                                                    modifier = Modifier.testTag("manga-search-page-status"),
                                                    style = MaterialTheme.typography.bodySmall
                                                )
                                                when {
                                                    mangaDiscoveryMode == MangaDiscoveryMode.SEARCH &&
                                                        mangaKeyword.trim() != mangaSearchQuery -> Text(
                                                            "搜索关键词已修改，请重新搜索后再加载下一页",
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    mangaSearchHasNextPage == false || mangaSearchPage >= MAX_MANGA_SEARCH_PAGES -> Text(
                                                        "没有更多结果",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                    else -> Button(
                                                        onClick = { loadMoreMangaSearch(source) },
                                                        modifier = Modifier.fillMaxWidth().testTag("manga-search-load-more"),
                                                        enabled = !mangaBusy && extensionInstallBusyPackage == null &&
                                                            !extensionStartupBusy &&
                                                            (mangaDiscoveryMode != MangaDiscoveryMode.SEARCH ||
                                                                mangaKeyword.trim() == mangaSearchQuery)
                                                    ) {
                                                        Text(if (mangaBusy) "正在加载……" else "加载更多")
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                } else {
                                    item {
                                        Text(
                                            mangaStatusMessage,
                                            modifier = Modifier.testTag("manga-status-message"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                selectedMangaDetail?.let { detail ->
                                    item {
                                        val work = mangaWork
                                        val favorite = work?.let { saved -> library.any { it.id == saved.id && it.favorite } } == true
                                        MangaDetailPanel(
                                            detail = detail,
                                            isFavorite = favorite,
                                            onFavorite = { work?.let { saveFavorite(it, !favorite) } },
                                            sourceName = work?.sourceName ?: selectedMangaSource?.name.orEmpty(),
                                            chapterCount = mangaChapters.size,
                                            onBack = {
                                                selectedMangaDetail = null
                                                mangaChapters = emptyList()
                                                mangaWork = null
                                                mangaChapterQuery = ""
                                                mangaChapterReadFilter = MangaChapterReadFilter.ALL
                                            }
                                        )
                                    }
                                }
                                if (mangaChapters.isNotEmpty()) {
                                    item {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                ChapterSectionHeading(
                                                    title = "章节目录",
                                                    detail = "${displayedMangaChapters.size}/${mangaChapters.size} 章",
                                                    trailing = {
                                                        TextButton(
                                                            modifier = Modifier.testTag("manga-chapter-order"),
                                                            onClick = { mangaChapterReversed = !mangaChapterReversed }
                                                        ) {
                                                            Text(if (mangaChapterReversed) "恢复源顺序" else "倒序显示")
                                                        }
                                                    }
                                                )
                                            }
                                            MangaChapterListControls(
                                                query = mangaChapterQuery,
                                                onQueryChange = { mangaChapterQuery = it },
                                                selectedFilter = mangaChapterReadFilter,
                                                onFilterChange = { mangaChapterReadFilter = it },
                                                counts = mangaChapterReadCounts,
                                                totalCount = mangaChapters.size,
                                                visibleCount = displayedMangaChapters.size
                                            )
                                        }
                                    }
                                }
                                if (mangaChapters.isNotEmpty() && displayedMangaChapters.isEmpty()) {
                                    item {
                                        Text(
                                            "没有符合条件的章节",
                                            modifier = Modifier.fillMaxWidth().testTag("manga-chapter-empty"),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                items(displayedMangaChapters, key = { "manga-chapter:" + it.url }) { chapter ->
                                    val chapterProgress = mangaChapterProgressByUrl[chapter.url]
                                    val offlineKey = mangaWork?.takeIf { it.sourceId == selectedMangaSource?.id }?.let { work ->
                                        offlineChapterStore.chapterKey(
                                            work.sourceId, selectedMangaSource?.sourcePackHash.orEmpty(),
                                            work.detailUrl, chapter.url
                                        )
                                    }.orEmpty()
                                    val offlineStatus = mangaOfflineProgress[offlineKey]
                                    var offlineSaved by remember(offlineKey) { mutableStateOf(false) }
                                    // Manifest and file checks can touch thousands of page files;
                                    // keep them off the Compose main thread and refresh only when
                                    // a download completes or a saved chapter is deleted.
                                    LaunchedEffect(
                                        offlineKey,
                                        offlineStatus == "离线可读",
                                        offlineStatus == "已删除离线副本"
                                    ) {
                                        offlineSaved = offlineKey.isNotBlank() && withContext(Dispatchers.IO) {
                                            offlineChapterStore.isDownloaded(offlineKey)
                                        }
                                    }
                                    val offlineBusy = mangaOfflineBusyChapter == offlineKey
                                    val metadata = buildList {
                                        chapter.chapterNumber?.let { add("第" + it.toString().removeSuffix(".0") + "话") }
                                        chapter.scanlator?.takeIf(String::isNotBlank)?.let(::add)
                                        chapter.uploadedAtEpochMs?.takeIf { it > 0L }?.let {
                                            add(java.text.DateFormat.getDateInstance().format(java.util.Date(it)))
                                        }
                                        if (chapter.locked) add("锁定")
                                    }.joinToString(" · ")
                                    val progressLabel = when {
                                        chapterProgress == null -> "未读"
                                        chapterProgress.completed -> if (chapterProgress.pageCount > 0) {
                                            "已读 · 最近 ${chapterProgress.page + 1}/${chapterProgress.pageCount} 页"
                                        } else "已读"
                                        chapterProgress.pageCount > 0 ->
                                            "阅读中 · ${chapterProgress.page + 1}/${chapterProgress.pageCount} 页"
                                        else -> "未读"
                                    }
                                    MangaChapterRow(
                                        title = chapter.title,
                                        metadata = metadata,
                                        progressLabel = progressLabel,
                                        completed = chapterProgress?.completed == true,
                                        offlineStatus = offlineStatus,
                                        offlineSaved = offlineSaved,
                                        offlineBusy = offlineBusy,
                                        offlineEnabled = !mangaBusy && mangaOfflineBusyChapter == null &&
                                            selectedMangaSource != null && offlineKey.isNotBlank() && !chapter.locked,
                                        readStateEnabled = !mangaBusy && mangaWork != null &&
                                            selectedMangaSource != null && mangaWork?.sourceId == selectedMangaSource?.id,
                                        openEnabled = !mangaBusy && extensionInstallBusyPackage == null &&
                                            selectedMangaSource != null,
                                        onOffline = {
                                            selectedMangaSource?.let { source ->
                                                if (offlineSaved) deleteOfflineMangaChapter(source, chapter)
                                                else downloadMangaChapter(source, chapter)
                                            }
                                        },
                                        onReadState = {
                                            val work = mangaWork?.takeIf {
                                                it.family == "MANGA" && it.sourceId == selectedMangaSource?.id
                                            }
                                            if (work != null) {
                                                val completed = chapterProgress?.completed != true
                                                val at = System.currentTimeMillis()
                                                scope.launch {
                                                    try {
                                                        withContext(Dispatchers.IO) {
                                                            database.libraryDao().setMangaChapterReadState(
                                                                work, chapter.url, chapter.title, completed, at
                                                            )
                                                        }
                                                        mangaStatusMessage = if (completed) "已标记为已读" else "已标记为未读"
                                                    } catch (_: Exception) {
                                                        mangaStatusMessage = "章节状态保存失败，请重试"
                                                    }
                                                }
                                            }
                                        },
                                        onOpen = {
                                            selectedMangaSource?.let { openMangaChapter(it, chapter) }
                                        }
                                    )

                                }
                                if (mangaPages.isNotEmpty()) {
                                    item {
                                        SectionCard(
                                            title = "图片页列表",
                                            detail = "已解析 " + mangaPages.size + " 页。解析出 URL 不代表图片已成功下载或解码。"
                                        )
                                        Button(
                                            onClick = {
                                                selectedMangaSource?.let { verifyFirstMangaImage(it) }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            enabled = !mangaBusy && extensionInstallBusyPackage == null &&
                                                selectedMangaSource != null
                                        ) {
                                            Text("下载并解码首张图片")
                                        }
                                    }
                                }
                                mangaPreviewBitmap?.let { bitmap ->
                                    item {
                                        Image(
                                            bitmap = bitmap,
                                            contentDescription = "漫画首张图片预览",
                                            modifier = Modifier.fillMaxWidth(),
                                            contentScale = ContentScale.FillWidth
                                        )
                                    }
                                }
                                items(mangaPages) { page ->
                                    Text(
                                        "第 " + (page.pageNumber + 1) + " 页 · " + page.imageUrl,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                selectedMangaSource?.let { source ->
                                    item {
                                        Card(modifier = Modifier.fillMaxWidth()) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("来源启用状态")
                                                    Text(
                                                        sourceVerificationLabel(source.verificationState),
                                                        modifier = Modifier.testTag("manga-source-verification-${source.id}"),
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                }
                                                Switch(
                                                    checked = source.enabled,
                                                    onCheckedChange = { checked ->
                                                        scope.launch {
                                                            val changed = withContext(Dispatchers.IO) {
                                                                database.sourceDao().setEnabled(source.id, checked)
                                                            }
                                                            mangaStatusMessage = if (checked && changed == 0) {
                                                                "需要先完成五级验收及连续三页图片解码，才能启用来源"
                                                            } else {
                                                                if (checked) "漫画来源已启用" else "漫画来源已停用"
                                                            }
                                                        }
                                                    },
                                                    enabled = !mangaBusy
                                                )
                                            }
                                        }
                                    }
                                }
                                item {
                                    Text(
                                        importStatus,
                                        color = if (importError) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                item {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Button(
                                            onClick = onImportMangaSources,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("导入漫画 JSON")
                                        }
                                        TextButton(
                                            onClick = onExportMangaSources,
                                            enabled = mangaSources.isNotEmpty()
                                        ) {
                                            Text("导出")
                                        }
                                    }
                                }
                            
                                }
                                BrowseSection.EXTENSIONS -> {
                                    item {
                                        Column(
                                            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text("Mihon 漫画扩展", style = MaterialTheme.typography.titleMedium)
                                            Text(
                                                "选择仓库读取签名索引。APK 通过包名、版本、API 和签名校验后，仍需你确认才会加载。",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                                                TextButton(
                                                    onClick = {
                                                        extensionRepoUrl = MangaCatalogManagement.DEFAULT_INDEX
                                                        extensionCustomRepoExpanded = false
                                                    },
                                                    modifier = Modifier.testTag("extension-repo-keiyoushi"),
                                                    enabled = !extensionCatalogBusy && extensionInstallBusyPackage == null
                                                ) { Text("Keiyoushi") }
                                                TextButton(
                                                    onClick = {
                                                        extensionRepoUrl = MangaCatalogManagement.COPY3000_INDEX
                                                        extensionCustomRepoExpanded = false
                                                    },
                                                    modifier = Modifier.testTag("extension-repo-copy3000"),
                                                    enabled = !extensionCatalogBusy && extensionInstallBusyPackage == null
                                                ) { Text("Copy3000") }
                                                TextButton(
                                                    onClick = {
                                                        extensionRepoUrl = MangaCatalogManagement.COPY20_INDEX
                                                        extensionCustomRepoExpanded = false
                                                    },
                                                    modifier = Modifier.testTag("extension-repo-copy20"),
                                                    enabled = !extensionCatalogBusy && extensionInstallBusyPackage == null
                                                ) { Text("Copy20") }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    "当前仓库：" + when (extensionRepoUrl) {
                                                        MangaCatalogManagement.DEFAULT_INDEX -> "Keiyoushi"
                                                        MangaCatalogManagement.COPY3000_INDEX -> "Copy3000 / 热漫"
                                                        MangaCatalogManagement.COPY20_INDEX -> "CopyManga Copy20"
                                                        else -> "自定义"
                                                    },
                                                    modifier = Modifier.testTag("extension-current-repo"),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                TextButton(
                                                    onClick = { extensionCustomRepoExpanded = !extensionCustomRepoExpanded },
                                                    modifier = Modifier.testTag("extension-catalog-custom-repo-toggle")
                                                ) {
                                                    Text(if (extensionCustomRepoExpanded) "收起自定义" else "自定义仓库")
                                                }
                                            }
                                            if (extensionCustomRepoExpanded) {
                                                OutlinedTextField(
                                                    value = extensionRepoUrl,
                                                    onValueChange = { value: String -> extensionRepoUrl = value },
                                                    modifier = Modifier.fillMaxWidth().testTag("extension-custom-repo-url"),
                                                    label = { Text("仓库索引 URL") },
                                                    supportingText = {
                                                        Text("支持 Protobuf、JSON 及带签名元数据的旧版索引。")
                                                    },
                                                    singleLine = true
                                                )
                                            }
                                            Text(
                                                "GoDa 仅限受控调试模拟器；真机不会加载该扩展代码。",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    item {
                                        Button(
                                            onClick = { loadMihonExtensionCatalog() },
                                            modifier = Modifier.fillMaxWidth().testTag("extension-catalog-load"),
                                            enabled = !extensionCatalogBusy && extensionApkBusyPackage == null &&
                                                extensionInstallBusyPackage == null && extensionRepoUrl.isNotBlank()
                                        ) {
                                            Text(if (extensionCatalogBusy) "正在读取……" else "读取扩展目录")
                                        }
                                        Text(
                                            extensionCatalogStatus,
                                            modifier = Modifier.testTag("extension-catalog-status"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            extensionApkStatus,
                                            modifier = Modifier.testTag("extension-apk-status"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            extensionRuntimeStatus,
                                            modifier = Modifier.testTag("extension-runtime-status"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (extensionCatalog != null) {
                                        item {
                                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                                OutlinedTextField(
                                                    value = extensionCatalogQuery,
                                                    onValueChange = { value: String -> extensionCatalogQuery = value },
                                                    modifier = Modifier.fillMaxWidth().testTag("extension-catalog-query"),
                                                    label = { Text("搜索扩展名称、站点或包名") },
                                                    singleLine = true
                                                )
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column {
                                                        TextButton(
                                                            onClick = { languageMenu = true },
                                                            modifier = Modifier.testTag("extension-catalog-language-filter")
                                                        ) { Text(catalogLanguage.label) }
                                                        DropdownMenu(
                                                            expanded = languageMenu,
                                                            onDismissRequest = { languageMenu = false }
                                                        ) {
                                                            MangaCatalogManagement.Language.entries.forEach { lang ->
                                                                DropdownMenuItem(
                                                                    text = { Text(lang.label) },
                                                                    modifier = Modifier.testTag("extension-language-option-${lang.name.lowercase()}"),
                                                                    onClick = {
                                                                        catalogLanguage = lang
                                                                        languageMenu = false
                                                                    }
                                                                )
                                                            }
                                                        }
                                                    }
                                                    Column {
                                                        TextButton(
                                                            onClick = { installFilterMenu = true },
                                                            modifier = Modifier.testTag("extension-catalog-install-filter")
                                                        ) { Text(catalogInstallFilter.label) }
                                                        DropdownMenu(
                                                            expanded = installFilterMenu,
                                                            onDismissRequest = { installFilterMenu = false }
                                                        ) {
                                                            MangaCatalogManagement.InstallFilter.entries.forEach { filter ->
                                                                DropdownMenuItem(
                                                                    text = { Text(filter.label) },
                                                                    modifier = Modifier.testTag("extension-install-filter-option-${filter.name.lowercase()}"),
                                                                    onClick = {
                                                                        catalogInstallFilter = filter
                                                                        installFilterMenu = false
                                                                    }
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                Text(
                                                    "显示 " + visibleExtensions.size + " / " +
                                                        extensionCatalog!!.entries.count { !it.isNovel } + " 个漫画扩展",
                                                    modifier = Modifier.testTag("extension-catalog-count"),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    items(visibleExtensions, key = { "catalog:" + it.packageName }) { extension ->
                                        Card(modifier = Modifier.fillMaxWidth().testTag("extension-catalog-item-${extension.packageName}")) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(extension.name, style = MaterialTheme.typography.titleSmall)
                                                val installedVersion = installedExtensions.firstOrNull { it.pkgName == extension.packageName }?.versionCode
                                                if (installedVersion != null) {
                                                    Text(
                                                        if (extension.versionCode > installedVersion) "有更新"
                                                        else if (extension.versionCode < installedVersion) "目录版本较旧"
                                                        else "已安装当前版本",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                }
                                                Text(
                                                    (if (extension.isNovel) "小说扩展" else "漫画扩展") +
                                                        " · " + extension.language + " · " + extension.versionName,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                Text(extension.packageName, style = MaterialTheme.typography.labelSmall)
                                                if (extension.sourceNames.isNotEmpty()) {
                                                    Text(
                                                        "站点：" + extension.sourceNames.take(3).joinToString("、") +
                                                            if (extension.sourceNames.size > 3) " 等 " +
                                                                extension.sourceNames.size + " 个" else "",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        maxLines = 1
                                                    )
                                                }
                                                Text(
                                                    "API " + extension.extensionLib +
                                                        " · " + when (extension.contentWarning) {
                                                            3 -> "18+"
                                                            2 -> "混合内容"
                                                            1 -> "安全内容"
                                                            else -> "内容等级未知"
                                                        },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                if (extension.isNovel) {
                                                    Text(
                                                        "当前版本仅接入漫画扩展；小说扩展暂不安装。",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                } else {
                                                    Button(
                                                        onClick = { prepareMihonExtensionApk(extension) },
                                                        modifier = Modifier.testTag("extension-download-${extension.packageName}"),
                                                        enabled = !extensionStartupBusy && !extensionCatalogBusy &&
                                                            extensionApkBusyPackage == null && extensionInstallBusyPackage == null &&
                                                            !mangaBusy &&
                                                            !extensionCatalog?.signingFingerprint.isNullOrBlank() &&
                                                            (installedVersion == null || extension.versionCode >= installedVersion)
                                                    ) {
                                                        Text(
                                                            if (extensionApkBusyPackage == extension.packageName) {
                                                                "正在下载并校验……"
                                                            } else {
                                                                "下载并校验 APK"
                                                            }
                                                        )
                                                    }
                                                    val prepared = preparedMihonApks[extension.packageName]
                                                    if (prepared != null) {
                                                        Text(
                                                            "APK 已通过包名、版本、扩展 API 与仓库签名校验。",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                        Text(
                                                            "下一步会在本应用进程内运行第三方扩展代码，请确认来源可信后再继续。",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.error
                                                        )
                                                        Button(
                                                            onClick = { pendingMihonInstall = extension },
                                                            modifier = Modifier.testTag("extension-install-${extension.packageName}"),
                                                            enabled = !extensionStartupBusy && !extensionCatalogBusy &&
                                                                extensionInstallBusyPackage == null && extensionApkBusyPackage == null &&
                                                                !mangaBusy
                                                        ) {
                                                            Text(
                                                                if (extensionInstallBusyPackage == extension.packageName) {
                                                                    "正在安装并加载……"
                                                                } else {
                                                                    "确认安装并加载漫画来源"
                                                                }
                                                            )
                                                        }
                                                    }
                                                }
                                                if (extensionCatalog?.signingFingerprint.isNullOrBlank()) {
                                                    Text(
                                                        "仓库未提供签名指纹，已禁用 APK 下载校验",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    item {
                                        SectionCard("已安装扩展", "本机私有 APK 共 ${installedExtensions.size} 个；卸载不依赖网络目录。")
                                    }
                                    items(installedExtensions, key = { "installed:" + it.pkgName }) { installed ->
                                        Card(modifier = Modifier.fillMaxWidth().testTag("installed-extension-${installed.pkgName}")) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(installed.appName + " · " + installed.versionName)
                                                Text(installed.pkgName, style = MaterialTheme.typography.bodySmall)
                                                TextButton(
                                                    modifier = Modifier.testTag("uninstall-extension-${installed.pkgName}"),
                                                    onClick = { uninstallCandidate = installed },
                                                    enabled = !extensionStartupBusy && !extensionCatalogBusy && !mangaBusy &&
                                                        extensionInstallBusyPackage == null && extensionApkBusyPackage == null
                                                ) { Text("卸载") }
                                            }
                                        }
                                    }
                                }
                                BrowseSection.SOURCES -> {
                                item {
                                    SectionCard(
                                        title = "社区轻小说书源目录",
                                        detail = "从上游仓库按名称获取单条来源；不复制进 APK。导入后默认停用。当前引擎支持静态 GET/POST + CSS/JSONPath 子集；不执行 JavaScript、XPath、WebView、动态登录或反爬流程。"
                                    )
                                    if (importStatus.isNotBlank()) Text(importStatus,
                                        color = if (importError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall)
                                }
                                items(RemoteNovelSourceCatalog.entries, key = { "remote-novel:" + it.id }) { preset ->
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(preset.name, style = MaterialTheme.typography.titleMedium)
                                            Text(preset.site + " · " + preset.sourceRepository, style = MaterialTheme.typography.bodySmall)
                                            Text(preset.accessNote, style = MaterialTheme.typography.bodySmall)
                                            Text(preset.compatibilityNote, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                            TextButton(onClick = { onImportRemoteNovelSource(preset) }, enabled = !busy && !libraryBusy && !mangaBusy) {
                                                Text("联网获取此书源（默认停用）")
                                            }
                                        }
                                    }
                                }
                                item {
                                    SectionCard("手动导入与导出", "也可以继续使用本地 Legado JSON 文件；未知字段会保留。")
                                }
                                item {
                                    SectionCard(
                                        title = "小说来源 · Legado",
                                        detail = "小说源 " + novelSources.size + " 条；原生漫画源 " +
                                            mangaSources.size + " 条；另有 " + pendingSources.size +
                                            " 条待分类来源。两类来源独立导入、独立验收，导入后默认停用。"
                                    )
                                }
                                item {
                                    Button(
                                        onClick = onImportNovelSources,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("导入 Legado JSON 书源")
                                    }
                                }
                                item {
                                    Button(
                                        onClick = onExportNovelSources,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("导出小说来源")
                                    }
                                }
                                item {
                                    SectionCard("原生漫画源", "自定义 JSON/CSS 规则与内置专用引擎分别管理；来源导入后默认停用。")
                                    Button(onClick = { openNativeEditor(null) }, enabled = !mangaBusy && !editorBusy) { Text("新建漫画源") }
                                    Row {
                                        TextButton(onClick = onImportMangaSources) { Text("导入漫画 JSON") }
                                        TextButton(onClick = onExportMangaSources, enabled = sources.any { it.classification == "MANGA_NATIVE_JSON" }) { Text("导出原生漫画源") }
                                    }
                                }
                                item {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TextButton(
                                            onClick = { mangaAcceptanceExpanded = !mangaAcceptanceExpanded },
                                            modifier = Modifier.testTag("manga-acceptance-tools-toggle"),
                                            enabled = !mangaBusy && !extensionStartupBusy
                                        ) {
                                            Text(if (mangaAcceptanceExpanded) "收起漫画来源验收" else "漫画来源验收工具")
                                        }
                                        if (mangaAcceptanceExpanded) {
                                            SectionCard(
                                                "逐源完整验收",
                                                "选择一个来源，输入准确作品名和章节名。只验证你指定的内容，不会自动替换作品或章节。验收会检查搜索、详情、目录、连续三页及图片解码。"
                                            )
                                            if (mangaSources.isEmpty()) {
                                                Text("当前没有可用的漫画来源。请先加载原生漫画源或 Mihon 扩展。",
                                                    style = MaterialTheme.typography.bodySmall)
                                            } else {
                                                TextButton(
                                                    onClick = { mangaAcceptanceSourceMenuExpanded = true },
                                                    modifier = Modifier.testTag("manga-acceptance-source-selector")
                                                ) {
                                                    Text(selectedMangaSource?.name ?: "选择漫画来源")
                                                }
                                                DropdownMenu(
                                                    expanded = mangaAcceptanceSourceMenuExpanded,
                                                    onDismissRequest = { mangaAcceptanceSourceMenuExpanded = false }
                                                ) {
                                                    mangaSources.forEach { source ->
                                                        DropdownMenuItem(
                                                            text = { Text(source.name) },
                                                            onClick = {
                                                                selectedMangaSourceId = source.id
                                                                mangaAcceptanceSourceMenuExpanded = false
                                                            }
                                                        )
                                                    }
                                                }
                                                OutlinedTextField(
                                                    value = mangaAcceptanceKeyword,
                                                    onValueChange = { mangaAcceptanceKeyword = it },
                                                    label = { Text("搜索关键词") },
                                                    modifier = Modifier.fillMaxWidth().testTag("manga-acceptance-keyword"),
                                                    enabled = !mangaBusy,
                                                    singleLine = true
                                                )
                                                OutlinedTextField(
                                                    value = acceptanceTitle,
                                                    onValueChange = { acceptanceTitle = it },
                                                    label = { Text("作品准确名称") },
                                                    modifier = Modifier.fillMaxWidth().testTag("manga-acceptance-title"),
                                                    enabled = !mangaBusy,
                                                    singleLine = true
                                                )
                                                OutlinedTextField(
                                                    value = acceptanceChapter,
                                                    onValueChange = { acceptanceChapter = it },
                                                    label = { Text("章节准确名称") },
                                                    modifier = Modifier.fillMaxWidth().testTag("manga-acceptance-chapter"),
                                                    enabled = !mangaBusy,
                                                    singleLine = true
                                                )
                                                Button(
                                                    onClick = { selectedMangaSource?.let(::runMangaAcceptance) },
                                                    modifier = Modifier.testTag("manga-acceptance-submit"),
                                                    enabled = !mangaBusy && !extensionStartupBusy &&
                                                        extensionInstallBusyPackage == null &&
                                                        mangaAcceptanceKeyword.isNotBlank() &&
                                                        acceptanceTitle.isNotBlank() && acceptanceChapter.isNotBlank() &&
                                                        selectedMangaSource != null
                                                ) {
                                                    Text(if (mangaBusy) "正在验收……" else "执行五级验收（连续三页）")
                                                }
                                                if (mangaStatusMessage.isNotBlank()) {
                                                    Text(mangaStatusMessage, style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                                }
                                                selectedMangaSource?.let { source ->
                                                    MangaAcceptanceReport.decode(source.mangaAcceptanceJson)?.let { report ->
                                                        Text(
                                                            if (report.passed) "最近验收：通过" else
                                                                "最近验收：未通过 · " +
                                                                    mangaAcceptanceStageLabel(report.failedStage.orEmpty()) + " / " +
                                                                    mangaAcceptanceFailureLabel(report.failureCode.orEmpty()),
                                                            modifier = Modifier.testTag("manga-acceptance-report-status")
                                                        )
                                                        Text("作品：" + report.title + " · " + report.chapter,
                                                            style = MaterialTheme.typography.bodySmall)
                                                        Text(
                                                            "已完成：" + report.passedStages.joinToString(" → ") {
                                                                mangaAcceptanceStageLabel(it)
                                                            },
                                                            style = MaterialTheme.typography.bodySmall
                                                        )
                                                        Text("搜索 ${report.searchCount} 条 · 章节 ${report.chapterCount} 条 · 页面 ${report.pageCount} 张",
                                                            style = MaterialTheme.typography.bodySmall)
                                                        report.pages.forEach { page ->
                                                            Text(
                                                                "第 ${page.index + 1} 页 · ${page.width}×${page.height} · ${page.bytes} B · SHA-256 ${page.sha256.take(16)}…",
                                                                style = MaterialTheme.typography.bodySmall
                                                            )
                                                        }
                                                        Text(
                                                            java.text.DateFormat.getDateTimeInstance().format(
                                                                java.util.Date(report.checkedAtEpochMs)
                                                            ),
                                                            style = MaterialTheme.typography.bodySmall
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                items(sources, key = { it.id }) { source ->
                                    Card(modifier = Modifier.fillMaxWidth().testTag("novel-source-${source.id}")) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(source.name, style = MaterialTheme.typography.titleMedium)
                                            if (source.classification == "MANGA_NATIVE_JSON" &&
                                                source.ruleCompatibility == "GODA_NATIVE_V1") {
                                                Text(
                                                    "内置 GoDa 专用 API 引擎 · 原生解析，不运行扩展 APK",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else if (source.classification == "MANGA_NATIVE_JSON" &&
                                                source.ruleCompatibility == "SHENSHI_NATIVE_V1") {
                                                Text(
                                                    "绅士漫画专用原生 HTML 引擎 · 不运行第三方扩展 APK",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else if (source.classification == "MANGA_NATIVE_JSON" &&
                                                source.ruleCompatibility == "COPY_API_NATIVE_V1") {
                                                Text(
                                                    "拷贝漫画专用原生 API 引擎 · 不运行第三方扩展 APK",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else if (source.classification == "MANGA_NATIVE_JSON" &&
                                                source.ruleCompatibility == "RELA_API_NATIVE_V1") {
                                                Text(
                                                    "热辣漫画专用原生 API 引擎 · 不运行第三方扩展 APK",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            } else if (source.classification == "MANGA_NATIVE_JSON") {
                                                TextButton(onClick = { openNativeEditor(source) }, enabled = !mangaBusy && !editorBusy) { Text("编辑 JSON 规则") }
                                            }
                                            Text(
                                                source.sourceUrl,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Text(
                                                "类型：" + sourceClassificationLabel(source.classification) +
                                                    " · 引擎：" + sourceCompatibilityLabel(source.ruleCompatibility) +
                                                    " · 状态：" + sourceVerificationLabel(source.verificationState),
                                                modifier = Modifier.testTag("source-status-${source.id}"),
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                if (source.classification == "NOVEL_LEGADO") {
                                                    TextButton(
                                                        onClick = { runSourceTest(source) },
                                                        modifier = Modifier.testTag("novel-source-test-${source.id}"),
                                                        enabled = !busy
                                                    ) {
                                                        Text("测试连接")
                                                    }
                                                    TextButton(
                                                        onClick = {
                                                            selectedSourceId = source.id
                                                            browseSection = BrowseSection.NOVELS
                                                            selectedTab = AppTab.Browse
                                                        },
                                                        modifier = Modifier.testTag("novel-source-use-${source.id}"),
                                                        enabled = !busy && source.enabled && source.verificationState == "CONTENT_PASSED"
                                                    ) {
                                                        Text("用于搜索")
                                                    }
                                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Text("启用")
                                                        Switch(
                                                            checked = source.enabled,
                                                            onCheckedChange = { checked ->
                                                                scope.launch {
                                                                    val changed = withContext(Dispatchers.IO) {
                                                                        database.sourceDao().setEnabled(source.id, checked)
                                                                    }
                                                                    statusMessage = if (checked && changed == 0) {
                                                                        "需要先完成搜索、目录和正文验证，才能启用来源"
                                                                    } else {
                                                                        if (checked) "来源已启用" else "来源已停用"
                                                                    }
                                                                }
                                                            },
                                                            enabled = !busy && (source.enabled || source.verificationState == "CONTENT_PASSED"),
                                                            modifier = Modifier.testTag("novel-source-enabled-${source.id}")
                                                        )
                                                    }
                                                } else if (source.classification == "MANGA_MIHO_APK" &&
                                                    source.id !in loadedMihonSourceIds) {
                                                    Text(
                                                        "扩展未加载或版本已变更；保留历史记录，不能启用",
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                } else if (source.classification == "MANGA_NATIVE_JSON" ||
                                                    source.classification == "MANGA_MIHO_APK") {
                                                    TextButton(
                                                        onClick = {
                                                            selectedMangaSourceId = source.id
                                                            acceptanceTitle = ""
                                                            acceptanceChapter = ""
                                                            clearMangaReadingState()
                                                            browseSection = BrowseSection.MANGA
                                                            selectedTab = AppTab.Browse
                                                        },
                                                        enabled = !mangaBusy && extensionInstallBusyPackage == null && !extensionStartupBusy
                                                    ) {
                                                        Text("用于漫画搜索")
                                                    }
                                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                        Text("启用")
                                                        Switch(
                                                            checked = source.enabled,
                                                            onCheckedChange = { checked ->
                                                                scope.launch {
                                                                    val changed = withContext(Dispatchers.IO) {
                                                                        database.sourceDao().setEnabled(source.id, checked)
                                                                    }
                                                                    statusMessage = if (checked && changed == 0) {
                                                                        "需要先通过五级验收及连续三页图片解码，才能启用来源"
                                                                    } else {
                                                                        if (checked) "漫画来源已启用" else "漫画来源已停用"
                                                                    }
                                                                }
                                                            },
                                                            enabled = !busy && !mangaBusy && extensionInstallBusyPackage == null
                                                        )
                                                    }
                                                } else {
                                                    Text(
                                                        "暂不自动识别此类型；原始配置已保留",
                                                        style = MaterialTheme.typography.bodySmall
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                item {
                                    Text(
                                        importStatus,
                                        color = if (importError) MaterialTheme.colorScheme.error
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                if (statusMessage.isNotBlank()) {
                                    item { Text(statusMessage, color = MaterialTheme.colorScheme.primary) }
                                }
                                item {
                                    SectionCard(
                                        title = "漫画来源管理",
                                        detail = "当前加载 " + mangaSources.size + " 条漫画来源；未加载的 Mihon 历史记录仍保留。漫画搜索和图片验收位于「发现 > 漫画」。"
                                    )
                                    TextButton(onClick = {
                                    browseSection = BrowseSection.MANGA
                                    selectedTab = AppTab.Browse
                                }) {
                                        Text("打开漫画分区")
                                    }
                                }
                            
                                }
                            }
                        }

                        

                        

                        AppTab.More -> {
                            item {
                                TextButton(
                                    onClick = { selectedTab = AppTab.History },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("阅读历史") }
                            }
                            item {
                                SectionCard(
                                    title = "离线章节",
                                    detail = "已保存 ${offlineStorageSnapshot.chapters.size} 章；管理漫画章节离线副本和本地占用空间。"
                                )
                                TextButton(
                                    onClick = {
                                        browseSection = BrowseSection.MANGA
                                        offlineManagerExpanded = true
                                        refreshOfflineStorage()
                                        selectedTab = AppTab.Browse
                                    }
                                ) { Text("管理离线章节") }
                            }
                            item {
                                SectionCard(
                                    title = "完整备份 v1",
                                    detail = "包括小说、待审核来源与原生漫画来源定义、统一书架、收藏、分类、阅读进度和漫画阅读模式。恢复采用合并策略，不覆盖现有记录；恢复的来源全部停用并清除旧验收信任。"
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = onExportFullBackup, modifier = Modifier.weight(1f)) { Text("导出完整备份") }
                                    TextButton(onClick = onImportFullBackup) { Text("合并恢复") }
                                }
                                Text("不包含 Mihon 扩展 APK、扩展私有运行目录及图片缓存；恢复后需要重新下载扩展并重新验收来源。",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (importStatus.isNotBlank()) Text(importStatus,
                                    color = if (importError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall)
                            }
                            item {
                                SectionCard(
                                    title = "规则安全",
                                    detail = "首版仅执行 HTTP GET 与 CSS 选择器；不会执行导入书源中的 JavaScript。"
                                )
                            }
                            item {
                                SectionCard(
                                    title = "兼容性边界",
                                    detail = "POST、XPath、JSONPath、JavaScript、反爬验证和复杂分页暂未支持；不兼容时会明确报错，不会假装成功。"
                                )
                            }
                        
                        }
                    }

                    item { Spacer(modifier = Modifier.height(16.dp)) }
                }
            }
        }
    }
}

@Composable
private fun TsubakiTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}

private fun sourceClassificationLabel(value: String): String = when (value) {
    "NOVEL_LEGADO" -> "小说书源"
    "MANGA_NATIVE_JSON" -> "原生漫画源"
    "MANGA_MIHO_APK" -> "Mihon 扩展"
    "PENDING_REVIEW" -> "待分类来源"
    else -> "其他来源"
}

private fun sourceCompatibilityLabel(value: String): String = when (value) {
    "BASIC_CSS_GET" -> "基础 CSS / GET"
    "GODA_NATIVE_V1" -> "GoDa 原生 API"
    "DUMANWU_NATIVE_V1" -> "读漫屋原生 HTML"
    "COPY_API_NATIVE_V1" -> "拷贝漫画原生 API"
    "RELA_API_NATIVE_V1" -> "热辣漫画原生 API"
    "SHENSHI_NATIVE_V1" -> "绅士漫画原生 HTML"
    "UNKNOWN", "" -> "未识别"
    else -> "其他兼容模式"
}

private fun sourceVerificationLabel(value: String): String = when (value) {
    "NOT_TESTED" -> "尚未测试"
    "CONNECTIVITY_PASSED" -> "连接通过，内容未验证"
    "IMPORTED_UNVERIFIED" -> "待完整验收"
    "NEEDS_CONFIGURATION" -> "需要配置"
    "SEARCH_PASSED" -> "搜索通过，正文未验证"
    "CONTENT_PASSED" -> "正文验证通过"
    "IMAGE_PIPELINE_PASSED" -> "图片链路通过，待完整验收"
    "MANGA_ACCEPTANCE_PASSED" -> "漫画五级验收通过"
    "MANGA_ACCEPTANCE_FAILED" -> "漫画验收未通过"
    "EXTENSION_UNAVAILABLE" -> "扩展不可用"
    "LEGACY_PREVIEW_ONLY" -> "历史预览，仅供查看"
    "FAILED" -> "测试失败"
    else -> "其他状态"
}

private fun mangaAcceptanceStageLabel(value: String): String = when (value) {
    "SEARCH" -> "搜索"
    "DETAIL" -> "作品详情"
    "CHAPTER" -> "章节目录"
    "PAGES" -> "连续页面"
    "IMAGES" -> "图片下载与解码"
    else -> "未知阶段"
}

private fun mangaAcceptanceFailureLabel(value: String): String = when (value) {
    "TITLE_NOT_FOUND" -> "未找到指定作品"
    "AMBIGUOUS_TITLE" -> "作品名称匹配不唯一"
    "INVALID_DETAIL" -> "作品详情无效"
    "CHAPTER_NOT_FOUND" -> "未找到指定章节"
    "AMBIGUOUS_CHAPTER" -> "章节名称匹配不唯一"
    "LESS_THAN_THREE_PAGES" -> "连续页面不足三张"
    "NONCONSECUTIVE_PAGES" -> "页面不连续"
    "DUPLICATE_PAGE_URL" -> "页面地址重复"
    "IMAGE_SIZE" -> "图片大小异常"
    "DUPLICATE_IMAGE_BYTES" -> "图片内容重复"
    "IMPLAUSIBLE_IMAGE_DIMENSIONS" -> "图片尺寸异常"
    "TIMEOUT" -> "网络超时"
    "DNS" -> "域名解析失败"
    "TLS" -> "TLS 连接失败"
    "IO_OR_HTTP" -> "网络或 HTTP 请求失败"
    "INVALID_DATA_OR_CONFIGURATION" -> "数据或配置无效"
    "UNSUPPORTED" -> "来源暂不支持该操作"
    "ENGINE_ERROR" -> "引擎执行失败"
    else -> "其他错误"
}

@Composable
private fun BrowseSectionNavigation(
    selected: BrowseSection,
    onSelected: (BrowseSection) -> Unit
) {
    TabRow(
        selectedTabIndex = BrowseSection.entries.indexOf(selected).coerceAtLeast(0),
        modifier = Modifier.fillMaxWidth().testTag("browse-section-tabs")
    ) {
        BrowseSection.entries.forEach { section ->
            Tab(
                selected = selected == section,
                onClick = { onSelected(section) },
                text = { Text(section.title) },
                modifier = Modifier.testTag("browse-section-${section.name.lowercase()}")
            )
        }
    }
}

@Composable
private fun SectionCard(title: String, detail: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Text(
            detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
