package io.github.hgwdwi.tsubakireader.next

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.github.hgwdwi.tsubakireader.next.data.ReaderDatabase
import io.github.hgwdwi.tsubakireader.next.source.LegadoSourcePackImporter
import io.github.hgwdwi.tsubakireader.next.source.LegadoSourcePackExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val sourceCount = mutableIntStateOf(0)
    private val importStatus = mutableStateOf("尚未导入来源")
    private val importError = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val database = ReaderDatabase.get(applicationContext)

        lifecycleScope.launch {
            sourceCount.intValue = withContext(Dispatchers.IO) {
                database.sourceDao().count()
            }
        }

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
                            sourceCount.intValue = withContext(Dispatchers.IO) {
                                database.sourceDao().count()
                            }
                            importStatus.value =
                                "本次导入 ${report.imported} 条；原始启用 ${report.originalEnabledCount} 条；异常网址 ${report.invalidUrlCount} 条。全部保持停用，需逐项验证。"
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
                                LegadoSourcePackExporter.encode(database.sourceDao().getAll())
                            }
                            contentResolver.openOutputStream(uri)?.use { output ->
                                output.write(bytes)
                            } ?: error("无法创建书源备份文件")
                            bytes.size
                        }.onSuccess { byteCount ->
                            importError.value = false
                            importStatus.value = "已导出书源备份（$byteCount 字节）"
                        }.onFailure { error ->
                            importError.value = true
                            importStatus.value = error.message ?: "导出失败"
                        }
                    }
                }
            }

            TsubakiNextApp(
                sourceCount = sourceCount.intValue,
                importStatus = importStatus.value,
                importError = importError.value,
                onImportNovelSources = {
                    picker.launch(arrayOf("application/json", "text/plain", "*/*"))
                },
                onExportNovelSources = {
                    exporter.launch("tsubaki-next-legado-sources.json")
                }
            )
        }
    }
}

private enum class AppTab(val title: String, val glyph: String) {
    Library("书架", "书"),
    Discover("发现", "搜"),
    Sources("来源", "源"),
    Settings("设置", "设")
}

@Composable
private fun TsubakiNextApp(
    sourceCount: Int,
    importStatus: String,
    importError: Boolean,
    onImportNovelSources: () -> Unit,
    onExportNovelSources: () -> Unit
) {
    var selectedTab by remember { mutableStateOf(AppTab.Library) }

    MaterialTheme(colorScheme = lightColorScheme()) {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    AppTab.entries.forEach { tab ->
                        NavigationBarItem(
                            selected = selectedTab == tab,
                            onClick = { selectedTab = tab },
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
                    modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    item {
                        Column(modifier = Modifier.padding(top = 22.dp, bottom = 8.dp)) {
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
                            item {
                                SectionCard(
                                    title = "小说书架",
                                    detail = "本地 TXT / EPUB 与在线小说阅读。"
                                )
                            }
                            item {
                                SectionCard(
                                    title = "漫画书架",
                                    detail = "独立漫画来源、分页与长条阅读。"
                                )
                            }
                            item {
                                SectionCard(
                                    title = "迁移保护",
                                    detail = "旧版 DropSauce 保持原样；新版使用独立应用数据目录。"
                                )
                            }
                        }
                        AppTab.Discover -> {
                            item {
                                SectionCard(
                                    title = "发现",
                                    detail = "小说搜索与漫画搜索分开执行。只有完成正文或图片验证的来源才会标记为可用。"
                                )
                            }
                        }
                        AppTab.Sources -> {
                            item {
                                SectionCard(
                                    title = "小说来源 · Legado",
                                    detail = "已保存 $sourceCount 条来源记录。导入会保留原始 JSON，所有来源默认停用。"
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
                                    Text("导出当前书源备份")
                                }
                            }
                            item {
                                SectionCard(
                                    title = "漫画来源 · Mihon / 原生适配器",
                                    detail = "漫画扩展仓库、原生站点适配器、自定义 JSON/CSS 分开管理。此模块将在后续里程碑接入。"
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
                        }
                        AppTab.Settings -> {
                            item {
                                SectionCard(
                                    title = "备份与恢复",
                                    detail = "版本化备份、哈希校验、恢复预检和冲突处理。"
                                )
                            }
                            item {
                                SectionCard(
                                    title = "隐私与安全",
                                    detail = "个人书源和登录资料不上传到公开仓库；导入规则不在预检阶段执行。"
                                )
                            }
                        }
                    }
                    item { Spacer(modifier = Modifier.height(18.dp)) }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, detail: String) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
