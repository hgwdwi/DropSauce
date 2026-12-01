package org.koitharu.kotatsu.legado

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** App-private snapshot; open callers must revalidate the saved entry and source. */
internal class OnlineLibraryOverviewLoader(context: Context) {
    private val app = context.applicationContext
    private val root = File(app.filesDir, "legado")
    private val shelf = OnlineNovelShelfStore(root)
    private val sources = LegadoSourceStore(root)
    private val progress = OnlineNovelProgressStore(app)

    suspend fun load(): OnlineLibraryOverview.Summary = withContext(Dispatchers.IO) {
        val entries = shelf.list()
        val resolved = shelf.resolveSnapshot(entries, sources.list())
        OnlineLibraryOverview.summarize(entries.mapIndexed { index, entry ->
            val available = resolved[index] != null
            val record = if (available) progress.loadRecord(entry.sourceUrl, entry.bookUrl) else null
            OnlineLibraryOverview.Item(entry, available, record != null, record?.updatedAt)
        })
    }

    suspend fun resolve(entry: OnlineNovelShelfStore.Entry): LegadoSourcePreflight.Inspection? =
        withContext(Dispatchers.IO) {
            if (!shelf.list().contains(entry)) null else shelf.resolve(entry, sources.list())
        }
}
