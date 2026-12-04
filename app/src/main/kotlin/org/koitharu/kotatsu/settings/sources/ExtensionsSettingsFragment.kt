package org.koitharu.kotatsu.settings.sources

import android.content.pm.PackageManager
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.text.InputType
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.koitharu.kotatsu.legado.LegadoSourceStore
import org.koitharu.kotatsu.comic.source.ComicSourceRegistry
import org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonConfig
import org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonSourceDraft
import org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonSampleAnalyzer
import org.koitharu.kotatsu.legado.OnlineLibraryNavigation
import org.koitharu.kotatsu.lnreader.LnPluginManager
import java.io.File
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.nav.router
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.explore.data.MangaSourcesRepository
import org.koitharu.kotatsu.explore.data.ExtensionLayout
import org.koitharu.kotatsu.explore.data.SourcesSortOrder
import org.koitharu.kotatsu.extensions.install.ShizukuExtensionInstaller
import org.koitharu.kotatsu.parsers.util.names
import org.koitharu.kotatsu.settings.SettingsActivity
import org.koitharu.kotatsu.settings.compose.ActionSettingsItem
import org.koitharu.kotatsu.settings.compose.CategoryPalette
import org.koitharu.kotatsu.settings.compose.BaseComposeSettingsFragment
import org.koitharu.kotatsu.settings.compose.DropSauceTheme
import org.koitharu.kotatsu.settings.compose.PlainInfoSettingsItem
import org.koitharu.kotatsu.settings.compose.ListSettingsItem
import org.koitharu.kotatsu.settings.compose.SegmentedSettingsItem
import org.koitharu.kotatsu.settings.compose.SettingsGroup
import org.koitharu.kotatsu.settings.compose.SettingsScaffold
import org.koitharu.kotatsu.settings.compose.SwitchSettingsItem
import org.koitharu.kotatsu.settings.compose.rememberBooleanPref
import org.koitharu.kotatsu.settings.compose.rememberIntPref
import org.koitharu.kotatsu.settings.compose.rememberStringPref
import org.koitharu.kotatsu.parsers.model.SortOrder
import org.koitharu.kotatsu.settings.sources.migration.BrokenSourcesMigrationFragment
import rikka.shizuku.Shizuku
import javax.inject.Inject
import org.koitharu.kotatsu.core.model.ContentWarning

@AndroidEntryPoint
class ExtensionsSettingsFragment : BaseComposeSettingsFragment(R.string.extensions) {

	@Inject
	lateinit var settings: AppSettings

	@Inject
	lateinit var shizukuInstaller: ShizukuExtensionInstaller

	@Inject
	lateinit var sourcesRepository: MangaSourcesRepository

	@Inject
	internal lateinit var comicSourceRegistry: ComicSourceRegistry

