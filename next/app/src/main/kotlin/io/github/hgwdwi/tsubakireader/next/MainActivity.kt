package io.github.hgwdwi.tsubakireader.next

import android.os.Bundle
import io.github.hgwdwi.tsubakireader.next.backup.ReaderBackupManager
import io.github.hgwdwi.tsubakireader.next.data.LibraryWork
import io.github.hgwdwi.tsubakireader.next.data.LibraryFilter
import io.github.hgwdwi.tsubakireader.next.data.LibrarySort
import io.github.hgwdwi.tsubakireader.next.data.LibraryControls
import io.github.hgwdwi.tsubakireader.next.data.LibraryWorkCard
import io.github.hgwdwi.tsubakireader.next.data.filterLibrary
import io.github.hgwdwi.tsubakireader.next.data.chapterFingerprint
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderScreen
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderSession
import io.github.hgwdwi.tsubakireader.next.reader.MangaReaderStore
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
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
import io.github.hgwdwi.tsubakireader.next.source.PreparedMihonExtensionApk
import io.github.hgwdwi.tsubakireader.next.source.MangaSourcePackExporter
import io.github.hgwdwi.tsubakireader.next.source.MangaSourcePackImporter
import io.github.hgwdwi.tsubakireader.next.source.MangaChapter
import io.github.hgwdwi.tsubakireader.next.source.MangaDetail
import io.github.hgwdwi.tsubakireader.next.source.MangaPageRef
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchHit
import io.github.hgwdwi.tsubakireader.next.source.MangaSearchRequest
import io.github.hgwdwi.tsubakireader.next.source.MihonExtensionCatalogClient
import io.github.hgwdwi.tsubakireader.next.source.MihonExtensionCatalogSnapshot
import io.github.hgwdwi.tsubakireader.next.source.MihonExtensionApkPreparer
import io.github.hgwdwi.tsubakireader.next.source.AndroidPackageManagerMihonApkInspector
import io.github.hgwdwi.tsubakireader.next.source.NovelChapter
import io.github.hgwdwi.tsubakireader.next.source.NovelDetail
import io.github.hgwdwi.tsubakireader.next.source.NovelSearchHit
import io.github.hgwdwi.tsubakireader.next.source.NovelSearchRequest
import io.github.hgwdwi.tsubakireader.next.source.NovelContent
import io.github.hgwdwi.tsubakireader.next.source.LocalMangaBook
import io.github.hgwdwi.tsubakireader.next.source.LocalMangaBookEngine
import io.github.hgwdwi.tsubakireader.next.source.LocalMangaImportRepository
import io.github.hgwdwi.tsubakireader.next.source.LocalMangaBackupManager
import io.github.hgwdwi.tsubakireader.next.source.SourceDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val importStatus = mutableStateOf("尚未导入来源")
    private val importError = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val database = ReaderDatabase.get(applicationContext)
        val novelEngine = LegadoNovelSourceEngine()
        val mangaEngine = MangaCssSourceEngine()
        val extensionCatalogClient = MihonExtensionCatalogClient()
        val extensionApkPreparer = MihonExtensionApkPreparer(
            cacheDir = cacheDir,
            inspector = AndroidPackageManagerMihonApkInspector(packageManager)
        )
        val mihonExtensionRuntime = MihonExtensionRuntime(applicationContext)
        val mihonMangaEngine = MihonMangaSourceEngine()
        val remoteNovelSourceImporter = RemoteNovelSourceImporter()
        val localMangaRepository = LocalMangaImportRepository(applicationContext)
        val localMangaBooksState = mutableStateOf(localMangaRepository.list())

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

            val localMangaArchivePicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        importStatus.value = "正在导入本地漫画文件……"
                        importError.value = false
                        runCatching {
                            withContext(Dispatchers.IO) {
                                localMangaRepository.importArchive(uri, contentResolver)
                            }
                        }.onSuccess { book ->
                            localMangaBooksState.value = localMangaRepository.list()
                            importStatus.value = "本地漫画已导入：" + book.title + " · " + book.kind +
                                " · " + book.pageCount + " 页；文件已复制到应用私有目录。"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "本地漫画导入失败"
                        }
                    }
                }
            }

            val localMangaFolderPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocumentTree()
            ) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        importStatus.value = "正在扫描并导入图片目录……"
                        importError.value = false
                        runCatching {
                            withContext(Dispatchers.IO) {
                                localMangaRepository.importImageTree(uri, contentResolver, applicationContext)
                            }
                        }.onSuccess { book ->
                            localMangaBooksState.value = localMangaRepository.list()
                            importStatus.value = "图片目录已导入：" + book.title + " · " +
                                book.pageCount + " 页；文件已复制到应用私有目录。"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "图片目录导入失败"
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
                                ReaderBackupManager.encode(
                                    database.sourceDao().getAll(),
                                    database.libraryDao().getAllOnce(),
                                    MangaReaderStore(applicationContext).mode()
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
                                val payload = contentResolver.openInputStream(uri)?.use {
                                    ReaderBackupManager.decode(it)
                                } ?: error("无法打开完整备份文件")
                                val data = ReaderBackupManager.mergeData(payload)
                                val report = database.mergeBackup(data.sources, data.library)
                                data to report
                            }
                        }.onSuccess { result ->
                            MangaReaderStore(applicationContext).saveMode(result.first.mangaReadingMode)
                            importStatus.value = "恢复完成：新增来源 " + result.second.sourcesAdded +
                                " 条、书架作品 " + result.second.worksAdded +
                                " 条；已有记录保留，恢复来源全部停用并需重新验收"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "完整备份恢复失败"
                        }
                    }
                }
            }

            val localMangaBackupExporter = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.CreateDocument("application/zip")
            ) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        importStatus.value = "正在流式导出本地漫画内容……"
                        importError.value = false
                        runCatching {
                            withContext(Dispatchers.IO) {
                                contentResolver.openOutputStream(uri)?.use { output ->
                                    LocalMangaBackupManager.export(localMangaRepository, output)
                                } ?: error("无法创建本地漫画 ZIP 备份文件")
                            }
                        }.onSuccess { report ->
                            importStatus.value = "本地漫画备份已导出：" + report.books + " 本、" +
                                report.pages + " 页、" + report.files + " 个文件、" +
                                report.bytes + " 字节；文件 SHA-256 已写入清单。"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "本地漫画备份导出失败"
                        }
                    }
                }
            }

            val localMangaBackupPicker = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    lifecycleScope.launch {
                        importStatus.value = "正在校验并恢复本地漫画 ZIP……"
                        importError.value = false
                        runCatching {
                            withContext(Dispatchers.IO) {
                                contentResolver.openInputStream(uri)?.use { input ->
                                    LocalMangaBackupManager.restore(localMangaRepository, input)
                                } ?: error("无法打开本地漫画 ZIP 备份文件")
                            }
                        }.onSuccess { report ->
                            localMangaBooksState.value = localMangaRepository.list()
                            importStatus.value = "本地漫画恢复完成：新增 " + report.booksImported +
                                " 本、跳过重复 " + report.booksSkipped + " 本、恢复 " +
                                report.pagesImported + " 页；校验 " + report.filesVerified +
                                " 个文件，写入 " + report.bytesImported + " 字节。"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "本地漫画备份恢复失败"
                        }
                    }
                }
            }

            TsubakiNextApp(
                database = database,
                novelEngine = novelEngine,
                mangaEngine = mangaEngine,
                extensionCatalogClient = extensionCatalogClient,
                extensionApkPreparer = extensionApkPreparer,
                mihonExtensionRuntime = mihonExtensionRuntime,
                mihonMangaEngine = mihonMangaEngine,
                localMangaRepository = localMangaRepository,
                localMangaBooks = localMangaBooksState.value,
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
                onImportLocalMangaArchive = {
                    localMangaArchivePicker.launch(arrayOf("*/*"))
                },
                onImportLocalMangaFolder = {
                    localMangaFolderPicker.launch(null)
                },
                onDeleteLocalMangaBook = { id ->
                    lifecycleScope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) { localMangaRepository.delete(id) }
                        }.onSuccess {
                            localMangaBooksState.value = localMangaRepository.list()
                            importStatus.value = "已删除本地漫画文件"
                            importError.value = false
                        }.onFailure { error ->
                            importStatus.value = error.message ?: "删除本地漫画失败"
                            importError.value = true
                        }
                    }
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
                onImportFullBackup = { fullBackupPicker.launch(arrayOf("application/json", "text/plain", "*/*")) },
                onExportLocalMangaBackup = {
                    localMangaBackupExporter.launch("tsubaki-local-manga-content-v1.zip")
                },
                onImportLocalMangaBackup = {
                    localMangaBackupPicker.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
                }
            )
        }
    }
}

