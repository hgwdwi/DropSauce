package org.koitharu.kotatsu.legado

import androidx.fragment.app.FragmentManager

/** One synchronous route per destination, including dialogs restored under older tags. */
internal object OnlineLibraryNavigation {
    const val SHELF_TAG = "online-novel-shelf"
    const val SOURCES_TAG = "online-library-sources"
    const val MANGA_TAG = "online-manga-sources"
    const val READER_TAG = "online-novel-reader"
    const val OFFLINE_TAG = "online-novel-offline-library"

    fun canOpenReader(manager: FragmentManager): Boolean =
        !manager.isStateSaved && !manager.isDestroyed &&
            manager.fragments.none { it is OnlineNovelReaderDialog }

    fun openOffline(manager: FragmentManager) {
        if (!canOpenReader(manager)) return
        if (manager.fragments.any { it is OnlineNovelOfflineLibraryDialog }) return
        OnlineNovelOfflineLibraryDialog().showNow(manager, OFFLINE_TAG)
    }

    fun openShelf(manager: FragmentManager, query: String? = null) {
        if (!canOpenReader(manager)) return
        if (manager.fragments.any { it is OnlineNovelShelfDialog }) return
        OnlineNovelShelfDialog.newInstance(query).showNow(manager, SHELF_TAG)
    }

    fun openSources(manager: FragmentManager, query: String? = null) {
        if (!canOpenReader(manager)) return
        if (manager.fragments.any { it is LegadoSourcesDialog }) return
        LegadoSourcesDialog.newInstance(query).showNow(manager, SOURCES_TAG)
    }

    /** Manga discovery is deliberately separate from the Legado novel-source catalogue. */
    fun openMangaSources(manager: FragmentManager, query: String? = null) {
        if (!canOpenReader(manager)) return
        if (manager.fragments.any { it is LegadoSourcesDialog }) return
        LegadoSourcesDialog.newMangaInstance(query).showNow(manager, MANGA_TAG)
    }
}
