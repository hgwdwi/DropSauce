package org.koitharu.kotatsu.local.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.R
import org.koitharu.kotatsu.core.model.LocalMangaSource
import org.koitharu.kotatsu.core.model.isBroken
import org.koitharu.kotatsu.core.model.isNovelSource
import org.koitharu.kotatsu.core.model.isNsfw
import org.koitharu.kotatsu.core.model.isLocal
import org.koitharu.kotatsu.core.nav.AppRouter
import org.koitharu.kotatsu.core.prefs.AppSettings
import org.koitharu.kotatsu.core.ui.ComposeAlertDialogFragment
import org.koitharu.kotatsu.core.ui.dialog.DialogCornerAction
import org.koitharu.kotatsu.core.ui.dialog.ExpressiveDialogCard
import org.koitharu.kotatsu.core.util.ext.toFileOrNull
import org.koitharu.kotatsu.core.util.ext.toUriOrNull
import org.koitharu.kotatsu.favourites.domain.FavouritesRepository
import org.koitharu.kotatsu.legado.OnlineLibraryNavigation
import org.koitharu.kotatsu.legado.OnlineLibraryOverview
import org.koitharu.kotatsu.legado.OnlineLibraryOverviewLoader
import org.koitharu.kotatsu.local.data.LocalMangaRepository
import org.koitharu.kotatsu.local.data.LocalShelf
import org.koitharu.kotatsu.local.data.LocalShelfClassifier
import javax.inject.Inject

/** Read-only inventory; existing screens remain the owners of all mutations. */
@AndroidEntryPoint
class UnifiedLibraryDialog : ComposeAlertDialogFragment() {
    @Inject lateinit var localRepository: LocalMangaRepository
    @Inject lateinit var favourites: FavouritesRepository
    @Inject lateinit var settings: AppSettings

    private suspend fun <T> snapshot(action: suspend () -> T): T? = try {
        action()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    @Composable
    override fun Content() {
        val safeOnly = settings.isNsfwContentDisabled
        val app = requireContext().applicationContext
        var local by remember { mutableStateOf<UnifiedLibraryCounts.Local?>(null) }
        var favourite by remember { mutableStateOf<UnifiedLibraryCounts.Favourites?>(null) }
        var online by remember { mutableStateOf<OnlineLibraryOverview.Summary?>(null) }
        var loaded by remember { mutableStateOf(false) }
        LaunchedEffect(safeOnly) {
            loaded = false
            local = null
            favourite = null
            online = null
            local = snapshot {
                withContext(Dispatchers.IO) {
                    UnifiedLibraryCounts.local(localRepository.getList(0, null, null).asSequence()
                        .filter { !safeOnly || !it.isNsfw() }
                        .map { item ->
                            item.url.toUriOrNull()?.toFileOrNull()?.let(LocalShelfClassifier::classify) ?: LocalShelf.ALL
                        }.asIterable())
                }
            }
            favourite = snapshot {
                withContext(Dispatchers.IO) {
                    UnifiedLibraryCounts.favourites(favourites.getAllManga().asSequence()
                        .filter { !safeOnly || !it.isNsfw() }
                        .map { manga ->
                            val shelf = when {
                                manga.source.isNovelSource -> LocalShelf.NOVELS
                                manga.isLocal -> manga.url.toUriOrNull()?.toFileOrNull()
                                    ?.let(LocalShelfClassifier::classify) ?: LocalShelf.ALL
                                manga.source.isBroken -> LocalShelf.ALL
                                else -> LocalShelf.COMICS
                            }
                            manga.id to shelf
                        }.asIterable())
                }
            }
            if (!safeOnly) online = snapshot { OnlineLibraryOverviewLoader(app).load() }
            loaded = true
        }
        val unavailable = stringResource(if (loaded) R.string.rc30_inventory_unavailable else R.string.rc30_inventory_loading)
        ExpressiveDialogCard(
            icon = null,
            title = stringResource(R.string.rc30_unified_library),
            cornerAction = DialogCornerAction(
                icon = painterResource(R.drawable.ic_close),
                label = stringResource(android.R.string.cancel),
                onClick = { dismiss() },
            ),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.rc30_inventory_notice), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.rc30_local_inventory), style = MaterialTheme.typography.titleSmall)
                Text(local?.let { stringResource(R.string.rc30_local_inventory_counts, it.total, it.comics, it.novels, it.unknown) } ?: unavailable)
                TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    navigate { router, _ -> router.openList(LocalMangaSource, null, null) }
                }) { Text(stringResource(R.string.rc30_open_local_inventory)) }
                Text(stringResource(R.string.rc30_favourites_inventory), style = MaterialTheme.typography.titleSmall)
                Text(favourite?.let { stringResource(R.string.rc30_favourites_inventory_counts, it.total, it.comics, it.novels, it.unknown) } ?: unavailable)
                TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                    navigate { router, _ -> router.openFavorites() }
                }) { Text(stringResource(R.string.rc30_open_favourites_inventory)) }
                if (!safeOnly) {
                    Text(stringResource(R.string.rc30_online_inventory), style = MaterialTheme.typography.titleSmall)
                    Text(online?.let { stringResource(R.string.tsubaki_library_online_summary, it.total, it.unavailable) } ?: unavailable)
                    TextButton(modifier = Modifier.fillMaxWidth(), onClick = {
                        navigate { _, manager -> OnlineLibraryNavigation.openShelf(manager) }
                    }) { Text(stringResource(R.string.rc30_open_online_inventory)) }
                }
            }
        }
    }

    private fun navigate(action: (AppRouter, androidx.fragment.app.FragmentManager) -> Unit) {
        val manager = parentFragmentManager
        val activity = activity ?: return
        if (manager.isDestroyed || manager.isStateSaved) return
        val router = AppRouter(activity)
        dismissNow()
        action(router, manager)
    }
}
