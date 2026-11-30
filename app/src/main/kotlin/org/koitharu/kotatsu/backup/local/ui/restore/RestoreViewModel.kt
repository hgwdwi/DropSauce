package org.koitharu.kotatsu.backup.local.ui.restore

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runInterruptible
import org.koitharu.kotatsu.backup.local.domain.BackupSection
import org.koitharu.kotatsu.backup.local.domain.BackupPreflight
import org.koitharu.kotatsu.backup.local.domain.BackupStaging
import org.koitharu.kotatsu.core.nav.AppRouter
import org.koitharu.kotatsu.core.ui.BaseViewModel
import org.koitharu.kotatsu.core.util.ext.toUriOrNull
import java.io.FileNotFoundException
import java.util.Date
import java.util.EnumMap
import java.util.EnumSet
import javax.inject.Inject

@HiltViewModel
class RestoreViewModel @Inject constructor(
	savedStateHandle: SavedStateHandle,
	@ApplicationContext context: Context,
) : BaseViewModel() {

	val uri = savedStateHandle.get<String>(AppRouter.KEY_FILE)?.toUriOrNull()
	private val contentResolver = context.contentResolver
	private val cacheDir = context.cacheDir
	internal val review = MutableStateFlow<BackupPreflight.Review?>(null)

	val availableEntries = MutableStateFlow<List<BackupSectionModel>>(emptyList())
	val backupDate = MutableStateFlow<Date?>(null)

	init {
		launchLoadingJob(Dispatchers.Default) {
			loadBackupInfo()
		}
	}

	private suspend fun loadBackupInfo() {
		val result = runInterruptible(Dispatchers.IO) {
			val source = uri ?: throw FileNotFoundException()
			val stage = BackupStaging.create(cacheDir, "review")
			try {
				val digest = (contentResolver.openInputStream(source) ?: throw FileNotFoundException()).use {
					BackupPreflight.stage(it, stage)
				}
				BackupPreflight.inspect(stage, digest)
			} finally {
				BackupStaging.release(stage)
			}
		}
		val map = BackupSection.entries.filter { it in result.counts }.associateWithTo(EnumMap(BackupSection::class.java)) { entry ->
			BackupSectionModel(
				section = entry,
				isChecked = entry != BackupSection.LEGADO_LIBRARY && entry != BackupSection.SOURCE_SETTINGS && entry != BackupSection.SETTINGS,
				isEnabled = true,
				itemCount = result.counts[entry],
			)
		}
		map.validate()
		backupDate.value = result.index?.createdAt?.let(::Date)
		review.value = result
		availableEntries.value = map.values.sortedBy { it.section.ordinal }
	}

	fun onItemClick(item: BackupSectionModel) {
		val map = availableEntries.value.associateByTo(EnumMap(BackupSection::class.java)) { it.section }
		val current = map[item.section] ?: return
		if (!current.isEnabled) return
		map[item.section] = current.copy(isChecked = !current.isChecked)
		map.validate()
		availableEntries.value = map.values.sortedBy { it.section.ordinal }
	}

	fun getCheckedSections(): Set<BackupSection> = availableEntries.value
		.mapNotNullTo(EnumSet.noneOf(BackupSection::class.java)) {
			if (it.isChecked) it.section else null
		}

	/**
	 * Favourites need their categories and reading stats need their history: a section is only
	 * selectable while the one it depends on is checked.
	 */
	private fun MutableMap<BackupSection, BackupSectionModel>.validate() {
		requires(BackupSection.FAVOURITES, BackupSection.CATEGORIES)
		requires(BackupSection.STATS, BackupSection.HISTORY)
	}

	private fun MutableMap<BackupSection, BackupSectionModel>.requires(section: BackupSection, dependency: BackupSection) {
		val model = this[section] ?: return
		if (this[dependency]?.isChecked == true) {
			if (!model.isEnabled) {
				this[section] = model.copy(isEnabled = true)
			}
		} else if (model.isEnabled) {
			this[section] = model.copy(isEnabled = false, isChecked = false)
		}
	}

}