private enum class AppTab(val title: String, val glyph: String) {
    Library("书架", "书"),
    Discover("发现", "搜"),
    Manga("漫画", "漫"),
    Sources("来源", "源"),
    Settings("设置", "设")
}

@Composable
private fun TsubakiNextApp(
    database: ReaderDatabase,
    novelEngine: LegadoNovelSourceEngine,
    mangaEngine: MangaCssSourceEngine,
    extensionCatalogClient: MihonExtensionCatalogClient,
    extensionApkPreparer: MihonExtensionApkPreparer,
    mihonExtensionRuntime: MihonExtensionRuntime,
    mihonMangaEngine: MihonMangaSourceEngine,
    localMangaRepository: LocalMangaImportRepository,
    localMangaBooks: List<LocalMangaBook>,
    importStatus: String,
    importError: Boolean,
    onImportNovelSources: () -> Unit,
    onExportNovelSources: () -> Unit,
    onImportMangaSources: () -> Unit,
    onImportLocalMangaArchive: () -> Unit,
    onImportLocalMangaFolder: () -> Unit,
    onDeleteLocalMangaBook: (String) -> Unit,
    onExportMangaSources: () -> Unit,
    onImportRemoteNovelSource: (RemoteNovelSourcePreset) -> Unit,
    onExportFullBackup: () -> Unit,
    onImportFullBackup: () -> Unit,
    onExportLocalMangaBackup: () -> Unit,
    onImportLocalMangaBackup: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(AppTab.Library) }
    val sources by database.sourceDao().observeAll().collectAsState(initial = emptyList())
    val library by database.libraryDao().observeAll().collectAsState(initial = emptyList())
    var libraryQuery by remember { mutableStateOf("") }
    var libraryFilter by remember { mutableStateOf(LibraryFilter.ALL) }
    var librarySort by remember { mutableStateOf(LibrarySort.RECENT) }
    var libraryCategory by remember { mutableStateOf<String?>(null) }
    var libraryBusy by remember { mutableStateOf(false) }
    var libraryMessage by remember { mutableStateOf("") }
    var novelWork by remember { mutableStateOf<LibraryWork?>(null) }
    var mangaWork by remember { mutableStateOf<LibraryWork?>(null) }
    var mangaResumePage by remember { mutableStateOf<Int?>(null) }
    val novelSources = remember(sources) { sources.filter { it.classification == "NOVEL_LEGADO" } }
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
    val selectedSource = novelSources.firstOrNull { it.id == selectedSourceId }
        ?: novelSources.firstOrNull { it.ruleCompatibility == "BASIC_CSS_GET" }
        ?: novelSources.firstOrNull()
    var sourceMenuExpanded by remember { mutableStateOf(false) }
    var keyword by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf(emptyList<NovelSearchHit>()) }
    var selectedDetail by remember { mutableStateOf<NovelDetail?>(null) }
    var chapters by remember { mutableStateOf(emptyList<NovelChapter>()) }
    var currentChapter by remember { mutableStateOf<NovelChapter?>(null) }
    var readingContent by remember { mutableStateOf<NovelContent?>(null) }

    var selectedMangaSourceId by remember { mutableStateOf("") }
    val selectedMangaSource = mangaSources.firstOrNull { it.id == selectedMangaSourceId }
        ?: mangaSources.firstOrNull()
    var mangaSourceMenuExpanded by remember { mutableStateOf(false) }
    var mangaKeyword by remember { mutableStateOf("") }
    var acceptanceTitle by remember { mutableStateOf("") }
    var acceptanceChapter by remember { mutableStateOf("") }
    var mangaBusy by remember { mutableStateOf(false) }
    var mangaStatusMessage by remember { mutableStateOf("") }
    var mangaSearchResults by remember { mutableStateOf(emptyList<MangaSearchHit>()) }
    var selectedMangaDetail by remember { mutableStateOf<MangaDetail?>(null) }
    var mangaChapters by remember { mutableStateOf(emptyList<MangaChapter>()) }
    var mangaPages by remember { mutableStateOf(emptyList<MangaPageRef>()) }
    var mangaPreviewBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var mangaReaderSession by remember { mutableStateOf<MangaReaderSession?>(null) }

    var extensionRepoUrl by remember { mutableStateOf(MangaCatalogManagement.DEFAULT_INDEX) }
    var extensionCatalog by remember { mutableStateOf<MihonExtensionCatalogSnapshot?>(null) }
    var extensionCatalogQuery by remember { mutableStateOf<String>("") }
    var extensionCatalogBusy by remember { mutableStateOf(false) }
    var extensionCatalogStatus by remember { mutableStateOf("尚未加载 Mihon 扩展仓库") }
    var extensionApkBusyPackage by remember { mutableStateOf<String?>(null) }
    var extensionApkStatus by remember { mutableStateOf("尚未下载或验证扩展 APK") }
    var preparedMihonApks by remember { mutableStateOf<Map<String, PreparedMihonExtensionApk>>(emptyMap()) }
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

    fun mangaEngineFor(source: SourceRecordEntity): MangaSourceEngine =
        if (source.classification == "MANGA_MIHO_APK") mihonMangaEngine else mangaEngine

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
            extensionCatalogStatus = "正在读取 Mihon / Keiyoushi 扩展索引……"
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
        val query = mangaKeyword.trim()
        val title = acceptanceTitle.trim()
        val chapter = acceptanceChapter.trim()
        if (listOf(query, title, chapter).any { it.isBlank() || it.length > 256 }) return
        mangaBusy = true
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
            finally { mangaBusy = false }
        }
    }

    fun runMangaSearch(source: SourceRecordEntity) {
        scope.launch {
            mangaBusy = true
            mangaStatusMessage = "正在搜索漫画……"
            mangaSearchResults = emptyList()
            selectedMangaDetail = null
            mangaChapters = emptyList()
            mangaPages = emptyList()
            mangaPreviewBitmap = null
            runCatching {
                withContext(Dispatchers.IO) {
                    mangaEngineFor(source).search(
                        descriptor(source),
                        MangaSearchRequest(keyword = mangaKeyword.trim())
                    )
                }
            }.onSuccess { results ->
                mangaSearchResults = results
                mangaStatusMessage = "搜索完成，找到 " + results.size + " 条漫画结果"
            }.onFailure { error ->
                mangaStatusMessage = error.message ?: "漫画搜索失败"
            }
            mangaBusy = false
        }
    }

    fun openManga(source: SourceRecordEntity, hit: MangaSearchHit) {
        if (mangaBusy || libraryBusy || hit.sourceId != source.id) return
        mangaWork = null
        scope.launch {
            mangaBusy = true
            mangaStatusMessage = "正在读取漫画详情和章节……"
            selectedMangaDetail = null
            mangaChapters = emptyList()
            mangaPages = emptyList()
            mangaPreviewBitmap = null
            runCatching {
                withContext(Dispatchers.IO) {
                    val engine = mangaEngineFor(source)
                    val detail = engine.loadDetail(descriptor(source), hit.detailUrl)
                    val toc = engine.loadChapters(descriptor(source), detail)
                    detail to toc
                }
            }.onSuccess { result ->
                selectedMangaDetail = result.first
                mangaChapters = result.second
                mangaWork = LibraryWork.create("MANGA", source.id, source.name, hit.detailUrl, result.first.title, result.first.coverUrl)
                mangaStatusMessage = "章节加载完成，共 " + result.second.size + " 章"
            }.onFailure { error ->
                mangaStatusMessage = error.message ?: "漫画详情或章节加载失败"
            }
            mangaBusy = false
        }
    }

    fun openMangaChapter(source: SourceRecordEntity, chapter: MangaChapter) {
        if (mangaBusy || extensionInstallBusyPackage != null || extensionStartupBusy) return
        val detail = selectedMangaDetail ?: return
        val work = mangaWork?.takeIf { it.sourceId == source.id } ?: return
        val chapterSnapshot = mangaChapters.toList()
        val chapterIndex = chapterSnapshot.indexOf(chapter)
        if (chapterIndex < 0 || detail.sourceId != source.id) return
        scope.launch {
            mangaBusy = true
            mangaStatusMessage = "正在解析漫画图片列表……"
            mangaPages = emptyList()
            mangaPreviewBitmap = null
            runCatching {
                withContext(Dispatchers.IO) {
                    mangaEngineFor(source).loadPages(descriptor(source), chapter)
                }
            }.onSuccess { pages ->
                val normalized = runCatching { normalizeReaderPages(pages) }.getOrElse {
                    mangaStatusMessage = it.message ?: "页面列表无效"
                    mangaBusy = false
                    return@launch
                }
                mangaPages = normalized
                mangaResumePage = null
                mangaReaderSession = MangaReaderSession(descriptor(source), source.sourcePackHash,
                    mangaEngineFor(source), detail.title, work.detailUrl,
                    chapterSnapshot, chapterIndex, normalized)
                mangaStatusMessage = "已打开漫画阅读器，共 " + normalized.size + " 页；正常阅读不会替代逐源验收"
            }.onFailure { error ->
                mangaStatusMessage = error.message ?: "漫画图片解析失败"
            }
            mangaBusy = false
        }
    }

    fun verifyFirstMangaImage(source: SourceRecordEntity) {
        val page = mangaPages.firstOrNull() ?: return
        scope.launch {
            mangaBusy = true
            mangaStatusMessage = "正在下载并解码首张漫画图片……"
            runCatching {
                withContext(Dispatchers.IO) {
                    val bytes = mangaEngineFor(source).fetchImage(descriptor(source), page)
                    MangaImageDecoder.decode(bytes)
                }
            }.onSuccess { bitmap ->
                mangaPreviewBitmap = bitmap.asImageBitmap()
                mangaStatusMessage = "首张图片预览通过；仍需完成五级连续三页验收才能启用来源"
            }.onFailure { error ->
                mangaStatusMessage = error.message ?: "首张图片验证失败"
            }
            mangaBusy = false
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

    fun openLocalMangaBook(
        book: LocalMangaBook,
        existingWork: LibraryWork? = null,
        resumePage: Int? = null,
        checkOnly: Boolean = false
    ) {
        if (mangaBusy || libraryBusy) return
        scope.launch {
            if (existingWork == null) mangaBusy = true else libraryBusy = true
            try {
                val engine = LocalMangaBookEngine(localMangaRepository, book)
                val source = book.descriptor()
                val detailAndChapters = withContext(Dispatchers.IO) {
                    val detail = engine.loadDetail(source, book.detailUrl)
                    detail to engine.loadChapters(source, detail)
                }
                val detail = detailAndChapters.first
                val toc = detailAndChapters.second
                val work = existingWork ?: LibraryWork.create(
                    "MANGA", book.sourceId, "本地导入", book.detailUrl, book.title, null
                )
                withContext(Dispatchers.IO) {
                    database.libraryDao().remember(work)
                    database.libraryDao().updateDirectory(
                        work.id, toc.size, chapterFingerprint(toc.map { it.url }), System.currentTimeMillis()
                    )
                }
                if (checkOnly) {
                    libraryMessage = "本地漫画文件可读取；共 " + book.pageCount + " 页"
                } else {
                    clearMangaReadingState()
                    mangaWork = work
                    selectedMangaDetail = detail
                    mangaChapters = toc
                    selectedTab = AppTab.Manga
                    if (existingWork == null || resumePage != null) {
                        val pages = withContext(Dispatchers.IO) {
                            normalizeReaderPages(engine.loadPages(source, toc.single()))
                        }
                        mangaResumePage = resumePage
                        mangaReaderSession = MangaReaderSession(
                            source, book.manifest.sha256, engine, book.title, work.detailUrl, toc, 0, pages
                        )
                        mangaStatusMessage = "本地漫画已打开 · " + book.kind + " · " + pages.size + " 页"
                    } else {
                        mangaResumePage = null
                        mangaStatusMessage = "已打开本地漫画详情；选择章节开始阅读"
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (error: Throwable) {
                val message = error.message ?: "本地漫画打开失败"
                if (existingWork == null) mangaStatusMessage = message else libraryMessage = message
            } finally {
                if (existingWork == null) mangaBusy = false else libraryBusy = false
            }
        }
    }

    fun loadLibraryWork(work: LibraryWork, resume: Boolean, checkOnly: Boolean = false) {
        if (libraryBusy || busy || mangaBusy || extensionInstallBusyPackage != null || extensionStartupBusy) return
        val localBook = if (work.family == "MANGA") {
            localMangaBooks.firstOrNull { it.sourceId == work.sourceId }
        } else null
        if (localBook != null) {
            openLocalMangaBook(localBook, work, if (resume) work.page else null, checkOnly)
            return
        }
        val source = workSource(work)
        if (source == null) { libraryMessage = "原来源不可用，保留书架记录"; return }
        libraryBusy = true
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
                        selectedTab = AppTab.Discover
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
                    withContext(Dispatchers.IO) { dao.updateDirectory(work.id, toc.size, chapterFingerprint(toc.map { it.url }), System.currentTimeMillis()) }
                    if (!checkOnly) {
                        clearMangaReadingState()
                        selectedMangaSourceId = source.id
                        selectedMangaDetail = detail
                        mangaWork = work
                        mangaChapters = toc
                        selectedTab = AppTab.Manga
                        if (resume) {
                            val index = toc.indexOfFirst { it.url == work.lastChapterUrl }
                            if (index < 0 || toc.count { it.url == work.lastChapterUrl } != 1) mangaStatusMessage = "原章节未找到，请手动选择目录"
                            else {
                                val pages = withContext(Dispatchers.IO) { normalizeReaderPages(engine.loadPages(descriptor(source), toc[index])) }
                                mangaResumePage = work.page
                                mangaReaderSession = MangaReaderSession(descriptor(source), source.sourcePackHash,
                                    engine, detail.title, work.detailUrl, toc, index, pages)
                            }
                        }
                    }
                }
                libraryMessage = if (checkOnly) "目录检查完成；仅标记变化，不自动判断新增章节数量" else "作品已打开"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { libraryMessage = "作品或目录读取失败，原记录保留"; statusMessage = libraryMessage; mangaStatusMessage = libraryMessage }
            finally { libraryBusy = false }
        }
    }

    val currentChapterIndex = currentChapter?.let { current ->
        chapters.indexOfFirst { it.url == current.url }
    } ?: -1

    val activeReader = mangaReaderSession
    if (activeReader != null) {
        MaterialTheme(colorScheme = lightColorScheme()) {
            MangaReaderScreen(activeReader, onClose = { mangaReaderSession = null; mangaResumePage = null },
                initialPage = mangaResumePage, onProgress = { session, page ->
                    val work = mangaWork?.takeIf { it.sourceId == session.source.id && it.detailUrl == session.bookKey }
                    if (work != null) {
                        val at = System.currentTimeMillis()
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    database.libraryDao().recordRead(work, session.chapter.url, session.chapter.title, page, session.pages.size, at)
                                }
                            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
                            catch (_: Exception) { libraryMessage = "阅读进度保存失败" }
                        }
                    }
                })
        }
        return
    }

    MaterialTheme(colorScheme = lightColorScheme()) {
        uninstallCandidate?.let { extension ->
            AlertDialog(
                onDismissRequest = { uninstallCandidate = null },
                title = { Text("卸载漫画扩展？") },
                text = { Text(extension.appName + " · " + extension.versionName + "；只删除椿阅私有 APK，保留停用的历史记录。") },
                confirmButton = { TextButton(onClick = { removeExtension(extension) }) { Text("确认卸载") } },
                dismissButton = { TextButton(onClick = { uninstallCandidate = null }) { Text("取消") } }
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
        Scaffold(
            bottomBar = {
                NavigationBar {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = selectedTab == tab,
                            onClick = { if (!libraryBusy) selectedTab = tab },
                            enabled = !libraryBusy,
                            icon = { Text(tab.glyph) },
                            label = { Text(tab.title) }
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
                    modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp).testTag("main-list"),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    item {
                        Column(modifier = Modifier.padding(top = 20.dp, bottom = 6.dp)) {
                            Text("椿阅 Next", style = MaterialTheme.typography.headlineMedium)
                            Text(
                                "小说与漫画，双引擎独立管理",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    when (selectedTab) {
                        AppTab.Library -> {
                            val visible = filterLibrary(library, libraryFilter, librarySort, libraryQuery, libraryCategory)
                            val locked = libraryBusy || busy || mangaBusy || extensionInstallBusyPackage != null || extensionStartupBusy
                            item {
                                SectionCard("统一书架", "作品 ${library.size} · 收藏 ${library.count { it.favorite }} · 最近阅读 ${library.count { it.lastReadAt > 0 }}")
                                LibraryControls(libraryQuery, { libraryQuery = it }, libraryFilter, { libraryFilter = it },
                                    librarySort, { librarySort = it }, library.map { it.category }.distinct().sorted(),
                                    libraryCategory, { libraryCategory = it })
                                if (libraryMessage.isNotBlank()) Text(libraryMessage)
                            }
                            if (visible.isEmpty()) item { Text("没有匹配作品。打开小说或漫画详情即可收藏，阅读后自动记录。") }
                            items(visible, key = { "library:" + it.id }) { work ->
                                val available = workSource(work) != null ||
                                    (work.family == "MANGA" && localMangaBooks.any { it.sourceId == work.sourceId })
                                LibraryWorkCard(work, available, locked,
                                    onOpen = { resume -> loadLibraryWork(work, resume) },
                                    onFavorite = { saveFavorite(work, !work.favorite) },
                                    onCheck = { loadLibraryWork(work, false, true) },
                                    onCategory = { category -> scope.launch { database.libraryDao().categorize(work.id, category) } },
                                    onDelete = { scope.launch { database.libraryDao().delete(work.id) } })
                                if (work.hasUpdate) TextButton(onClick = { scope.launch { database.libraryDao().acknowledgeUpdate(work.id) } }, enabled = !locked) { Text("标记已查看") }
                            }
                        }

                        AppTab.Discover -> {
                            item {
                                Text("小说搜索", style = MaterialTheme.typography.titleLarge)
                                TextButton(onClick = { sourceMenuExpanded = true }, enabled = !busy && !libraryBusy) {
                                    Text(selectedSource?.name ?: "选择小说书源")
                                }
                                DropdownMenu(
                                    expanded = sourceMenuExpanded,
                                    onDismissRequest = { sourceMenuExpanded = false }
                                ) {
                                    novelSources.forEach { source ->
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
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text(hit.title, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            hit.author ?: "作者未知",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        if (!hit.latestChapter.isNullOrBlank()) {
                                            Text(
                                                "最新：" + hit.latestChapter,
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                        TextButton(
                                            onClick = { selectedSource?.let { openBook(it, hit) } },
                                            enabled = !busy
                                        ) {
                                            Text("查看详情与目录")
                                        }
                                    }
                                }
                            }
                            selectedDetail?.let { detail ->
                                item {
                                    SectionCard(
                                        title = detail.title,
                                        detail = listOfNotNull(detail.author, detail.description)
                                            .joinToString("\n")
                                    )
                                    novelWork?.let { work ->
                                        val favorite = library.any { it.id == work.id && it.favorite }
                                        TextButton(onClick = { saveFavorite(work, !favorite) }, enabled = !busy && !libraryBusy) { Text(if (favorite) "取消收藏" else "加入书架") }
                                    }
                                }
                            }
                            if (chapters.isNotEmpty()) {
                                item {
                                    Text("章节目录", style = MaterialTheme.typography.titleLarge)
                                }
                                items(chapters) { chapter ->
                                    Card(modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                chapter.title,
                                                modifier = Modifier.weight(1f),
                                                style = MaterialTheme.typography.bodyMedium
                                            )
                                            TextButton(
                                                onClick = { selectedSource?.let { openChapter(it, chapter) } },
                                                enabled = !busy
                                            ) {
                                                Text("阅读")
                                            }
                                        }
                                    }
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

                        AppTab.Manga -> {
                            item {
                                SectionCard(
                                    title = "Mihon / Keiyoushi 扩展目录",
                                    detail = "读取仓库索引、校验 APK 包名/版本/API/签名；用户再次确认后才会在椿阅私有目录加载漫画扩展。不会调用 Android 系统安装器。GoDa（eu.kanade.tachiyomi.extension.zh.baozimhorg）仅限可确认的调试模拟器；真机运行时会阻止写入并加载其代码。"
                                )
                            }
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    TextButton(onClick = { extensionRepoUrl = MangaCatalogManagement.DEFAULT_INDEX }, enabled = !extensionCatalogBusy && extensionInstallBusyPackage == null) { Text("Keiyoushi 官方") }
                                    TextButton(onClick = { extensionRepoUrl = MangaCatalogManagement.COPY3000_INDEX }, enabled = !extensionCatalogBusy && extensionInstallBusyPackage == null) { Text("Copy3000 / 热漫") }
                                }
                                Text("扩展仓库 index.pb / index.min.json / repo URL")
                                TextField(
                                    value = extensionRepoUrl,
                                    onValueChange = { value: String -> extensionRepoUrl = value },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = true
                                )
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
                            item {
                                SectionCard("已安装扩展", "本机私有 APK 共 ${installedExtensions.size} 个；卸载不依赖网络目录。")
                            }
                            items(installedExtensions, key = { "installed:" + it.pkgName }) { installed ->
                                Card(modifier = Modifier.fillMaxWidth().testTag("installed-extension-${installed.pkgName}")) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(installed.appName + " · " + installed.versionName)
                                        Text(installed.pkgName, style = MaterialTheme.typography.bodySmall)
                                        TextButton(
                                            modifier = Modifier.testTag("uninstall-extension-${installed.pkgName}"),
                                            onClick = { uninstallCandidate = installed },
                                            enabled = !extensionStartupBusy && !extensionCatalogBusy && !mangaBusy &&
                                                extensionInstallBusyPackage == null && extensionApkBusyPackage == null) { Text("卸载") }
                                    }
                                }
                            }
                            if (extensionCatalog != null) {
                                item {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Column {
                                            TextButton(onClick = { languageMenu = true }) { Text(catalogLanguage.label) }
                                            DropdownMenu(expanded = languageMenu, onDismissRequest = { languageMenu = false }) {
                                                MangaCatalogManagement.Language.entries.forEach { lang ->
                                                    DropdownMenuItem(text = { Text(lang.label) }, onClick = {
                                                        catalogLanguage = lang; languageMenu = false
                                                    })
                                                }
                                            }
                                        }
                                        Column {
                                            TextButton(onClick = { installFilterMenu = true }) { Text(catalogInstallFilter.label) }
                                            DropdownMenu(expanded = installFilterMenu, onDismissRequest = { installFilterMenu = false }) {
                                                MangaCatalogManagement.InstallFilter.entries.forEach { filter ->
                                                    DropdownMenuItem(text = { Text(filter.label) }, onClick = {
                                                        catalogInstallFilter = filter; installFilterMenu = false
                                                    })
                                                }
                                            }
                                        }
                                    }
                                    Text("筛选漫画扩展名称、站点、语言或包名")
                                    TextField(
                                        value = extensionCatalogQuery,
                                        onValueChange = { value: String -> extensionCatalogQuery = value },
                                        modifier = Modifier.fillMaxWidth().testTag("extension-catalog-query"),
                                        singleLine = true
                                    )
                                    Text(
                                        "显示 " + visibleExtensions.size + " / " +
                                            extensionCatalog!!.entries.count { !it.isNovel } + " 个漫画扩展",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                            items(visibleExtensions, key = { "catalog:" + it.packageName }) { extension ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Text(extension.name, style = MaterialTheme.typography.titleMedium)
                                        val installedVersion = installedExtensions.firstOrNull { it.pkgName == extension.packageName }?.versionCode
                                        if (installedVersion != null) Text(if (extension.versionCode > installedVersion) "有更新" else if (extension.versionCode < installedVersion) "目录版本较旧" else "已安装当前版本", style = MaterialTheme.typography.labelSmall)
                                        Text(
                                            (if (extension.isNovel) "小说扩展" else "漫画扩展") +
                                                " · " + extension.language +
                                                " · " + extension.versionName,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            extension.packageName,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        if (extension.sourceNames.isNotEmpty()) {
                                            Text(
                                                "站点：" + extension.sourceNames.take(4).joinToString("、") +
                                                    if (extension.sourceNames.size > 4) " 等 " +
                                                        extension.sourceNames.size + " 个" else "",
                                                style = MaterialTheme.typography.bodySmall
                                            )
                                        }
                                        Text(
                                            "扩展 API " + extension.extensionLib +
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
                                                    onClick = { installMihonExtensionApk(extension) },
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
                                SectionCard(
                                    title = "本地漫画库",
                                    detail = "支持 CBZ、ZIP、CBR/RAR、PDF 与图片目录。导入内容复制到应用私有目录；页数、单页大小和解压总量均有上限。"
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = onImportLocalMangaArchive,
                                        modifier = Modifier.weight(1f),
                                        enabled = !mangaBusy && !libraryBusy
                                    ) { Text("导入漫画文件") }
                                    TextButton(
                                        onClick = onImportLocalMangaFolder,
                                        enabled = !mangaBusy && !libraryBusy
                                    ) { Text("导入图片目录") }
                                }
                            }
                            items(localMangaBooks, key = { "local-manga:" + it.id }) { book ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(book.title, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            book.kind + " · " + book.pageCount + " 页 · " +
                                                android.text.format.Formatter.formatFileSize(
                                                    androidx.compose.ui.platform.LocalContext.current, book.manifest.sizeBytes
                                                ),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = { openLocalMangaBook(book) },
                                                enabled = !mangaBusy && !libraryBusy
                                            ) { Text("开始阅读") }
                                            TextButton(
                                                onClick = {
                                                    val work = LibraryWork.create(
                                                        "MANGA", book.sourceId, "本地导入", book.detailUrl, book.title, null
                                                    )
                                                    scope.launch {
                                                        withContext(Dispatchers.IO) { database.libraryDao().delete(work.id) }
                                                        onDeleteLocalMangaBook(book.id)
                                                    }
                                                },
                                                enabled = !mangaBusy && !libraryBusy
                                            ) { Text("删除") }
                                        }
                                    }
                                }
                            }
                            item {
                                SectionCard(
                                    title = "漫画来源 · 原生 CSS / Mihon 双引擎",
                                    detail = "原生 JSON/CSS 来源与 Mihon CatalogueSource 分开执行；搜索、详情、章节、图片地址、图片下载与解码逐级验收。"
                                )
                            }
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
                                            text = { Text(source.name) },
                                            onClick = {
                                                selectedMangaSourceId = source.id
                                                acceptanceTitle = ""
                                                acceptanceChapter = ""
                                                mangaSourceMenuExpanded = false
                                                mangaSearchResults = emptyList()
                                                selectedMangaDetail = null
                                                mangaChapters = emptyList()
                                                mangaPages = emptyList()
                                                mangaPreviewBitmap = null
                                            }
                                        )
                                    }
                                }
                                TextField(
                                    value = mangaKeyword,
                                    onValueChange = { mangaKeyword = it },
                                    modifier = Modifier.fillMaxWidth().testTag("manga-search-query"),
                                    label = { Text("漫画名称") },
                                    singleLine = true
                                )
                                Button(
                                    onClick = {
                                        selectedMangaSource?.let { runMangaSearch(it) }
                                    },
                                    modifier = Modifier.fillMaxWidth().testTag("manga-search-submit"),
                                    enabled = !mangaBusy && extensionInstallBusyPackage == null &&
                                        selectedMangaSource != null && mangaKeyword.isNotBlank()
                                ) {
                                    Text("搜索漫画")
                                }
                            }
                            selectedMangaSource?.let { source ->
                                item {
                                    SectionCard("逐源完整验收", "先填上方搜索关键词，再输入有权阅读的作品准确名称和至少三页的章节准确名称。不会自动改用其他内容。")
                                    TextField(value = acceptanceTitle, onValueChange = { acceptanceTitle = it },
                                        label = { Text("作品准确名称") }, enabled = !mangaBusy,
                                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    TextField(value = acceptanceChapter, onValueChange = { acceptanceChapter = it },
                                        label = { Text("章节准确名称") }, enabled = !mangaBusy,
                                        modifier = Modifier.fillMaxWidth(), singleLine = true)
                                    Button(onClick = { runMangaAcceptance(source) },
                                        enabled = !mangaBusy && !extensionStartupBusy && extensionInstallBusyPackage == null &&
                                            mangaKeyword.isNotBlank() && acceptanceTitle.isNotBlank() && acceptanceChapter.isNotBlank()) {
                                        Text("执行五级验收（连续三页）")
                                    }
                                    MangaAcceptanceReport.decode(source.mangaAcceptanceJson)?.let { report ->
                                        Text(if (report.passed) "最近验收：PASS" else "最近验收：FAIL / " + report.failedStage + " / " + report.failureCode)
                                        Text("作品：" + report.title + " · " + report.chapter, style = MaterialTheme.typography.bodySmall)
                                        Text("已通过：" + report.passedStages.joinToString(" → "), style = MaterialTheme.typography.bodySmall)
                                        Text("搜索 ${report.searchCount} 条 · 章节 ${report.chapterCount} · 页数 ${report.pageCount}", style = MaterialTheme.typography.bodySmall)
                                        report.pages.forEach { page ->
                                            Text("第 ${page.index + 1} 页 · ${page.width}×${page.height} · ${page.bytes} B · SHA-256 ${page.sha256.take(16)}…",
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                        Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(report.checkedAtEpochMs)), style = MaterialTheme.typography.bodySmall)
                                    }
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
                            items(mangaSearchResults) { hit ->
                                Card(modifier = Modifier.fillMaxWidth().testTag("manga-result-${hit.title}")) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(hit.title, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            listOfNotNull(hit.author, hit.latestChapter).joinToString(" · "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        hit.coverUrl?.let { Text("封面：" + it, style = MaterialTheme.typography.bodySmall) }
                                        TextButton(
                                            modifier = Modifier.testTag("manga-result-open-${hit.title}"),
                                            onClick = {
                                                selectedMangaSource?.let { openManga(it, hit) }
                                            },
                                            enabled = !mangaBusy && extensionInstallBusyPackage == null &&
                                                selectedMangaSource != null
                                        ) {
                                            Text("打开漫画")
                                        }
                                    }
                                }
                            }
                            selectedMangaDetail?.let { detail ->
                                item {
                                    SectionCard(
                                        title = detail.title,
                                        detail = detail.description ?: "已加载详情；选择章节继续读取图片"
                                    )
                                    mangaWork?.let { work ->
                                        val favorite = library.any { it.id == work.id && it.favorite }
                                        TextButton(onClick = { saveFavorite(work, !favorite) }, enabled = !mangaBusy && !libraryBusy) { Text(if (favorite) "取消收藏" else "加入书架") }
                                    }
                                }
                            }
                            items(mangaChapters) { chapter ->
                                Card(modifier = Modifier.fillMaxWidth().testTag("manga-chapter-${chapter.title}")) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(chapter.title)
                                            Text(
                                                chapter.url,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        TextButton(
                                            modifier = Modifier.testTag("manga-chapter-open-${chapter.title}"),
                                            onClick = {
                                                val localBook = localMangaBooks.firstOrNull {
                                                    it.sourceId == mangaWork?.sourceId
                                                }
                                                if (localBook != null) {
                                                    openLocalMangaBook(localBook, mangaWork, 0)
                                                } else {
                                                    selectedMangaSource?.let { openMangaChapter(it, chapter) }
                                                }
                                            },
                                            enabled = !mangaBusy && extensionInstallBusyPackage == null &&
                                                (selectedMangaSource != null ||
                                                    localMangaBooks.any { it.sourceId == mangaWork?.sourceId })
                                        ) {
                                            Text("开始阅读")
                                        }
                                    }
                                }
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
                                                    source.verificationState,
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
                                    mangaStatusMessage,
                                    modifier = Modifier.testTag("manga-status-message"),
                                    color = MaterialTheme.colorScheme.primary,
                                    style = MaterialTheme.typography.bodySmall
                                )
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

                        AppTab.Sources -> {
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
                                SectionCard("原生漫画源", "创建或编辑独立 JSON/CSS 规则，也可以导入导出 JSON 文件。")
                                Button(onClick = { openNativeEditor(null) }, enabled = !mangaBusy && !editorBusy) { Text("新建漫画源") }
                                Row {
                                    TextButton(onClick = onImportMangaSources) { Text("导入漫画 JSON") }
                                    TextButton(onClick = onExportMangaSources, enabled = sources.any { it.classification == "MANGA_NATIVE_JSON" }) { Text("导出原生漫画源") }
                                }
                            }
                            items(sources, key = { it.id }) { source ->
                                Card(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(source.name, style = MaterialTheme.typography.titleMedium)
                                        if (source.classification == "MANGA_NATIVE_JSON") {
                                            TextButton(onClick = { openNativeEditor(source) }, enabled = !mangaBusy && !editorBusy) { Text("编辑 JSON 规则") }
                                        }
                                        Text(
                                            source.sourceUrl,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            "分类：" + source.classification +
                                                " · 规则兼容：" + source.ruleCompatibility +
                                                " · 状态：" + source.verificationState,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            if (source.classification == "NOVEL_LEGADO") {
                                                TextButton(
                                                    onClick = { runSourceTest(source) },
                                                    enabled = !busy
                                                ) {
                                                    Text("测试连接")
                                                }
                                                TextButton(
                                                    onClick = {
                                                        selectedSourceId = source.id
                                                        selectedTab = AppTab.Discover
                                                    }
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
                                                        enabled = !busy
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
                                                        selectedTab = AppTab.Manga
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
                                    detail = "当前加载 " + mangaSources.size + " 条漫画来源；未加载的 Mihon 历史记录仍保留。漫画搜索和图片验收在独立「漫画」页完成。"
                                )
                                TextButton(onClick = { selectedTab = AppTab.Manga }) {
                                    Text("打开漫画页")
                                }
                            }
                        }

                        AppTab.Settings -> {
                            item {
                                SectionCard(
                                    title = "本地漫画内容备份",
                                    detail = "单独备份已导入的 CBZ/ZIP、CBR、PDF 和图片目录。采用流式 ZIP，不把整本漫画载入内存；每个文件校验 SHA-256，恢复先暂存并完整校验，再统一提交。重复内容跳过，冲突或损坏内容拒绝覆盖。"
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = onExportLocalMangaBackup, modifier = Modifier.weight(1f)) {
                                        Text("导出漫画文件")
                                    }
                                    TextButton(onClick = onImportLocalMangaBackup) { Text("恢复漫画文件") }
                                }
                                Text(
                                    "这是漫画文件本体备份，与下方 JSON 书架/书源备份分开；请将 ZIP 保存到应用外部位置。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (importStatus.isNotBlank()) Text(
                                    importStatus,
                                    color = if (importError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            item {
                                SectionCard(
                                    title = "完整备份 v1",
                                    detail = "包括小说、待审核来源与原生漫画来源定义、统一书架、收藏、分类、阅读进度和漫画阅读模式；不包含本地漫画文件本体。本地漫画文件请使用上方独立 ZIP 内容备份。恢复采用合并策略，不覆盖现有记录；恢复的来源全部停用并清除旧验收信任。"
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = onExportFullBackup, modifier = Modifier.weight(1f)) { Text("导出完整备份") }
                                    TextButton(onClick = onImportFullBackup) { Text("合并恢复") }
                                }
                                Text("不包含本地漫画文件、Mihon 扩展 APK、扩展私有运行目录及图片缓存；恢复后需要重新下载扩展并重新验收来源。",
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
private fun SectionCard(title: String, detail: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