	private val jsonComicSourcePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
		if (uri != null) importCustomJsonComicSource(uri)
	}

	private var sourceCenterBusy = false
	private var sourceCenterDialog: androidx.appcompat.app.AlertDialog? = null

	private val shizukuPermissionListener = object : Shizuku.OnRequestPermissionResultListener {
		override fun onRequestPermissionResult(requestCode: Int, grantResult: Int) {
			if (requestCode != SHIZUKU_PERMISSION_REQUEST_CODE) return
			runCatching { Shizuku.removeRequestPermissionResultListener(this) }
			if (grantResult == PackageManager.PERMISSION_GRANTED) {
				settings.isShizukuInstallerEnabled = true
			} else {
				settings.isShizukuInstallerEnabled = false
				Toast.makeText(requireContext(), R.string.shizuku_permission_denied, Toast.LENGTH_LONG).show()
			}
		}
	}

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?,
	): View = ComposeView(requireContext()).apply {
		setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
		setContent {
			DropSauceTheme {
				ExtensionsScreen(
					onOpenSourceCenter = ::openSourceCenter,
					onManageCustomJsonSources = ::openCustomJsonSourceManager,
					onOpenCatalog = { router.openSourcesCatalog() },
					onOpenStores = router::openExtensionStores,
					onOpenBrokenSourcesMigration = {
						(requireActivity() as SettingsActivity).openFragment(
							BrokenSourcesMigrationFragment::class.java,
							args = null,
							isFromRoot = false,
						)
					},
					onShizukuChanged = ::setShizukuEnabled,
					onSandboxEnabled = ::onSandboxEnabled,
					browseSortOrder = settings.defaultBrowseSortOrder,
					onBrowseSortOrderChanged = ::setDefaultBrowseSortOrder,
					contentFilter = settings.contentFilter,
				)
			}
		}
	}

	private fun openCustomJsonSourceManager() {
		if (!isAdded || parentFragmentManager.isStateSaved) return
		viewLifecycleOwner.lifecycleScope.launch {
			try {
				val entries = comicSourceRegistry.listCustomJsonSources()
				if (!isResumed || parentFragmentManager.isStateSaved) return@launch
				val labels = entries.map { entry ->
					val config = entry.config()
					"${config.name} • ${if (entry.enabled) "已启用" else "已停用"}\n${config.baseUrl}"
				}.toTypedArray()
				MaterialAlertDialogBuilder(requireContext())
					.setTitle("自定义漫画书源（JSON）")
					.setItems(labels) { _, index -> showCustomJsonSourceActions(entries[index]) }
					.setPositiveButton("导入 JSON 文件") { _, _ ->
						jsonComicSourcePicker.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
					}
					.setNeutralButton("可视化创建") { _, _ -> openJsonComicSourceWizard() }
					.setNegativeButton("批量在线验收") { _, _ -> showBatchComicSourceHealthCheck() }
					.show()
			} catch (e: CancellationException) {
					throw e
			} catch (e: Exception) {
					Toast.makeText(requireContext(), "读取漫画书源失败：${e.message}", Toast.LENGTH_LONG).show()
				}
		}
	}


	private fun showBatchComicSourceHealthCheck() {
		if (!isResumed || parentFragmentManager.isStateSaved) return
		viewLifecycleOwner.lifecycleScope.launch {
			try {
				val sources = comicSourceRegistry.listComicSources { isAdded && isResumed }
					.filter { it.enabled }
				if (sources.isEmpty()) {
					Toast.makeText(requireContext(), "当前没有已启用的漫画来源", Toast.LENGTH_LONG).show()
					return@launch
				}
				val labels: Array<String> = sources.map { source ->
					"${source.name} • ${source.language ?: "语言未知"} • ${source.kind}"
				}.toTypedArray()
				val selected = BooleanArray(sources.size)
				MaterialAlertDialogBuilder(requireContext())
					.setTitle("选择在线验收来源（最多 5 个）")
					.setMultiChoiceItems(labels, selected) { _, which, checked -> selected[which] = checked }
					.setPositiveButton("下一步") { _, _ ->
						val ids = sources.filterIndexed { index, _ -> selected[index] }.map { it.id }
						if (ids.isEmpty() || ids.size > 5) {
							Toast.makeText(requireContext(), "请选择 1–5 个来源", Toast.LENGTH_LONG).show()
						} else {
							runBatchComicSourceHealthCheck(ids)
						}
					}
					.setNegativeButton(android.R.string.cancel, null)
					.show()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Toast.makeText(requireContext(), "读取漫画来源失败：\${e.message}", Toast.LENGTH_LONG).show()
			}
		}
	}

	private fun runBatchComicSourceHealthCheck(sourceIds: List<String>) {
		if (!isResumed || parentFragmentManager.isStateSaved) return
		val query = EditText(requireContext()).apply {
			hint = "输入一个已知可搜索的漫画名称"
			isSingleLine = true
			setPadding(24, 18, 24, 18)
		}
		MaterialAlertDialogBuilder(requireContext())
			.setTitle("批量在线验收")
			.setMessage("将按顺序逐个请求所选来源，最多 5 个。每个来源检查搜索、章节、图片列表及可用的图片传输。请使用公开可访问的测试作品。")
			.setView(query)
			.setPositiveButton("开始检查") { _, _ ->
				val term = query.text.toString().trim()
				if (term.isBlank()) {
					Toast.makeText(requireContext(), "请先输入测试作品名称", Toast.LENGTH_SHORT).show()
					return@setPositiveButton
				}
				viewLifecycleOwner.lifecycleScope.launch {
					try {
						val reports = comicSourceRegistry.checkComicSources(sourceIds, term) {
							isAdded && isResumed
						}
						val details = reports.joinToString("\n\n") { report ->
							val headline = when (report.overall) {
								org.koitharu.kotatsu.comic.source.ComicHealthOverall.PASS -> "完整通过"
								org.koitharu.kotatsu.comic.source.ComicHealthOverall.PARTIAL -> "部分通过"
								org.koitharu.kotatsu.comic.source.ComicHealthOverall.FAIL -> "失败"
							}
							buildString {
								append(report.sourceName).append(" — ").append(headline).append('\n')
								report.stages.forEach { stage ->
									append("• ").append(stage.name).append(": ")
										.append(stage.status).append(" — ").append(stage.detail)
									if (stage.itemCount > 0) append(" (").append(stage.itemCount).append(')')
									append('\n')
								}
							}.trim()
						}
						if (isResumed && !parentFragmentManager.isStateSaved) {
							MaterialAlertDialogBuilder(requireContext())
								.setTitle("漫画来源验收报告")
								.setMessage(details)
								.setPositiveButton(android.R.string.ok, null)
								.show()
						}
					} catch (e: CancellationException) {
						throw e
					} catch (e: Exception) {
						Toast.makeText(requireContext(), "批量验收失败：\${e.message}", Toast.LENGTH_LONG).show()
					}
				}
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun openJsonComicSourceWizard() {
		if (!isResumed || parentFragmentManager.isStateSaved) return
		val fields = listOf(
			"书源名称" to "name",
			"HTTPS 基础地址" to "base",
			"搜索接口路径（相对地址）" to "searchEndpoint",
			"搜索关键词参数名" to "searchParameter",
			"搜索结果数组路径（如 data.items）" to "searchRows",
			"搜索作品标题字段" to "searchTitle",
			"搜索作品详情链接字段" to "searchLink",
			"章节数组路径（如 data.chapters）" to "chapterRows",
			"章节标题字段" to "chapterTitle",
			"章节详情链接字段" to "chapterLink",
			"图片数组路径（如 data.images）" to "pageRows",
			"图片链接字段（数组元素是字符串可留空）" to "pageLink",
			"可选图片 CDN HTTPS 根地址" to "cdn",
		)
		val inputs = fields.associate { (label, key) ->
			key to EditText(requireContext()).apply {
				hint = label
				isSingleLine = true
				textSize = 14f
				setPadding(24, 18, 24, 18)
			}
		}
		inputs.getValue("name").setText("自定义漫画源")
		inputs.getValue("searchEndpoint").setText("/api/search")
		inputs.getValue("searchParameter").setText("q")
		inputs.getValue("searchRows").setText("data.items")
		inputs.getValue("searchTitle").setText("title")
		inputs.getValue("searchLink").setText("url")
		inputs.getValue("chapterRows").setText("data.chapters")
		inputs.getValue("chapterTitle").setText("title")
		inputs.getValue("chapterLink").setText("url")
		inputs.getValue("pageRows").setText("data.images")
		val layout = LinearLayout(requireContext()).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(20, 8, 20, 8)
			fields.forEach { (_, key) -> addView(inputs.getValue(key),
				LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)) }
		}
		attachJsonSampleAnalyzer(layout, inputs, "分析搜索响应样本", MangaJsonSampleAnalyzer.Mode.WORKS, "searchRows", "searchTitle", "searchLink")
		attachJsonSampleAnalyzer(layout, inputs, "分析章节响应样本", MangaJsonSampleAnalyzer.Mode.CHAPTERS, "chapterRows", "chapterTitle", "chapterLink")
		attachJsonSampleAnalyzer(layout, inputs, "分析图片响应样本", MangaJsonSampleAnalyzer.Mode.PAGES, "pageRows", null, "pageLink")
		val scroll = ScrollView(requireContext()).apply { addView(layout) }
		MaterialAlertDialogBuilder(requireContext())
			.setTitle("可视化创建 JSON 漫画源")
			.setMessage("填写 API 与 JSON 字段路径。仅支持 HTTPS、同源接口和静态字段路径；不执行 JS。")
			.setView(scroll)
			.setPositiveButton("预览并校验") { _, _ ->
				try {
					val draft = MangaJsonSourceDraft(
						name = inputs.getValue("name").text.toString(),
						baseUrl = inputs.getValue("base").text.toString(),
						searchEndpoint = inputs.getValue("searchEndpoint").text.toString(),
						searchParameter = inputs.getValue("searchParameter").text.toString(),
						searchRows = inputs.getValue("searchRows").text.toString(),
						searchTitle = inputs.getValue("searchTitle").text.toString(),
						searchLink = inputs.getValue("searchLink").text.toString(),
						chapterRows = inputs.getValue("chapterRows").text.toString(),
						chapterTitle = inputs.getValue("chapterTitle").text.toString(),
						chapterLink = inputs.getValue("chapterLink").text.toString(),
						pageRows = inputs.getValue("pageRows").text.toString(),
						pageLink = inputs.getValue("pageLink").text.toString(),
						imageCdn = inputs.getValue("cdn").text.toString(),
					)
					val json = draft.previewJson()
					val preview = TextView(requireContext()).apply {
						text = json + "\n\n搜索请求预览：\n" + draft.searchRequestPreview("测试")
						textSize = 12f
						setPadding(24, 16, 24, 16)
					}
					MaterialAlertDialogBuilder(requireContext())
						.setTitle("书源规则预览")
						.setView(ScrollView(requireContext()).apply { addView(preview) })
						.setPositiveButton("校验并导入（默认停用）") { _, _ ->
							viewLifecycleOwner.lifecycleScope.launch {
								try {
									val entry = comicSourceRegistry.importCustomJsonSource(json)
									Toast.makeText(requireContext(), "已创建：${entry.config().name}，默认停用", Toast.LENGTH_LONG).show()
								} catch (e: Exception) {
									Toast.makeText(requireContext(), "创建失败：${e.message}", Toast.LENGTH_LONG).show()
								}
							}
						}
						.setNegativeButton(android.R.string.cancel, null)
						.show()
				} catch (e: Exception) {
					Toast.makeText(requireContext(), "规则校验失败：${e.message}", Toast.LENGTH_LONG).show()
				}
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun attachJsonSampleAnalyzer(
		layout: LinearLayout,
		inputs: Map<String, EditText>,
		label: String,
		mode: MangaJsonSampleAnalyzer.Mode,
		rowsField: String,
		titleField: String?,
		linkField: String?,
	) {
		val action = TextView(requireContext()).apply {
			text = label
			textSize = 14f
			setPadding(24, 20, 24, 20)
			setOnClickListener {
				val sampleInput = EditText(requireContext()).apply {
					hint = "粘贴对应接口返回的 JSON（最大 256 KiB）"
					inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
					minLines = 6
					maxLines = 12
					setPadding(24, 16, 24, 16)
				}
				MaterialAlertDialogBuilder(requireContext())
					.setTitle(label)
					.setView(ScrollView(requireContext()).apply { addView(sampleInput) })
					.setPositiveButton("分析") { _, _ ->
						try {
							val suggestions = MangaJsonSampleAnalyzer.analyze(sampleInput.text.toString(), mode)
							if (suggestions.isEmpty()) {
								Toast.makeText(requireContext(), "没有识别到可信字段，请手动填写", Toast.LENGTH_LONG).show()
							} else {
								val labels = suggestions.map { item ->
									"${item.rowsPath} • 标题=${item.titlePath ?: "无"} • 链接=${item.linkPath ?: "数组元素本身"} • 置信度 ${item.confidence}%"
								}.toTypedArray()
								MaterialAlertDialogBuilder(requireContext())
									.setTitle("选择规则建议（必须人工核对）")
									.setItems(labels) { _, index ->
										val selected = suggestions[index]
										inputs.getValue(rowsField).setText(selected.rowsPath)
										if (titleField != null) selected.titlePath?.let { inputs.getValue(titleField).setText(it) }
										if (linkField != null) selected.linkPath?.let { inputs.getValue(linkField).setText(it) }
										Toast.makeText(requireContext(), "规则已填入，请核对后再预览", Toast.LENGTH_LONG).show()
									}
									.setNegativeButton(android.R.string.cancel, null)
									.show()
							}
						} catch (e: Exception) {
							Toast.makeText(requireContext(), "样本分析失败：${e.message}", Toast.LENGTH_LONG).show()
						}
					}
					.setNegativeButton(android.R.string.cancel, null)
					.show()
			}
		}
		layout.addView(action)
	}

	private fun showCustomJsonSourceActions(entry: org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonRegistry.Entry) {
		if (!isResumed || parentFragmentManager.isStateSaved) return
		val actions = (listOf(if (entry.enabled) "停用来源" else "启用来源", "编辑 JSON 规则", "导出 JSON 书源") +
			(if (entry.enabled) listOf("运行在线健康检查") else emptyList()) +
			listOf("删除来源")).toTypedArray()
		MaterialAlertDialogBuilder(requireContext())
			.setTitle(entry.config().name)
			.setItems(actions) { _, which ->
				viewLifecycleOwner.lifecycleScope.launch {
					try {
						if (which == 0) {
						comicSourceRegistry.setCustomJsonSourceEnabled(entry.id, !entry.enabled)
						Toast.makeText(requireContext(), if (entry.enabled) "来源已停用" else "来源已启用", Toast.LENGTH_SHORT).show()
					} else if (which == 1) {
						showCustomJsonSourceEditor(entry)
					} else if (which == 2) {
						val share = Intent(Intent.ACTION_SEND).apply {
							type = "application/json"
							putExtra(Intent.EXTRA_SUBJECT, "${entry.config().name}.json")
							putExtra(Intent.EXTRA_TEXT, entry.raw)
						}
						startActivity(Intent.createChooser(share, "导出漫画书源 JSON"))
					} else if (entry.enabled && which == 3) {
						showCustomJsonSourceHealthCheck(entry)
					} else if (isResumed && !parentFragmentManager.isStateSaved) {
						MaterialAlertDialogBuilder(requireContext())
							.setTitle("删除漫画书源？")
							.setMessage(entry.config().name)
							.setPositiveButton("删除") { _, _ ->
								viewLifecycleOwner.lifecycleScope.launch {
									runCatching { comicSourceRegistry.removeCustomJsonSource(entry.id) }
										.onSuccess { Toast.makeText(requireContext(), "来源已删除", Toast.LENGTH_SHORT).show() }
										.onFailure { Toast.makeText(requireContext(), "删除失败：${it.message}", Toast.LENGTH_LONG).show() }
								}
							}
							.setNegativeButton(android.R.string.cancel, null)
							.show()
					}
					} catch (e: CancellationException) {
						throw e
					} catch (e: Exception) {
						Toast.makeText(requireContext(), "操作失败：${e.message}", Toast.LENGTH_LONG).show()
					}
				}
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}



	private fun showCustomJsonSourceHealthCheck(entry: org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonRegistry.Entry) {
		if (!isResumed || parentFragmentManager.isStateSaved) return
		val query = EditText(requireContext()).apply {
			hint = "输入一个已知可搜索的漫画名称"
			isSingleLine = true
			setPadding(24, 18, 24, 18)
		}
		MaterialAlertDialogBuilder(requireContext())
			.setTitle("在线验收：\${entry.config().name}")
			.setMessage("将实际请求搜索、第一部作品的章节目录、第一页列表，并在来源提供专用图片传输时验证图片响应。请使用公开可访问的测试作品。")
			.setView(query)
			.setPositiveButton("开始检查") { _, _ ->
				val term = query.text.toString().trim()
				if (term.isBlank()) {
					Toast.makeText(requireContext(), "请先输入测试作品名称", Toast.LENGTH_SHORT).show()
					return@setPositiveButton
				}
				viewLifecycleOwner.lifecycleScope.launch {
					try {
						val report = comicSourceRegistry.checkCustomJsonSource(entry.id, term) {
							isAdded && isResumed
						}
						val details = report.stages.joinToString("\n") {
							"• \${it.name}: \${it.status} — \${it.detail}" +
								if (it.itemCount > 0) " (\${it.itemCount})" else ""
						}
						val headline = when (report.overall) {
							org.koitharu.kotatsu.comic.source.ComicHealthOverall.PASS -> "完整通过"
							org.koitharu.kotatsu.comic.source.ComicHealthOverall.PARTIAL -> "部分通过，仍有未验收环节"
							org.koitharu.kotatsu.comic.source.ComicHealthOverall.FAIL -> "验收失败"
						}
						if (isResumed && !parentFragmentManager.isStateSaved) {
							MaterialAlertDialogBuilder(requireContext())
								.setTitle("书源检查：\$headline")
								.setMessage(details)
								.setPositiveButton(android.R.string.ok, null)
								.show()
						}
					} catch (e: CancellationException) {
						throw e
					} catch (e: Exception) {
						Toast.makeText(requireContext(), "健康检查失败：\${e.message}", Toast.LENGTH_LONG).show()
					}
				}
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun showCustomJsonSourceEditor(entry: org.koitharu.kotatsu.comic.source.adapter.customjson.MangaJsonRegistry.Entry) {
		if (!isResumed || parentFragmentManager.isStateSaved) return
		val editor = EditText(requireContext()).apply {
			setText(entry.raw)
			inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
			minLines = 12
			maxLines = 24
			textSize = 12f
			setPadding(24, 16, 24, 16)
		}
		MaterialAlertDialogBuilder(requireContext())
			.setTitle("编辑 JSON 规则")
			.setMessage("保存前会重新执行完整安全校验。修改后的书源自动停用，需重新测试后手动启用。")
			.setView(ScrollView(requireContext()).apply { addView(editor) })
			.setPositiveButton("校验并保存") { _, _ ->
				try {
					val raw = editor.text.toString()
					MangaJsonConfig.parse(raw)
					viewLifecycleOwner.lifecycleScope.launch {
						try {
							comicSourceRegistry.updateCustomJsonSource(entry.id, raw)
							Toast.makeText(requireContext(), "规则已更新，来源已停用，请重新测试", Toast.LENGTH_LONG).show()
						} catch (e: Exception) {
							Toast.makeText(requireContext(), "保存失败：\${e.message}", Toast.LENGTH_LONG).show()
						}
					}
				} catch (e: Exception) {
					Toast.makeText(requireContext(), "规则校验失败：\${e.message}", Toast.LENGTH_LONG).show()
				}
			}
			.setNegativeButton(android.R.string.cancel, null)
			.show()
	}

	private fun importCustomJsonComicSource(uri: android.net.Uri) {
		viewLifecycleOwner.lifecycleScope.launch {
			try {
				val entry = withContext(Dispatchers.IO) {
					val raw = requireNotNull(requireContext().contentResolver.openInputStream(uri)).use {
						MangaJsonConfig.readBounded(it)
					}
					comicSourceRegistry.importCustomJsonSource(raw)
				}
				Toast.makeText(requireContext(), "已导入：${entry.config().name}（默认停用，请手动启用）", Toast.LENGTH_LONG).show()
			} catch (e: CancellationException) {
				throw e
			} catch (e: Exception) {
				Toast.makeText(requireContext(), "导入失败：${e.message}", Toast.LENGTH_LONG).show()
			}
		}
	}

	private fun openSourceCenter() {
		if (sourceCenterBusy || sourceCenterDialog?.isShowing == true || view == null) return
		val app = requireContext().applicationContext
		sourceCenterBusy = true
		viewLifecycleOwner.lifecycleScope.launch {
			try {
				val counts = withContext(Dispatchers.IO) {
					val legado = runCatching { LegadoSourceStore(File(app.filesDir, "legado")).list() }
						.getOrNull()?.let { list -> list.count { it.enabled && it.supportedSubset } to list.size }
					val plugins = runCatching { LnPluginManager.countInstalledMetadata(app) }.getOrNull()
					val stores = runCatching { settings.extensionStoreRegistryState.stores.size }.getOrNull()
					Triple(legado, plugins, stores)
				}
				if (!isResumed || parentFragmentManager.isStateSaved) return@launch
				val unknown = getString(R.string.rc27_center_unknown)
				val labels = arrayOf(
					getString(R.string.rc27_center_legado) + "\n" +
						(counts.first?.let { getString(R.string.rc27_center_legado_count, it.first, it.second) } ?: unknown),
					getString(R.string.rc27_center_ln) + "\n" +
						(counts.second?.let { getString(R.string.rc27_center_ln_count, it) } ?: unknown),
					getString(R.string.rc27_center_mihon),
					getString(R.string.extension_stores) + "\n" +
						(counts.third?.let { getString(R.string.rc27_center_store_count, it) } ?: unknown),
				)
				sourceCenterDialog = MaterialAlertDialogBuilder(requireContext())
					.setTitle(R.string.rc27_source_center)
					.setItems(labels) { _, position ->
						if (isResumed && !parentFragmentManager.isStateSaved) {
							when (position) {
								0 -> OnlineLibraryNavigation.openSources(parentFragmentManager)
								1, 2 -> router.openSourcesCatalog()
								3 -> router.openExtensionStores()
							}
						}
					}
					.setNegativeButton(android.R.string.cancel, null)
					.show()
			} catch (e: CancellationException) {
				throw e
			} finally {
				sourceCenterBusy = false
			}
		}
	}

	override fun onDestroyView() {
		sourceCenterDialog?.dismiss()
		sourceCenterDialog = null
		sourceCenterBusy = false
		super.onDestroyView()
	}

	override fun onDestroy() {
		runCatching { Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener) }
		super.onDestroy()
	}

	override fun onResume() {
		super.onResume()
		if (!settings.isShizukuInstallerEnabled) return
		if (!shizukuInstaller.isInstalled) {
			settings.isShizukuInstallerEnabled = false
			return
		}
		val binderReady = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
		if (
			binderReady &&
			runCatching {
				Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED
			}.getOrDefault(true)
		) {
			settings.isShizukuInstallerEnabled = false
		}
	}

	/** Rewrites every installed extension's stored sort — off the main thread, it touches many files. */
	private fun setDefaultBrowseSortOrder(order: SortOrder) {
		viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Default) {
			sourcesRepository.setDefaultBrowseSortOrder(order)
		}
	}

	private fun onSandboxEnabled() {
		router.openSourcesCatalog(autoMigrate = true)
	}

	private fun setShizukuEnabled(enabled: Boolean) {
		if (!enabled) {
			settings.isShizukuInstallerEnabled = false
			return
		}
		when {
			!shizukuInstaller.isInstalled -> {
				Toast.makeText(requireContext(), R.string.shizuku_not_installed, Toast.LENGTH_LONG).show()
			}
			!runCatching { Shizuku.pingBinder() }.getOrDefault(false) -> {
				Toast.makeText(requireContext(), R.string.shizuku_not_running, Toast.LENGTH_LONG).show()
			}
			runCatching {
				Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
			}.getOrDefault(false) -> {
				settings.isShizukuInstallerEnabled = true
			}
			else -> runCatching {
				Shizuku.addRequestPermissionResultListener(shizukuPermissionListener)
				Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE)
			}.onFailure {
				Shizuku.removeRequestPermissionResultListener(shizukuPermissionListener)
				Toast.makeText(requireContext(), R.string.shizuku_permission_denied, Toast.LENGTH_LONG).show()
			}
		}
	}

	private companion object {
		const val SHIZUKU_PERMISSION_REQUEST_CODE = 14045
	}
}

@Composable
private fun ExtensionsScreen(
	onOpenSourceCenter: () -> Unit,
	onManageCustomJsonSources: () -> Unit,
	onOpenCatalog: () -> Unit,
	onOpenStores: () -> Unit,
	onOpenBrokenSourcesMigration: () -> Unit,
	onShizukuChanged: (Boolean) -> Unit,
	onSandboxEnabled: () -> Unit,
	browseSortOrder: SortOrder,
	onBrowseSortOrderChanged: (SortOrder) -> Unit,
	contentFilter: ContentWarning,
) {
	val resources = LocalResources.current
	val colors = CategoryPalette.forKey("extensions")
	val sortEntries = SourcesSortOrder.entries.map { resources.getString(it.titleResId) }
	val sortValues = remember { SourcesSortOrder.entries.names().toList() }
	val incognitoEntries = stringArrayResource(R.array.incognito_nsfw_options).toList()
	val incognitoValues = stringArrayResource(R.array.incognito_nsfw_values).toList()

	var sortOrder by rememberStringPref(AppSettings.KEY_SOURCES_ORDER, SourcesSortOrder.ALPHABETIC.name)
	var layoutName by rememberStringPref(AppSettings.KEY_SOURCES_LAYOUT, ExtensionLayout.CHIPS.name)
	val layouts = remember { ExtensionLayout.entries }
	val layoutLabels = listOf(stringResource(R.string.chips), stringResource(R.string.grid), stringResource(R.string.list))
	var gridColumns by rememberIntPref(AppSettings.KEY_SOURCES_GRID_COLUMNS, 4)
	val gridColumnOptions = remember { listOf(3, 4, 5) }
	// Most permissive first, the same order the store's filter chip cycles through
	val contentFilterLevels = remember { ContentWarning.entries.reversed() }
	val contentFilterLabels = contentFilterLevels.map { stringResource(it.filterTitleResId) }
	// Seeded from AppSettings so the old "Disable NSFW" choice shows until this is first changed.
	var contentFilterName by rememberStringPref(AppSettings.KEY_CONTENT_FILTER, contentFilter.name)
	var incognitoNsfw by rememberStringPref(AppSettings.KEY_INCOGNITO_NSFW, "ASK")
	val shizukuEnabled by rememberBooleanPref(AppSettings.KEY_SHIZUKU_INSTALLER, false)
	var privateEnabled by rememberBooleanPref(AppSettings.KEY_PRIVATE_INSTALLER, false)
	var autoUpdateExtensions by rememberBooleanPref(AppSettings.KEY_AUTO_UPDATE_EXTENSIONS, false)
	var browseSort by remember { mutableStateOf(browseSortOrder) }
	val browseSortOptions = remember { listOf(SortOrder.POPULARITY, SortOrder.UPDATED) }
	// "Latest" rather than titleRes' "Updated": it is the name the extensions' own browse tab uses.
	val browseSortLabels = listOf(stringResource(R.string.popular), stringResource(R.string.latest))
	var updateNotifications by rememberBooleanPref(AppSettings.KEY_EXTENSION_UPDATE_NOTIFICATIONS, true)

	SettingsScaffold {
		item {
			SettingsGroup(title = stringResource(R.string.extension_catalog_group)) {
				item { pos ->
					ActionSettingsItem(
						title = stringResource(R.string.rc27_source_center),
						subtitle = stringResource(R.string.rc27_center_summary),
						icon = R.drawable.ic_manga_source,
						shape = pos.shape,
						onClick = onOpenSourceCenter,
					)
				}
				item { pos ->
					ActionSettingsItem(
						title = "自定义漫画书源",
						subtitle = "导入、启用、停用或删除 JSON 漫画源",
						icon = R.drawable.ic_manga_source,
						shape = pos.shape,
						onClick = onManageCustomJsonSources,
					)
				}
				item { pos ->
					ActionSettingsItem(
						title = stringResource(R.string.manage_extensions),
						subtitle = stringResource(R.string.manage_extensions_summary),
						icon = R.drawable.ic_download,
						
						shape = pos.shape,
						onClick = onOpenCatalog,
					)
				}
				item { pos ->
					ActionSettingsItem(
						title = stringResource(R.string.extension_stores),
						subtitle = stringResource(R.string.manage_stores_summary),
						icon = R.drawable.ic_storefront,
						shape = pos.shape,
						onClick = onOpenStores,
					)
				}
				item { pos ->
					ActionSettingsItem(
						title = stringResource(R.string.migrate_extensions),
						subtitle = stringResource(R.string.migrate_extensions_summary),
						icon = R.drawable.ic_migrate,
						shape = pos.shape,
						onClick = onOpenBrokenSourcesMigration,
					)
				}
				item { pos ->
					SwitchSettingsItem(
						title = stringResource(R.string.private_extensions),
						subtitle = stringResource(R.string.private_extensions_summary),
						checked = privateEnabled,
						onCheckedChange = {
							privateEnabled = it
							if (it) onSandboxEnabled()
						},
						icon = R.drawable.ic_shield,
						shape = pos.shape,
					)
				}
			}
		}
		item { Spacer(Modifier.height(8.dp).fillMaxWidth()) }
		item {
			SettingsGroup(title = stringResource(R.string.appearance)) {
				item { pos ->
					ListSettingsItem(
						title = stringResource(R.string.sort_order),
						entries = sortEntries,
						entryValues = sortValues,
						// The removed "Manual" order may still be saved; it now reads as by name.
						selectedValue = sortOrder.takeIf { it in sortValues } ?: SourcesSortOrder.ALPHABETIC.name,
						onValueChange = { sortOrder = it },
						icon = R.drawable.ic_sort_asc,
						
						shape = pos.shape,
					)
				}
				item { pos ->
					SegmentedSettingsItem(
						title = stringResource(R.string.extension_layout),
						labels = layoutLabels,
						selectedIndex = layouts.indexOfFirst { it.name == layoutName }.coerceAtLeast(0),
						onSelected = { layoutName = layouts[it].name },
						icon = R.drawable.ic_extension_layout,
						shape = pos.shape,
					)
				}
				item { pos ->
					SegmentedSettingsItem(
						title = stringResource(R.string.extensions_per_row),
						labels = gridColumnOptions.map { it.toString() },
						selectedIndex = gridColumnOptions.indexOf(gridColumns).coerceAtLeast(0),
						onSelected = { gridColumns = gridColumnOptions[it] },
						icon = R.drawable.ic_extensions_per_row,
						enabled = layoutName == ExtensionLayout.GRID.name,
						shape = pos.shape,
					)
				}
			}
		}
		item { Spacer(Modifier.height(8.dp).fillMaxWidth()) }
		item {
			SettingsGroup(title = stringResource(R.string.filter)) {
				item { pos ->
					SegmentedSettingsItem(
						title = stringResource(R.string.extensions_default_sort),
						subtitle = stringResource(R.string.extensions_default_sort_summary),
						labels = browseSortLabels,
						selectedIndex = browseSortOptions.indexOf(browseSort).coerceAtLeast(0),
						onSelected = { index ->
							browseSort = browseSortOptions[index]
							onBrowseSortOrderChanged(browseSort)
						},
						icon = R.drawable.ic_sort_popular,
						shape = pos.shape,
					)
				}
				item { pos ->
					ListSettingsItem(
						title = stringResource(R.string.show_extensions),
						entries = contentFilterLabels,
						entryValues = remember { contentFilterLevels.map { it.name } },
						selectedValue = contentFilterName,
						onValueChange = { contentFilterName = it },
						icon = R.drawable.ic_nsfw,
						shape = pos.shape,
					)
				}
				item { pos ->
					ListSettingsItem(
						title = stringResource(R.string.incognito_for_nsfw),
						entries = incognitoEntries,
						entryValues = incognitoValues,
						selectedValue = incognitoNsfw,
						onValueChange = { incognitoNsfw = it },
						icon = R.drawable.ic_incognito,
						
						shape = pos.shape,
					)
				}
			}
		}
		item { Spacer(Modifier.height(8.dp).fillMaxWidth()) }
		item {
			SettingsGroup(title = stringResource(R.string.auto_update)) {
				item { pos ->
					SwitchSettingsItem(
						title = stringResource(R.string.shizuku_title),
						subtitle = stringResource(R.string.shizuku_summary),
						checked = shizukuEnabled,
						onCheckedChange = onShizukuChanged,
						icon = R.drawable.ic_auth_key_large,
						shape = pos.shape,
						enabled = !privateEnabled,
					)
				}
				item { pos ->
					SwitchSettingsItem(
						title = stringResource(R.string.ext_auto_update_title),
						subtitle = stringResource(R.string.ext_auto_update_summary),
						checked = if (privateEnabled) true else autoUpdateExtensions,
						onCheckedChange = { autoUpdateExtensions = it },
						icon = R.drawable.ic_updated,
						shape = pos.shape,
						enabled = !privateEnabled && shizukuEnabled,
					)
				}
				item { pos ->
					SwitchSettingsItem(
						title = stringResource(R.string.ext_update_notifications_title),
						subtitle = stringResource(R.string.ext_update_notifications_summary),
						checked = updateNotifications,
						onCheckedChange = { updateNotifications = it },
						icon = R.drawable.ic_updated,
						shape = pos.shape,
						enabled = !privateEnabled,
					)
				}
			}
		}
		if (privateEnabled) {
			item {
				PlainInfoSettingsItem(
					text = stringResource(R.string.private_mode_auto_update_note),
					icon = R.drawable.ic_info_outline,
				)
			}
		}
		item { Spacer(Modifier.height(24.dp).fillMaxWidth()) }
	}
}
