package org.koitharu.kotatsu.settings

import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.plus
import org.koitharu.kotatsu.core.ui.BaseViewModel
import org.koitharu.kotatsu.local.data.CacheDir
import org.koitharu.kotatsu.local.data.LocalStorageManager
import org.koitharu.kotatsu.settings.userdata.storage.StorageUsage
import org.koitharu.kotatsu.settings.userdata.storage.StorageUsageMath
import javax.inject.Inject

@HiltViewModel
class StorageAndNetworkSettingsViewModel @Inject constructor(
    private val storageManager: LocalStorageManager,
) : BaseViewModel() {

    val storageUsage: StateFlow<StorageUsage?> = flow {
        emit(loadStorageUsage())
    }.withErrorHandling()
        .stateIn(viewModelScope + Dispatchers.Default, SharingStarted.WhileSubscribed(1000), null)

    private suspend fun loadStorageUsage(): StorageUsage {
        val pagesCacheSize = storageManager.computeCacheSize(CacheDir.PAGES).coerceAtLeast(0L)
        val novelCacheSize = storageManager.computeOnlineNovelCacheSize().coerceAtLeast(0L)
        val totalCache = storageManager.computeCacheSize().coerceAtLeast(0L)
        val otherCacheSize = StorageUsageMath.remainingCache(totalCache, pagesCacheSize, novelCacheSize)
        val storageSize = storageManager.computeStorageSize().coerceAtLeast(0L)
        val availableSpace = storageManager.computeAvailableSize().coerceAtLeast(0L)
        val totalBytes = listOf(pagesCacheSize, novelCacheSize, otherCacheSize, storageSize, availableSpace).sumOf { it.toDouble() }
        return StorageUsage(
            savedManga = StorageUsage.Item(
                bytes = storageSize,
                percent = StorageUsageMath.fraction(storageSize, totalBytes),
            ),
            pagesCache = StorageUsage.Item(
                bytes = pagesCacheSize,
                percent = StorageUsageMath.fraction(pagesCacheSize, totalBytes),
            ),
            otherCache = StorageUsage.Item(
                bytes = otherCacheSize,
                percent = StorageUsageMath.fraction(otherCacheSize, totalBytes),
            ),
            onlineNovelCache = StorageUsage.Item(
                bytes = novelCacheSize,
                percent = StorageUsageMath.fraction(novelCacheSize, totalBytes),
            ),
            available = StorageUsage.Item(
                bytes = availableSpace,
                percent = StorageUsageMath.fraction(availableSpace, totalBytes),
            ),
        )
    }
}
